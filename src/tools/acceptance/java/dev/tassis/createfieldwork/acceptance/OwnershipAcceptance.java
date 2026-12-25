package dev.tassis.createfieldwork.acceptance;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

final class OwnershipAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private final BlockPos origin = new BlockPos(48, 120, 0);
    private ServerSubLevel a;
    private ServerSubLevel b;
    private BlockPos first;
    private BlockPos second;

    OwnershipAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
        this.level = level;
        this.check = check;
    }

    boolean tick(int tick) {
        var state = FieldworkStateAccess.get(level.getServer());
        var tx = state.transitions();
        var marker = FieldworkContent.ISOLATOR.get().defaultBlockState();
        switch (tick) {
            case 60 -> {
                level.setChunkForced(origin.getX() >> 4, origin.getZ() >> 4, true);
                a = platform(origin);
                b = platform(origin.east(12));
                first = a.getPlot().getCenterBlock();
                second = b.getPlot().getCenterBlock();
                for (var block : List.of(FieldworkContent.ISOLATOR.get(), FieldworkContent.BRASS_ISOLATOR.get())) {
                    level.setBlock(origin, block.defaultBlockState(), 3);
                    move(origin, first);
                    verify("WORLD to A " + block, a, first);
                    move(first, first.east());
                    verify("A to A " + block, a, first.east());
                    move(first.east(), second);
                    verify("A to B source " + block, a, null);
                    verify("A to B destination " + block, b, second);
                    move(second, origin);
                    verify("B to WORLD " + block, b, null);
                    level.removeBlock(origin, false);
                }
                MarkerWriteFaults.arm(MarkerWriteFaults.AFTER_WRITE, first, () -> level.setBlock(second, marker, 3));
                try {
                    level.setBlock(first, marker, 3);
                    check.accept("reentrant write reached", MarkerWriteFaults.reached);
                } finally {
                    MarkerWriteFaults.clear();
                }
                verify("outer", a, first);
                verify("nested", b, second);
                AcceptanceFaults.throwPublication = true;
                try {
                    level.removeBlock(first, false);
                } catch (IllegalStateException expected) {
                    if (!"acceptance final publication failure".equals(expected.getMessage())) throw expected;
                }
                check.accept("T=60 publication fault pending", AcceptanceFaults.publicationReached
                    && tx.failedTokens().size() == 1 && ScopeResolver.at(level, first, null) == Scope.PENDING);
            }
            case 61 -> {
                verify("T+1 automatic publication retry", a, null);
                check.accept("retry drained", tx.failedTokens().isEmpty() && !tx.blocked(level, first, null));
                MarkerWriteFaults.arm(MarkerWriteFaults.NO_OP, first, () -> {});
                try {
                    move(second, first);
                    check.accept("partial transfer reached", MarkerWriteFaults.reached && level.getBlockState(first).isAir());
                } finally {
                    MarkerWriteFaults.clear();
                }
            }
            case 62, 63, 64 -> {
                check.accept("partial move pending tick=" + tick, tx.failedTokens().size() == 1
                    && ScopeResolver.at(level, first, null) == Scope.PENDING
                    && ScopeResolver.at(level, second, null) == Scope.PENDING
                    && ScopeResolver.at(level, origin, null) == Scope.WORLD);
                if (tick == 64) level.setBlock(first, marker, 3);
            }
            case 65 -> {
                verify("restored move destination", a, first);
                verify("restored move source", b, null);
                check.accept("no retained tokens after stable evidence", tx.failedTokens().isEmpty()
                    && !tx.blocked(level, first, null) && !tx.blocked(level, second, null));
                var container = SubLevelContainer.getContainer(level);
                container.removeSubLevel(a, SubLevelRemovalReason.REMOVED);
                container.processSubLevelRemovals();
                var replacement = platform(origin);
                check.accept("old UUID forgotten on plot reuse", !state.registry().contains(IsolationRuntime.key(a))
                    && replacement.getPlot().getCenterBlock().equals(first));
                verify("new plot empty", replacement, null);
                a = replacement;
                level.setBlock(first, marker, 3);
                // Drop only the derived index. No probe supplies the reconstruction answer.
                state.registry().forget(IsolationRuntime.key(a));
                for (int i = 0; i < 20; i++) {
                    if (ScopeResolver.at(level, first, null) != Scope.PENDING) {
                        throw new AssertionError("missing live registry exposed");
                    }
                }
                check.accept("twenty unknown observations coalesce", tx.pendingCount() == 1);
            }
            case 66 -> {
                verify("unassisted missing live key recovery T+1", a, first);
                check.accept("all queues and holders drained", tx.pendingCount() == 0 && !tx.active()
                    && !tx.blocked(IsolationRuntime.key(a), null) && !tx.blocked(IsolationRuntime.key(b), null)
                    && !tx.blocked(level, first, null) && !tx.blocked(level, second, null));
                return true;
            }
        }
        return false;
    }

    private void verify(String name, ServerSubLevel craft, BlockPos pos) {
        var key = IsolationRuntime.key(craft);
        var state = FieldworkStateAccess.get(level.getServer());
        check.accept(name, state.registry().snapshot(key).positions().equals(pos == null ? Set.of() : Set.of(pos))
            && ScopeResolver.craft(level, key, null).equals(pos == null ? Scope.WORLD : Scope.privateCraft(key)));
    }

    private ServerSubLevel platform(BlockPos pos) {
        var floor = List.of(pos.below(), pos.east().below());
        for (var p : floor) level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
        return SubLevelAssemblyHelper.assembleBlocks(level, pos, floor, BoundingBox3i.from(floor));
    }

    private void move(BlockPos from, BlockPos to) {
        var transform = new SubLevelAssemblyHelper.AssemblyTransform(from, to, 0, Rotation.NONE, level);
        SubLevelAssemblyHelper.moveBlocks(level, transform, List.of(from));
    }
}
