package dev.tassis.createfieldwork.acceptance;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.IsolationRegistry.Status;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Exercise actual heatmap child assembly, including a stale air-only request. */
record SplitAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
    void run() {
        for (boolean marked : List.of(false, true)) {
            split(1, false, marked);
            split(3, false, marked);
            split(2, true, marked);
        }
        bridge(false);
        bridge(true);
    }

    private void bridge(boolean staggered) {
        LogUtils.getLogger().info("SPLIT_TRACE real bridge staggered={}", staggered);
        // The bypass keeps both ends connected. The long arm spans heatmap ticks.
        var craft = beam(391, false);
        var center = craft.getPlot().getCenterBlock();
        for (int x = 1; x <= 5; x++) {
            level.setBlock(center.offset(x, 0, 2), Blocks.STONE.defaultBlockState(), 3);
        }
        for (int x : List.of(1, 5)) {
            level.setBlock(center.offset(x, 0, 1), Blocks.STONE.defaultBlockState(), 3);
        }
        var heat = craft.getHeatMapManager();
        for (int i = 0; i < 128; i++) heat.tick();
        level.removeBlock(center.offset(2, 0, 0), false);
        level.removeBlock(center.offset(4, 0, 0), false);
        if (staggered) heat.tick();
        level.removeBlock(center.offset(3, 0, 0), false);
        var state = FieldworkStateAccess.get(level.getServer());
        var tx = state.transitions();
        var key = IsolationRuntime.key(craft);
        var container = SubLevelContainer.getContainer(level);
        check.accept("bridge footprint staggered=" + staggered, IsolationRuntime.blocks(craft).size() == 395);
        if (!staggered) {
            for (int i = 0; i < 512; i++) heat.tick();
            check.accept("simultaneous cuts retain a single ready beam", container.getAllSubLevels().size() == 1
                && state.registry().scope(key) == Scope.WORLD && !tx.blocked(key, null)
                && tx.failedTokens().isEmpty() && !tx.active());
            container.removeSubLevel(craft, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
            return;
        }

        var children = new ArrayList<CraftKey>();
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelAdded(SubLevel added) {
                children.add(IsolationRuntime.key(added));
            }
        });
        for (int i = 0; i < 512; i++) heat.tick();
        check.accept("empty child allocated then detached " + children, children.size() == 1
            && container.getSubLevel(children.getFirst().id()) == null);
        var child = children.getFirst();
        check.accept("detached child forgotten", !tx.blocked(child, null) && !state.registry().contains(child));
        check.accept("staggered split clean " + tx.failedTokens(), tx.failedTokens().isEmpty()
            && !tx.active() && !tx.blocked(level, center, null) && !tx.blocked(level, center.offset(3, 0, 0), null));
        check.accept("staggered parent ready " + key, !tx.blocked(key, null)
            && state.registry().scope(key) == Scope.WORLD && IsolationRuntime.blocks(craft).size() == 395);
        container.removeSubLevel(craft, SubLevelRemovalReason.REMOVED);
        container.processSubLevelRemovals();
    }

    private ServerSubLevel beam(int length, boolean marked) {
        var origin = new BlockPos(192, 120, 0);
        var positions = new ArrayList<BlockPos>();
        for (int x = 0; x < length; x++) {
            var pos = origin.offset(x, 0, 0);
            level.setBlock(pos, marked && (x == 0 || x == length - 1)
                ? FieldworkContent.ISOLATOR.get().defaultBlockState() : Blocks.STONE.defaultBlockState(), 3);
            positions.add(pos);
        }
        return SubLevelAssemblyHelper.assembleBlocks(level, origin, positions, BoundingBox3i.from(positions));
    }

    private void split(int tail, boolean multi, boolean marked) {
        String name = "real tail=" + tail + " multi=" + multi + " marked=" + marked;
        LogUtils.getLogger().info("SPLIT_TRACE {}", name);
        var state = FieldworkStateAccess.get(level.getServer());
        var tx = state.transitions();
        var container = SubLevelContainer.getContainer(level);
        int length = 9 + tail + (multi ? 3 : 0);
        var craft = beam(length, marked);
        var center = craft.getPlot().getCenterBlock();
        var heat = craft.getHeatMapManager();
        for (int i = 0; i < 128; i++) heat.tick();
        level.removeBlock(center.offset(8, 0, 0), false);
        if (multi) level.removeBlock(center.offset(11, 0, 0), false);
        for (int i = 0; i < 512; i++) heat.tick();

        var parts = List.copyOf(container.getAllSubLevels());
        check.accept(name + " parts=" + parts.size(), parts.size() == (multi ? 3 : 2));
        int markers = 0;
        int blocks = 0;
        for (var part : parts) {
            var key = IsolationRuntime.key(part);
            var snapshot = state.registry().snapshot(key);
            var actual = IsolationRuntime.markers(part);
            var footprint = IsolationRuntime.blocks(part);
            markers += actual.size();
            blocks += footprint.size();
            check.accept(name + " ready " + key + " blocks=" + footprint.size() + " markers=" + actual.size(),
                snapshot.status() == Status.READY && snapshot.positions().equals(actual)
                    && !tx.blocked(key, null) && footprint.stream().noneMatch(pos -> tx.blocked(level, pos, null)));
        }
        check.accept(name + " conserved", markers == (marked ? 2 : 0) && blocks == length - (multi ? 2 : 1));
        for (var part : parts) {
            var key = IsolationRuntime.key(part);
            container.removeSubLevel(part, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
            var after = state.registry().snapshot(key);
            check.accept(name + " removed " + key + " registry=" + after, container.getSubLevel(key.id()) == null
                && !state.registry().contains(key)
                && !tx.blocked(key, null));
        }
        check.accept(name + " clean", tx.failedTokens().isEmpty() && !tx.active());
    }
}
