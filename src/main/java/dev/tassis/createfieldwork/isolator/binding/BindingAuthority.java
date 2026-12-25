package dev.tassis.createfieldwork.isolator.binding;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.tassis.createfieldwork.isolator.smart.BrassIsolatorBlockEntity;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Loaded BE authority. Rebuilds only on cold mutations; radio queries are O(1). */
public final class BindingAuthority {
    private record Location(ResourceKey<Level> dimension, BlockPos pos) {}
    public record Grant(CraftKey craft, BrassIsolatorBlockEntity witness, long generation, boolean conflict) {}
    private final FieldworkServerState state;
    private final Map<Location, BrassIsolatorBlockEntity> entries = new HashMap<>();
    private final Map<UUID, Grant> devices = new HashMap<>();
    private final Map<UUID, Long> revisions = new HashMap<>();
    private long sequence;
    public BindingAuthority(FieldworkServerState state) { this.state = state; }
    public long revision(UUID device) { state.checkThread(); return device == null ? 0 : revisions.getOrDefault(device, 0L); }

    public void track(BrassIsolatorBlockEntity be) {
        state.checkThread();
        if (!(be.getLevel() instanceof ServerLevel level) || level.getServer() != state.server()) return;
        var location = new Location(level.dimension(), be.getBlockPos());
        if (be.isRemoved() || !level.hasChunkAt(be.getBlockPos()) || level.getBlockEntity(be.getBlockPos()) != be) entries.remove(location);
        else entries.put(location, be);
        rebuild();
    }
    public void untrack(BrassIsolatorBlockEntity be) {
        state.checkThread();
        if (be.getLevel() != null) entries.remove(new Location(be.getLevel().dimension(), be.getBlockPos()), be);
        rebuild();
    }
    public void unloaded(ServerLevel level, ChunkPos chunk) {
        state.checkThread();
        entries.keySet().removeIf(location -> location.dimension.equals(level.dimension()) && new ChunkPos(location.pos).equals(chunk));
        rebuild();
    }
    public Set<UUID> rebuild() {
        var changed = rebuildInternal();
        notifyChanged(changed);
        return changed;
    }
    private Set<UUID> rebuildInternal() {
        state.checkThread();
        var next = new HashMap<UUID, Grant>();
        entries.entrySet().removeIf(entry -> entry.getValue().currentCraft() == null);
        for (var be : entries.values()) {
            var craft = be.currentCraft();
            if (craft == null || !craft.id().equals(be.instanceStamp())) continue;
            be.pruneRevoked(state.bindingRevocations((ServerLevel) be.getLevel()));
            be.forEachGrant((id, generation) -> {
                if (!state.bindingRevocations((ServerLevel) be.getLevel()).permits(id, generation)) return;
                var grant = new Grant(craft, be, generation, false);
                next.merge(id, grant, (a, b) -> !a.conflict && a.craft.equals(b.craft) ? a : new Grant(null, null, 0, true));
            });
        }
        Set<UUID> changed = new HashSet<>(devices.keySet()); changed.addAll(next.keySet());
        changed.removeIf(id -> sameTarget(devices.get(id), next.get(id)));
        devices.clear(); devices.putAll(next);
        if (changed.isEmpty()) return Set.of();
        for (var id : changed) revisions.put(id, ++sequence);
        state.invalidateVisibility();
        return Set.copyOf(changed);
    }
    private void notifyChanged(Set<UUID> changed) {
        if (changed.isEmpty()) return;
        // Reconcile and refresh the changed devices through the retained controller path.
        state.controllers().changedDevices(changed);
    }
    public void trackChunk(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk) {
        state.checkThread();
        for (var entity : chunk.getBlockEntities().values())
            if (entity instanceof BrassIsolatorBlockEntity be) entries.put(new Location(level.dimension(), be.getBlockPos()), be);
        rebuild();
    }
    /**
     * Block-driven cold re-index for crafts whose scope just changed (design §5).
     * A Sable holding reload can re-materialize plot chunks out of order, so a BE's
     * chunk event may fire before its craft re-registers and {@code currentCraft()}
     * is still null; the entry is then dropped and never re-added, leaving a stale
     * grant unpruned. Re-scan each craft's loaded plot for brass BEs and rebuild
     * once, so revocations that landed while a craft was unloaded are compacted
     * here. This is the post-R1 successor of the transaction {@code candidate()}:
     * membership scope changes key it, never a transaction, and it is never called
     * on queries.
     */
    public void reindexCrafts(Collection<CraftKey> keys) {
        state.checkThread();
        for (var key : keys) {
            var level = state.server().getLevel(key.dimension());
            if (level == null) continue;
            SubLevelContainer container;
            try {
                container = SubLevelContainer.getContainer(level);
            } catch (RuntimeException error) {
                continue;
            }
            if (container == null || !(container.getSubLevel(key.id()) instanceof ServerSubLevel craft) || craft.isRemoved()) continue;
            for (var holder : craft.getPlot().getLoadedChunks())
                for (var entity : holder.getChunk().getBlockEntities().values())
                    if (entity instanceof BrassIsolatorBlockEntity be)
                        entries.put(new Location(level.dimension(), be.getBlockPos()), be);
        }
        rebuild();
    }
    public Scope scope(UUID id, ServerLevel source) {
        state.checkThread();
        if (source == null) return Scope.PENDING;
        var grant = devices.get(id);
        if (grant == null || grant.conflict || !grant.craft.dimension().equals(source.dimension()) ||
            !state.bindingRevocations().permits(id, grant.generation) || !grant.craft.equals(grant.witness.currentCraft()) ||
            !grant.craft.id().equals(grant.witness.instanceStamp()) || grant.witness.grantGeneration(id) != grant.generation) return Scope.PENDING;
        // The verified-membership cache is the sole craft authority (design §5);
        // an unverified or un-begun craft answers PENDING and fails closed.
        Scope target = ScopeResolver.craft(source, grant.craft);
        return target instanceof Scope.Private privateScope ? privateScope : Scope.PENDING;
    }
    public CraftKey target(UUID id, ServerLevel source) {
        var scope = scope(id, source);
        return scope instanceof Scope.Private privateScope ? privateScope.craft() : null;
    }
    private static boolean sameTarget(Grant a, Grant b) {
        return a == b || a != null && b != null && Objects.equals(a.craft, b.craft) && a.generation == b.generation && a.conflict == b.conflict;
    }
    public void clear() { state.checkThread(); entries.clear(); devices.clear(); revisions.clear(); }
}
