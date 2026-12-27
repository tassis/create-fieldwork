package dev.tassis.createfieldwork.wireless.publication;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import com.simibubi.create.Create;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.MarkerPosition;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.wireless.refresh.WirelessRefresh;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Cold-path index for loaded transmitter blocks whose network registration has not
 * happened yet. Since the R4 re-anchor (AC3) this index is live for train
 * conditions: a pending transmitter is an unconfirmed public source that defers a
 * {@link dev.tassis.createfieldwork.wireless.train.TrainConditionQuery} instead of
 * letting an empty network bucket masquerade as confirmed absence. The retired R1
 * {@code publicUnknown} flag is gone; publication events still re-key the D02
 * visibility epoch so the train-condition session cache re-evaluates naturally.
 */
public final class SourcePublications {
    /**
     * One pending publication. {@code frequency} is the transmitter's network key
     * when its block entity is materialized enough to answer, and {@code null}
     * while the key is still unknown (lazy packed BE not yet read).
     */
    private record Publication(Couple<Frequency> frequency) {}

    private final FieldworkServerState state;
    private final Map<MarkerPosition, Publication> pending = new HashMap<>();

    public SourcePublications(FieldworkServerState state) {
        this.state = state;
    }

    public static boolean transmitter(BlockState block) {
        return block.is(AllBlocks.REDSTONE_LINK.get()) && !block.getValue(RedstoneLinkBlock.RECEIVER);
    }

    /** The network key of a materialized transmitter BE, or null while it is unknown. */
    public static Couple<Frequency> networkKey(RedstoneLinkBlockEntity entity) {
        var behaviour = entity.getBehaviour(LinkBehaviour.TYPE);
        return behaviour == null ? null : behaviour.getNetworkKey();
    }

    public void expect(ServerLevel level, BlockPos pos, Couple<Frequency> frequency) {
        state.checkThread();
        pending.put(new MarkerPosition(level.dimension(), pos), new Publication(frequency));
        state.invalidateVisibility();
    }

    public void published(ServerLevel level, BlockPos pos) {
        state.checkThread();
        if (pending.remove(new MarkerPosition(level.dimension(), pos)) != null) {
            state.invalidateVisibility();
        }
    }

    /**
     * AC3: true when this level holds a loaded transmitter whose registration has
     * not completed and that cannot be excluded from the queried network. A pending
     * transmitter with a resolved foreign network key is irrelevant to the query; a
     * position that provably belongs to a PRIVATE craft is not a public source. An
     * unknown frequency (lazy packed BE) or an unresolved scope blocks, because
     * relevance cannot be excluded — the safe direction. Stale entries whose block
     * is no longer a transmitter self-heal here.
     */
    public boolean unconfirmedPublicSource(ServerLevel level, Couple<Frequency> queried) {
        state.checkThread();
        for (var iterator = pending.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            var position = entry.getKey();
            if (!position.dimension().equals(level.dimension())) continue;
            var frequency = entry.getValue().frequency();
            if (frequency != null && !frequency.equals(queried)) continue;
            if (!transmitter(level.getBlockState(position.pos()))) {
                iterator.remove();
                state.invalidateVisibility();
                continue;
            }
            if (ScopeResolver.at(level, position.pos()) instanceof Scope.Private) continue;
            return true;
        }
        return false;
    }

    public boolean unresolvedIn(ServerLevel level, Set<CraftKey> crafts, Set<MarkerPosition> positions) {
        state.checkThread();

        for (var position : pending.keySet()) {
            if (!position.dimension().equals(level.dimension())) {
                continue;
            }
            if (WirelessRefresh.involved(level, position.pos(), crafts, positions)) {
                return true;
            }

            // A reserved position whose owner has not been published cannot be
            // confidently excluded from a craft operation in this dimension.
            if (Sable.HELPER.getContaining(level, position.pos()) == null
                && crafts.stream().anyMatch(key -> key.dimension().equals(level.dimension()))) {
                var container = SubLevelContainer.getContainer(level);
                if (container == null || container.inBounds(position.pos())) return true;
            }
        }

        return false;
    }

    public void unloaded(ServerLevel level, ChunkPos chunk) {
        state.checkThread();
        boolean changed = pending.keySet().removeIf(position -> position.dimension().equals(level.dimension())
            && (position.pos().getX() >> 4) == chunk.x && (position.pos().getZ() >> 4) == chunk.z);
        if (changed) {
            state.invalidateVisibility();
        }
    }

    public void trackChunk(ServerLevel level, LevelChunk chunk) {
        state.checkThread();

        var sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            var section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(SourcePublications::transmitter)) {
                continue;
            }

            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;

            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        if (!transmitter(section.getBlockState(x, y, z))) {
                            continue;
                        }

                        var pos = new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                        var entity = chunk.getBlockEntity(pos);
                        var behaviour = entity instanceof RedstoneLinkBlockEntity link
                            ? link.getBehaviour(LinkBehaviour.TYPE)
                            : null;
                        var bucket = behaviour == null
                            ? null
                            : Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(behaviour.getNetworkKey());

                        if (bucket != null && bucket.contains(behaviour)) {
                            published(level, pos);
                        } else {
                            expect(level, pos, behaviour == null ? null : behaviour.getNetworkKey());
                        }
                    }
                }
            }
        }
    }

    public void clear() {
        state.checkThread();
        pending.clear();
    }
}
