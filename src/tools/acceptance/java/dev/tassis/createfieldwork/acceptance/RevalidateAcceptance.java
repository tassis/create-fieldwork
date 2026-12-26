package dev.tassis.createfieldwork.acceptance;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.VerifiedMembership;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Observe query-driven revalidation under two saturated scan ticks, then change real markers. */
final class RevalidateAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private final Map<CraftKey, ServerSubLevel> pressure = new HashMap<>();
    private CraftKey key;
    private BlockPos marker;
    private int settled = -1;
    private int removed = -1;

    RevalidateAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
        this.level = level;
        this.check = check;
    }

    boolean tick(int ticks) {
        var membership = FieldworkStateAccess.get(level.getServer()).membership();
        if (ticks == 21) {
            var craft = assemble(0);
            key = IsolationRuntime.key(craft);
            marker = craft.getPlot().getCenterBlock().east();
            check.accept("new assembly pending", membership.answer(key) == Scope.PENDING);
        }
        if (key == null) return false;
        if (settled < 0) {
            if (membership.stateOf(key) == VerifiedMembership.State.WORLD) {
                settled = ticks;
                check.accept("initial WORLD at tick " + ticks, ticks <= 31);
            } else if (ticks >= 31) {
                check.accept("initial WORLD missing " + membership.stateDump(), false);
            }
            return false;
        }
        switch (ticks - settled) {
            case 199 -> check.accept("WORLD query at +199", membership.answer(key) == Scope.WORLD);
            case 200 -> {
                check.accept("no early completion", membership.revalidationsCompleted() == 0);
                check.accept("WORLD query at +200 tick " + ticks, membership.answer(key) == Scope.WORLD);
                addPressure(membership, 24);
            }
            case 201 -> {
                var container = SubLevelContainer.getContainer(level);
                long waiting = pressure.keySet().stream()
                    .filter(k -> membership.stateOf(k) == VerifiedMembership.State.UNVERIFIED).count();
                check.accept("24 live assemblies with " + waiting + " scans still queued", waiting >= 8
                    && pressure.entrySet().stream().allMatch(e -> !e.getValue().isRemoved()
                        && container.getSubLevel(e.getKey().id()) == e.getValue()));
                addPressure(membership, 8);
            }
            case 202 -> {
                int latency = membership.lastRevalidateLatency();
                check.accept("one completion at tick " + (settled + 200 + latency) + ", latency " + latency,
                    membership.revalidationsCompleted() == 1 && latency >= 1 && latency <= 2);
            }
            case 204 -> {
                check.accept("all 32 competing scans published WORLD", pressure.size() == 32
                    && pressure.keySet().stream().allMatch(k -> membership.stateOf(k) == VerifiedMembership.State.WORLD));
                check.accept("placed marker", level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3));
                check.accept("placement invalidated WORLD", membership.answer(key) == Scope.PENDING);
            }
        }
        if (ticks - settled >= 205 && removed < 0) {
            if (membership.answer(key) == Scope.PENDING && ticks - settled < 210) return false;
            check.accept("PRIVATE marker indexed at tick " + ticks + " state=" + membership.stateOf(key),
                membership.answer(key).equals(Scope.privateCraft(key)) && membership.indexed(key, marker));
            check.accept("removed last marker", level.removeBlock(marker, false));
            check.accept("removal invalidated PRIVATE", membership.answer(key) == Scope.PENDING);
            removed = ticks;
        } else if (removed >= 0) {
            if (membership.answer(key) == Scope.PENDING && ticks - removed < 6) return false;
            check.accept("WORLD after removal in " + (ticks - removed) + " ticks", membership.answer(key) == Scope.WORLD);
            return true;
        }
        return false;
    }

    private void addPressure(VerifiedMembership membership, int count) {
        for (int i = 0; i < count; i++) {
            var craft = assemble(pressure.size() + 1);
            var other = IsolationRuntime.key(craft);
            if (other.equals(key) || pressure.put(other, craft) != null || membership.answer(other) != Scope.PENDING) {
                throw new AssertionError("expected independent pending assembly " + other);
            }
        }
    }

    private ServerSubLevel assemble(int index) {
        var origin = new BlockPos(192 + 16 * (index % 8), 120, 16 * (index / 8));
        level.setChunkForced(origin.getX() >> 4, origin.getZ() >> 4, true);
        var floor = List.of(origin.below(), origin.east().below());
        for (var pos : floor) level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        return SubLevelAssemblyHelper.assembleBlocks(level, origin, floor, BoundingBox3i.from(floor));
    }
}
