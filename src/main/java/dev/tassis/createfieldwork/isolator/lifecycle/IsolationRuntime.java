package dev.tassis.createfieldwork.isolator.lifecycle;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.isolator.state.IsolatorBlocks;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Cold-path world integration. No block enumeration is performed by a radio scope query. */
public final class IsolationRuntime {
    private IsolationRuntime() {}

    public static CraftKey key(SubLevel craft) { return new CraftKey(craft.getLevel().dimension(), craft.getUniqueId()); }

    public static void markerChanged(ServerLevel level, BlockPos pos, boolean present) {
        var state = FieldworkStateAccess.get(level.getServer());
        // Lazy cache invalidation: the post-tick scan re-derives true membership
        // from block state, and the §4 seam re-keys visibility and refreshes the
        // affected networks. Queries answering PENDING mid-scan are the safe
        // direction (deny-when-unknown).
        state.membership().markerChanged(level, pos, present);
        // A callback may replace this position again before an older onRemove
        // or onLoad finishes. Never apply that stale event to a newer marker.
        if (IsolatorBlocks.marker(level.getBlockState(pos)) != present) return;
        // Visual synchronization never breaks the authoritative marker write;
        // a failed synchronization is queued for cold retry (design §4).
        try {
            if (Sable.HELPER.getContaining(level, pos) == null) visual(level, pos, false);
            else visual(level, pos, present);
        } catch (RuntimeException | LinkageError | AssertionError error) {
            state.visuals().queue(level, pos, error);
        }
    }

    public static void visual(ServerLevel level, BlockPos pos, boolean active) {
        var block = level.getBlockState(pos);
        if (IsolatorBlocks.marker(block) && block.getValue(IsolatorBlock.ACTIVE) != active)
            level.setBlock(pos, block.setValue(IsolatorBlock.ACTIVE, active), 2);
    }

    public static Set<BlockPos> markers(ServerSubLevel craft) {
        Set<BlockPos> result = new HashSet<>();
        for (var holder : craft.getPlot().getLoadedChunks()) {
            var chunk = holder.getChunk();
            var sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) {
                var section = sections[i];
                if (section.hasOnlyAir() || !section.maybeHas(IsolatorBlocks::marker)) continue;
                int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
                for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++)
                    if (IsolatorBlocks.marker(section.getBlockState(x, y, z)))
                        result.add(new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z));
            }
        }
        return Set.copyOf(result);
    }

    public static List<BlockPos> blocks(ServerSubLevel craft) {
        List<BlockPos> result = new ArrayList<>();
        for (var holder : craft.getPlot().getLoadedChunks()) {
            var box = holder.getBoundingBox();
            if (box == null) continue;
            for (int x = box.minX(); x <= box.maxX(); x++) for (int y = box.minY(); y <= box.maxY(); y++) for (int z = box.minZ(); z <= box.maxZ(); z++) {
                BlockPos pos = new BlockPos(holder.getPos().getMinBlockX() + x, y, holder.getPos().getMinBlockZ() + z);
                if (!craft.getLevel().getBlockState(pos).isAir()) result.add(pos);
            }
        }
        return result;
    }
}
