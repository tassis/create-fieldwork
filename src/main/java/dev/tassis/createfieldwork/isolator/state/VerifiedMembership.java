package dev.tassis.createfieldwork.isolator.state;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Verified-membership cache (docs/design/verified-membership.md §§3–6): the
 * production port of the S1 shadow verifier. Query answers are O(1) map reads
 * (N3); verification work happens only on the post-tick loop through bounded
 * queues. R1 gates WORLD on full plot-chunk coverage plus the one-tick
 * materialization guard; R2 publishes PRIVATE from any scan that observed a
 * marker; cadence revalidation re-checks queried WORLD claims at most once per
 * REVALIDATE_INTERVAL ticks. Coverage-unconfirmable scans back off instead of
 * spinning (S1 input (b)); invalidation arrives through real lifecycle events
 * (S1 input (c)): container observers and marker callbacks. Coverage basis is
 * "every bbox chunk position is a loaded holder position" (S1 input (a)); the
 * S1 center-containment gate is dropped. S2-A ran in shadow beside the eager
 * registry; the S2-B flip makes ScopeResolver.craft() read answer() once
 * begun().
 */
public final class VerifiedMembership {
    public enum State { ABSENT, UNVERIFIED, WORLD, PRIVATE }

    static final int REVALIDATE_INTERVAL = 200; // §4 cadence backstop (M)
    static final int GUARD_TICKS = 1;           // §11.2 materialization guard
    static final int SCAN_BUDGET_PER_TICK = 16; // amortized post-tick loop
    static final int ORPHAN_AFTER_TICKS = 2;    // handle gone without observer remove
    static final int RECONCILE_INTERVAL = 100;  // backstop sweep for silent ghosts
    static final int COVERAGE_RETRY_INTERVAL = 200; // S1(b): unconfirmable coverage must not spin

    private static final class Entry {
        State state = State.UNVERIFIED;
        Set<BlockPos> positions = Set.of();
        ResourceKey<Level> dimension;
        int materializedAt = -1;
        int settledAt = -1;
        int lastRevalidated = -1;
        int absentSince = -1;
        String deferredReason = "";
    }

    private final FieldworkServerState state;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final LinkedHashSet<UUID> scanQueue = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> revalidateQueue = new LinkedHashSet<>();
    private final TreeMap<Integer, LinkedHashSet<UUID>> coverageRetries = new TreeMap<>();
    private final LinkedHashSet<CraftKey> refreshQueued = new LinkedHashSet<>();
    private boolean begun;
    private int tick;

    public VerifiedMembership(FieldworkServerState state) {
        this.state = state;
    }

    /** True once {@link #begin(MinecraftServer)} registered observers; the query flip requires this. */
    public boolean begun() {
        return begun;
    }

    /** Registers container observers once per level; called at server start. */
    public void begin(MinecraftServer server) {
        if (begun) return;
        begun = true;
        for (var level : server.getAllLevels()) {
            var container = containerOf(level);
            if (container == null) continue;
            container.addObserver(new SubLevelObserver() {
                @Override public void onSubLevelAdded(SubLevel added) {
                    if (!(added instanceof ServerSubLevel)) return;
                    var entry = entries.computeIfAbsent(added.getUniqueId(), id -> new Entry());
                    entry.dimension = added.getLevel().dimension();
                    entry.materializedAt = tick;
                    invalidate(entry, added.getUniqueId());
                }
                @Override public void onSubLevelRemoved(SubLevel removed, SubLevelRemovalReason reason) {
                    var uuid = removed.getUniqueId();
                    var dropped = entries.get(uuid);
                    if (dropped != null) {
                        scopeChanged(new CraftKey(dropped.dimension, uuid), dropped.state, State.ABSENT);
                    }
                    entries.remove(uuid);
                    scanQueue.remove(uuid);
                    revalidateQueue.remove(uuid);
                }
            });
        }
    }

    /** O(1) answer; the first query for an unseen craft materializes a scan (restart recovery). */
    public Scope answer(CraftKey key) {
        var entry = entries.get(key.id());
        if (entry == null) {
            entry = materialize(key);
            if (entry == null) return Scope.PENDING;
        }
        return switch (entry.state) {
            case ABSENT -> Scope.PENDING;
            case UNVERIFIED -> Scope.PENDING;
            case WORLD -> {
                if (tick - entry.lastRevalidated >= REVALIDATE_INTERVAL) revalidateQueue.add(key.id());
                yield Scope.WORLD;
            }
            case PRIVATE -> Scope.privateCraft(key);
        };
    }

    private Entry materialize(CraftKey key) {
        var level = state.server().getLevel(key.dimension());
        if (level == null) return null;
        var container = containerOf(level);
        if (container == null || !(container.getSubLevel(key.id()) instanceof ServerSubLevel)) return null;
        var entry = new Entry();
        entry.dimension = key.dimension();
        entry.materializedAt = tick;
        entries.put(key.id(), entry);
        scanQueue.add(key.id());
        return entry;
    }

    /** Marker seam (S1 input (c): real vanilla callbacks, not the S1 trace mixin). */
    public void markerChanged(ServerLevel level, BlockPos pos, boolean present) {
        if (!begun) return;
        if (IsolatorBlocks.marker(level.getBlockState(pos)) != present) return; // stale event
        var craft = Sable.HELPER.getContaining(level, pos);
        if (craft == null) return; // no membership claim keys on this position
        var entry = entries.get(craft.getUniqueId());
        if (entry == null || entry.state == State.ABSENT) return;
        invalidate(entry, craft.getUniqueId());
    }

    private void invalidate(Entry entry, UUID uuid) {
        var before = entry.state;
        entry.state = State.UNVERIFIED;
        entry.positions = Set.of();
        entry.settledAt = -1;
        entry.absentSince = -1;
        entry.deferredReason = "";
        scanQueue.add(uuid);
        scopeChanged(new CraftKey(entry.dimension, uuid), before, State.UNVERIFIED);
    }

    public void postTick() {
        if (!begun) return;
        tick++;
        if (tick % RECONCILE_INTERVAL == 0) reconcile();
        while (!coverageRetries.isEmpty() && coverageRetries.firstKey() <= tick) {
            for (var uuid : coverageRetries.pollFirstEntry().getValue()) scanQueue.add(uuid);
        }
        int budget = SCAN_BUDGET_PER_TICK;
        for (var uuid : List.copyOf(scanQueue)) {
            if (budget-- <= 0) break;
            scanQueue.remove(uuid);
            var entry = entries.get(uuid);
            if (entry == null) continue;
            var craft = resolve(uuid, entry);
            if (craft == null) { if (!orphan(uuid, entry)) scanQueue.add(uuid); continue; }
            scan(entry, craft, uuid);
        }
        for (var uuid : List.copyOf(revalidateQueue)) {
            if (budget-- <= 0) break;
            revalidateQueue.remove(uuid);
            var entry = entries.get(uuid);
            if (entry == null || entry.state != State.WORLD) continue;
            var craft = resolve(uuid, entry);
            if (craft == null) { if (!orphan(uuid, entry)) scanQueue.add(uuid); continue; }
            scan(entry, craft, uuid);
        }
        drainRefresh();
    }

    /** §4: batch the refresh work queued by scope-affecting state changes into one post-tick pass. */
    private void drainRefresh() {
        if (refreshQueued.isEmpty()) return;
        var levels = new HashSet<ResourceKey<Level>>();
        var crafts = new HashSet<CraftKey>();
        for (var key : refreshQueued) {
            levels.add(key.dimension());
            crafts.add(key);
        }
        refreshQueued.clear();
        // §5 cache re-derivation: a scope change re-indexes the crafts' brass BEs
        // from blocks before the refresh, compacting grants revoked while a craft
        // was unloaded (the block-driven successor of the transaction candidate()).
        state.bindings().reindexCrafts(crafts);
        var scope = state.refresh().affected(levels, crafts, Set.of());
        if (!scope.isEmpty()) state.refresh().refresh(scope);
    }

    /**
     * §4 refresh seam: a scope-affecting entry state change re-keys the D02
     * visibility epoch and queues one batched WirelessRefresh for the post-tick
     * loop. No-op churn (UNVERIFIED↔UNVERIFIED) keeps the PENDING answer and
     * never queues.
     */
    private void scopeChanged(CraftKey key, State from, State to) {
        if (from == to || key.dimension() == null) return;
        state.invalidateVisibility();
        refreshQueued.add(key);
    }

    /** Re-trigger derived marker visuals after a PRIVATE publication (design §4). */
    private void visuals(CraftKey key, Entry entry) {
        var level = state.server().getLevel(key.dimension());
        if (level == null) return;
        for (var pos : entry.positions) state.visuals().update(level, pos);
    }

    /** Backstop sweep for entries whose UUID left the container without an observer remove. */
    private void reconcile() {
        for (var uuid : List.copyOf(entries.keySet())) {
            var entry = entries.get(uuid);
            if (entry == null) continue;
            if (resolve(uuid, entry) != null) continue;
            if (entry.absentSince < 0 || !orphan(uuid, entry)) scanQueue.add(uuid);
        }
    }

    /** Container-authoritative handle resolution; O(1) lookup, fail-closed. */
    private ServerSubLevel resolve(UUID uuid, Entry entry) {
        var level = state.server().getLevel(entry.dimension);
        if (level == null) return null;
        var container = containerOf(level);
        if (container == null) return null;
        var sub = container.getSubLevel(uuid);
        return sub instanceof ServerSubLevel craft && !craft.isRemoved() ? craft : null;
    }

    private SubLevelContainer containerOf(ServerLevel level) {
        try {
            return SubLevelContainer.getContainer(level);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private boolean orphan(UUID uuid, Entry entry) {
        if (entry.absentSince < 0) {
            entry.absentSince = tick;
            var before = entry.state;
            entry.state = State.ABSENT;
            scopeChanged(new CraftKey(entry.dimension, uuid), before, State.ABSENT);
            return false;
        }
        if (tick - entry.absentSince >= ORPHAN_AFTER_TICKS) {
            entries.remove(uuid);
            return true;
        }
        return false;
    }

    private void scan(Entry entry, ServerSubLevel craft, UUID uuid) {
        var key = new CraftKey(entry.dimension, uuid);
        var before = entry.state;
        var markers = IsolationRuntime.markers(craft);
        if (!markers.isEmpty()) {
            entry.state = State.PRIVATE;
            entry.positions = Set.copyOf(markers);
            entry.settledAt = tick;
            entry.lastRevalidated = tick;
            entry.deferredReason = "";
            scopeChanged(key, before, State.PRIVATE);
            visuals(key, entry);
            return;
        }
        var coverage = coverage(craft);
        if (entry.state == State.WORLD && coverage != Coverage.FULL) {
            // §4 invalidation: a WORLD claim whose coverage basis is lost fails closed.
            entry.state = State.UNVERIFIED;
            entry.positions = Set.of();
            entry.deferredReason = "";
            scanQueue.add(uuid);
            scopeChanged(key, State.WORLD, State.UNVERIFIED);
            return;
        }
        boolean guardOk = entry.materializedAt >= 0 && tick - entry.materializedAt >= GUARD_TICKS;
        if (coverage == Coverage.FULL && guardOk) {
            entry.state = State.WORLD;
            entry.positions = Set.of();
            entry.settledAt = tick;
            entry.lastRevalidated = tick;
            entry.deferredReason = "";
            scopeChanged(key, before, State.WORLD);
            return;
        }
        boolean guard = coverage == Coverage.FULL;
        defer(entry, uuid, guard ? "guard" : "coverage-" + coverage.name().toLowerCase(Locale.ROOT),
            guard ? 1 : COVERAGE_RETRY_INTERVAL);
    }

    /** S1 input (b): guard deferrals retry next tick; unconfirmable coverage backs off to the cadence bound. */
    private void defer(Entry entry, UUID uuid, String reason, int delay) {
        if (!reason.equals(entry.deferredReason)) entry.deferredReason = reason;
        coverageRetries.computeIfAbsent(tick + delay, key -> new LinkedHashSet<>()).add(uuid);
    }

    private enum Coverage { FULL, PARTIAL, UNDETERMINED }

    /**
     * R1 coverage basis (S1 input (a)): every bounding-box chunk position must
     * be a loaded holder position. Plot bounding boxes are content bounds and
     * may exclude the center anchor by design, so no center gate is applied.
     * A missing box still fails closed to UNDETERMINED.
     */
    private Coverage coverage(ServerSubLevel craft) {
        var box = craft.getPlot().getBoundingBox();
        if (box == null) return Coverage.UNDETERMINED;
        // An interrupted allocation can expose EMPTY before any holder exists.
        // Require evidence of a loaded plot, without requiring a center chunk.
        if (box.minX() > box.maxX() || box.minY() > box.maxY() || box.minZ() > box.maxZ()) {
            return craft.getPlot().getLoadedChunks().iterator().hasNext() ? Coverage.FULL : Coverage.UNDETERMINED;
        }
        var loaded = new HashSet<ChunkPos>();
        for (var holder : craft.getPlot().getLoadedChunks()) loaded.add(holder.getPos());
        int x0 = Math.floorDiv(box.minX(), 16), x1 = Math.floorDiv(box.maxX(), 16);
        int z0 = Math.floorDiv(box.minZ(), 16), z1 = Math.floorDiv(box.maxZ(), 16);
        long span = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
        if (span > 65536) return Coverage.PARTIAL;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            if (!loaded.contains(new ChunkPos(x, z))) return Coverage.PARTIAL;
        return Coverage.FULL;
    }

    public State stateOf(CraftKey key) {
        var entry = entries.get(key.id());
        return entry == null ? State.ABSENT : entry.state;
    }

    /** True when pos is a marker currently indexed by a PRIVATE craft (visual authority). */
    public boolean indexed(CraftKey key, BlockPos pos) {
        var entry = entries.get(key.id());
        return entry != null && entry.state == State.PRIVATE && entry.positions.contains(pos);
    }

    /** Read-only marker-index snapshot; constant-time, never scans blocks. */
    public Set<BlockPos> positions(CraftKey key) {
        var entry = entries.get(key.id());
        return entry == null ? Set.of() : Set.copyOf(entry.positions);
    }

    public int entryCount() {
        return entries.size();
    }

    public Map<String, Object> stateDump() {
        var out = new LinkedHashMap<String, Object>();
        for (var e : entries.entrySet()) {
            out.put(shortId(e.getKey()), Map.of("state", e.getValue().state.name(),
                "positions", e.getValue().positions.size(), "settledAt", e.getValue().settledAt));
        }
        return out;
    }

    public void clear() {
        entries.clear();
        scanQueue.clear();
        revalidateQueue.clear();
        coverageRetries.clear();
        refreshQueued.clear();
        begun = false;
    }

    static String shortId(UUID uuid) {
        return uuid == null ? "-" : uuid.toString().substring(0, 8);
    }
}