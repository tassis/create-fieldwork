package dev.tassis.createfieldwork.acceptance;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.VerifiedMembership;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Accelerated cache-clock test. Only the removal notification is suppressed. */
final class PresenceCheckAcceptance {
    static void run(ServerLevel level, BiConsumer<String, Boolean> check) throws ReflectiveOperationException {
        var container = SubLevelContainer.getContainer(level);
        var membership = FieldworkStateAccess.get(level.getServer()).membership();
        int baseline = membership.entryCount();
        var pose = new Pose3d();
        pose.position().set(160.5, 120.5, 0.5);
        var crafts = new ArrayList<ServerSubLevel>();
        for (int i = 0; i < 33; i++) {
            var craft = (ServerSubLevel) container.allocateNewSubLevel(pose);
            craft.getPlot().newEmptyChunk(craft.getPlot().getCenterChunk());
            crafts.add(craft);
        }
        var keys = crafts.stream().map(IsolationRuntime::key).toList();
        for (int i = 0; i < 3; i++) membership.postTick();
        check.accept("all presence fixtures settled", keys.stream().allMatch(k -> membership.answer(k) == Scope.WORLD));
        removeWithoutNotice(container, crafts);
        check.accept("missing owner denies even before cleanup", ScopeResolver.craft(level, keys.getFirst()) == Scope.PENDING);
        for (int i = 3; i < 5999; i++) membership.postTick();
        check.accept("no early sweep", keys.stream().allMatch(k -> membership.stateOf(k) == VerifiedMembership.State.WORLD));
        for (int remaining : new int[]{17, 1, 0}) {
            membership.postTick();
            check.accept("bounded presence checks leave " + remaining + " unchecked",
                keys.stream().filter(k -> membership.stateOf(k) == VerifiedMembership.State.WORLD).count() == remaining);
        }
        var key = keys.getLast();
        var replacement = (ServerSubLevel) container.allocateSubLevel(key.id(), 0, 0, pose);
        replacement.getPlot().newEmptyChunk(replacement.getPlot().getCenterChunk());
        check.accept("returning UUID needs new verification", membership.answer(key) == Scope.PENDING);
        for (int i = 0; i < 8; i++) membership.postTick();
        check.accept("only replacement remains after orphan confirmation",
            membership.entryCount() == baseline + 1 && membership.answer(key) == Scope.WORLD);
        for (int i = 0; i < 6000; i++) membership.postTick();
        check.accept("live owner survives the next round", membership.stateOf(key) == VerifiedMembership.State.WORLD);
        removeWithoutNotice(container, List.of(replacement));
        for (int i = 0; i < 6000; i++) membership.postTick();
        check.accept("returning UUID still participates in later cleanup", membership.entryCount() == baseline);
        var normal = (ServerSubLevel) container.allocateNewSubLevel(pose);
        normal.getPlot().newEmptyChunk(normal.getPlot().getCenterChunk());
        membership.postTick();
        check.accept("ordinary allocation tracked", membership.entryCount() == baseline + 1);
        container.removeSubLevel(normal, SubLevelRemovalReason.REMOVED);
        container.processSubLevelRemovals();
        check.accept("ordinary removal still immediate", membership.entryCount() == baseline);
    }

    @SuppressWarnings("unchecked")
    private static void removeWithoutNotice(SubLevelContainer container, List<ServerSubLevel> crafts)
        throws ReflectiveOperationException {
        var field = SubLevelContainer.class.getDeclaredField("observers");
        field.setAccessible(true);
        var observers = (List<SubLevelObserver>) field.get(container);
        var observer = observers.stream().filter(o -> o.getClass().getEnclosingClass() == VerifiedMembership.class)
            .findFirst().orElseThrow();
        int index = observers.indexOf(observer);
        observers.remove(index);
        try {
            for (var craft : crafts) container.removeSubLevel(craft, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
        } finally {
            observers.add(index, observer);
        }
    }
}
