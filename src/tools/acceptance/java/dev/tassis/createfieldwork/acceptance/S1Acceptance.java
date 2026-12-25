package dev.tassis.createfieldwork.acceptance;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * S1 shadow-reconcile driver (docs/design/verified-membership.md section 10):
 * runs the lifecycle matrix tick-driven beside the eager registry while the
 * lazy S1Verifier answers in shadow. Every tick, each watched craft's eager
 * scope and lazy answer are diffed and classified. Matrix: fault-discarded
 * direct allocation (ghost path), marker-free direct craft, in-ship mutation
 * and an isolated explosion on it, assembled craft with holding round-trip,
 * heatmap split, disassembly, and a multi-chunk marker-free craft whose
 * WORLD claim exercises the M=200 cadence revalidation inside the window.
 * Stages never abort on RuntimeException (facts still dump); a failing
 * check.accept dumps facts and fails the phase.
 */
final class S1Acceptance {
    private static final int FINISH = 251;

    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private final FieldworkServerState state;
    private S1Verifier verifier;
    private S1Diff diff;
    private final List<UUID> watched = new ArrayList<>();
    private List<UUID> preTeardown = List.of();
    private dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap holdingRef;

    private UUID discardedUuid;
    private ServerSubLevel craftA;
    private BlockPos aCenter;
    private ServerSubLevel craft;
    private BlockPos center;
    private BlockPos originB;
    private ServerSubLevel craft2;
    private BlockPos center2;
    private UUID splitChildId;
    private int tick;

    S1Acceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
        this.level = level;
        this.check = check;
        this.state = FieldworkStateAccess.get(level.getServer());
    }

    boolean tick(int ticks) {
        tick = ticks;
        if (verifier == null) {
            verifier = new S1Verifier();
            verifier.begin(level, ticks);
            diff = new S1Diff();
        }
        verifier.postTick(ticks);
        boolean done = false;
        try {
            switch (ticks) {
                case 21 -> allocStage();
                case 23 -> aMarkerStage();
                case 25 -> aReleaseStage();
                case 27 -> aExplodeStage();
                case 29 -> assembleStage();
                case 31 -> holdUnloadStage();
                case 33 -> holdLoadStage();
                case 35 -> splitStage();
                case 37 -> disassembleStage();
                case 39 -> c2AssembleStage();
                case 41 -> c2MarkerStage();
                case 43 -> c2ReleaseStage();
                case 45 -> c2ObserveStage();
                case 50 -> S1Facts.stage = "quiet";
                case 200 -> S1Facts.stage = "cadence";
                case 246 -> teardownStage();
                case 248 -> postTeardownStage();
                case 250 -> finishChecks();
                case FINISH -> { finish(); done = true; }
                default -> { }
            }
        } catch (RuntimeException | AssertionError error) {
            S1Facts.event("stage-error", "ticks", ticks, "error", String.valueOf(error));
            S1Facts.dump();
            if (error instanceof AssertionError assertion) throw assertion;
            done = ticks >= FINISH;
        }
        sample();
        return done;
    }

    private void allocStage() {
        S1Facts.stage = "alloc";
        for (int cx = 19; cx <= 21; cx++) level.setChunkForced(cx, 0, true);
        var container = SubLevelContainer.getContainer(level);
        var origin = new BlockPos(320, 120, 0);
        var pose = new Pose3d();
        pose.position().set(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
        int before = container.getAllSubLevels().size();
        boolean[] fault = {true};
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelAdded(SubLevel added) {
                if (fault[0]) {
                    fault[0] = false;
                    discardedUuid = added.getUniqueId();
                    throw new IllegalStateException("s1 direct allocation observer failure");
                }
            }
        });
        try { container.allocateNewSubLevel(pose); }
        catch (IllegalStateException expected) {
            if (!expected.getMessage().equals("s1 direct allocation observer failure")) throw expected;
        }
        check.accept("s1 fault allocation discarded", discardedUuid != null
            && container.getSubLevel(discardedUuid) == null && container.getAllSubLevels().size() == before);
        check.accept("s1 fault rollback released the transaction",
            state.transitions().failedTokens().isEmpty() && !state.transitions().active());
        craftA = (ServerSubLevel) container.allocateNewSubLevel(pose);
        aCenter = craftA.getPlot().getCenterBlock();
        watch(craftA.getUniqueId());
        watch(discardedUuid);
        craftA.getPlot().newEmptyChunk(craftA.getPlot().getCenterChunk());
        level.setBlock(aCenter, Blocks.STONE.defaultBlockState(), 3);
        S1Facts.event("alloc", "aCenter", aCenter.toString(), "discarded", S1Verifier.shortId(discardedUuid),
            "sublevels", container.getAllSubLevels().size());
    }

    private void aMarkerStage() {
        S1Facts.stage = "a-marker";
        level.setBlock(aCenter.above(), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        var key = IsolationRuntime.key(craftA);
        check.accept("s1 direct A accepts marker mutation", state.registry().scope(key).equals(Scope.privateCraft(key)));
    }

    private void aReleaseStage() {
        S1Facts.stage = "a-release";
        level.removeBlock(aCenter.above(), false);
        var key = IsolationRuntime.key(craftA);
        check.accept("s1 direct A releases after marker removal", state.registry().scope(key) == Scope.WORLD);
    }

    private void aExplodeStage() {
        S1Facts.stage = "a-explode";
        BlockPos bomb = aCenter.east(2);
        level.setBlock(bomb, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        String error = null;
        try {
            var explosion = new Explosion(level, null, bomb.getX() + 0.5, bomb.getY() + 0.5, bomb.getZ() + 0.5,
                3.0f, false, Explosion.BlockInteraction.DESTROY);
            explosion.explode();
            explosion.finalizeExplosion(true);
        } catch (RuntimeException exp) { error = exp.toString(); }
        check.accept("s1 explosion executed without error", error == null);
        S1Facts.event("explode", "error", String.valueOf(error),
            "bombGone", !level.getBlockState(bomb).is(FieldworkContent.ISOLATOR.get()),
            "registry", registryLabel(craftA));
    }

    private void assembleStage() {
        S1Facts.stage = "assemble";
        for (int cx = 24; cx <= 26; cx++) level.setChunkForced(cx, 0, true);
        originB = new BlockPos(400, 120, 0);
        var positions = new ArrayList<BlockPos>();
        for (int x = 0; x <= 6; x++) {
            var floor = originB.offset(x, -1, 0);
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            positions.add(floor);
        }
        level.setBlock(originB.offset(1, 0, 0), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        positions.add(originB.offset(1, 0, 0));
        craft = SubLevelAssemblyHelper.assembleBlocks(level, originB, positions, BoundingBox3i.from(positions));
        watch(craft.getUniqueId());
        center = craft.getPlot().getCenterBlock();
        var markers = IsolationRuntime.markers(craft);
        check.accept("s1 assembled B carries a marker", !markers.isEmpty());
        S1Facts.event("assemble", "uuid", craft.getUniqueId().toString(), "center", center.toString(),
            "markers", markers.toString(), "registry", registryLabel(craft), "loaded", describeCoverage(craft));
    }

    private dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap holdingMap() {
        if (holdingRef == null) holdingRef = SubLevelContainer.getContainer(level).getHoldingChunkMap();
        return holdingRef;
    }

    private void holdUnloadStage() {
        S1Facts.stage = "hold-unload";
        var uuid = craft.getUniqueId();
        holdingMap().moveToUnloaded(craft, new ChunkPos(originB));
        var handle = holdingMap().getHoldingSubLevel(uuid);
        check.accept("s1 unload entered holding map", handle != null);
        S1Facts.event("hold-unload", "entryPresent", handle != null,
            "inContainer", SubLevelContainer.getContainer(level).getSubLevel(uuid) != null);
    }

    private void holdLoadStage() {
        S1Facts.stage = "hold-load";
        var container = SubLevelContainer.getContainer(level);
        var uuid = craft.getUniqueId();
        var handle = holdingMap().getHoldingSubLevel(uuid);
        var present = container.getSubLevel(uuid);
        // Sable auto-reload can consume a holding entry whose destination is
        // loaded; record what was found and only load manually when present.
        S1Facts.event("hold-load-entry", "holdingEntryPresent", handle != null, "inContainer", present != null);
        if (handle != null) holdingMap().loadHoldingSubLevel(handle);
        var restored = (ServerSubLevel) container.getSubLevel(uuid);
        check.accept("s1 holding load restored same UUID", restored != null && restored.getUniqueId().equals(uuid));
        craft = restored;
        S1Facts.event("hold-load", "markers", IsolationRuntime.markers(restored).toString(),
            "registry", registryLabel(restored), "loaded", describeCoverage(restored));
    }

    private void splitStage() {
        S1Facts.stage = "split";
        var container = SubLevelContainer.getContainer(level);
        Set<UUID> beforeIds = new HashSet<>();
        for (var sub : container.getAllSubLevels()) beforeIds.add(sub.getUniqueId());
        for (int i = 0; i < 128; i++) craft.getHeatMapManager().tick();
        int beforeSplit = container.getAllSubLevels().size();
        BlockPos removedFloor = center.offset(3, -1, 0);
        level.removeBlock(removedFloor, false);
        for (int i = 0; i < 512 && container.getAllSubLevels().size() == beforeSplit; i++) craft.getHeatMapManager().tick();
        check.accept("s1 heatmap created split child", container.getAllSubLevels().size() > beforeSplit);
        for (var sub : container.getAllSubLevels()) {
            watch(sub.getUniqueId());
            if (!beforeIds.contains(sub.getUniqueId())) splitChildId = sub.getUniqueId();
        }
        S1Facts.event("split", "before", beforeSplit, "after", container.getAllSubLevels().size(),
            "removedFloor", removedFloor.toString(), "child", S1Verifier.shortId(splitChildId));
    }

    private void disassembleStage() {
        S1Facts.stage = "disassemble";
        var container = SubLevelContainer.getContainer(level);
        // The split kept the isolator with the parent floor; the marked
        // sublevel below is whichever craft still carries a marker and serves
        // as the disassembly target. The facts record its true identity.
        var marked = container.getAllSubLevels().stream()
            .filter(sub -> !IsolationRuntime.markers(sub).isEmpty()).findFirst().orElse(null);
        check.accept("s1 marked sublevel available for disassembly", marked != null);
        S1Facts.event("disassemble-target", "craft", marked == null ? "-" : S1Verifier.shortId(marked.getUniqueId()),
            "isSplitChild", marked != null && marked.getUniqueId().equals(splitChildId),
            "parentMarkers", IsolationRuntime.markers(craft).size());
        if (marked != null) {
            var target = new BlockPos(280, 120, 0);
            var transform = new SubLevelAssemblyHelper.AssemblyTransform(marked.getPlot().getCenterBlock(), target, 0, Rotation.NONE, level);
            var returned = IsolationRuntime.markers(marked).stream().map(transform::apply).toList();
            SimAssemblyHelper.disassembleSubLevel(level, marked, marked.getPlot().getCenterBlock(), target, Rotation.NONE, false);
            for (var marker : returned)
                check.accept("s1 disassembled marker returns inactive",
                    level.getBlockState(marker).is(FieldworkContent.ISOLATOR.get())
                        && !level.getBlockState(marker).getValue(IsolatorBlock.ACTIVE));
        }
        container.processSubLevelRemovals();
    }

    private void c2AssembleStage() {
        S1Facts.stage = "c2-assemble";
        for (int cx = 30; cx <= 33; cx++) level.setChunkForced(cx, 0, true);
        var origin2 = new BlockPos(500, 120, 0);
        var floor2 = new ArrayList<BlockPos>();
        for (int x = 0; x < 24; x++) floor2.add(origin2.offset(x, -1, 0));
        for (var p : floor2) level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
        craft2 = SubLevelAssemblyHelper.assembleBlocks(level, origin2, floor2, BoundingBox3i.from(floor2));
        watch(craft2.getUniqueId());
        center2 = craft2.getPlot().getCenterBlock();
        S1Facts.event("c2-assemble", "uuid", craft2.getUniqueId().toString(), "center", center2.toString(),
            "registry", registryLabel(craft2), "loaded", describeCoverage(craft2),
            "sublevels", SubLevelContainer.getContainer(level).getAllSubLevels().size());
    }

    private void c2MarkerStage() {
        S1Facts.stage = "c2-marker";
        level.setBlock(center2, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        var markers = IsolationRuntime.markers(craft2);
        check.accept("s1 multi-chunk plot marker visible", markers.contains(center2));
        S1Facts.event("c2-marker", "markers", markers.toString(), "registry", registryLabel(craft2));
    }

    private void c2ReleaseStage() {
        S1Facts.stage = "c2-release";
        level.removeBlock(center2, false);
        var key = IsolationRuntime.key(craft2);
        check.accept("s1 craft2 released after marker removal", state.registry().scope(key) == Scope.WORLD);
        level.setChunkForced(32, 0, false);
        S1Facts.event("c2-release", "loaded", describeCoverage(craft2),
            "chunk32Loaded", String.valueOf(level.hasChunk(32, 0)));
    }

    private void c2ObserveStage() {
        S1Facts.stage = "c2-observe";
        S1Facts.event("c2-observe", "loaded", describeCoverage(craft2),
            "chunk31Loaded", String.valueOf(level.hasChunk(31, 0)),
            "chunk32Loaded", String.valueOf(level.hasChunk(32, 0)),
            "registry", registryLabel(craft2));
    }

    private void teardownStage() {
        S1Facts.stage = "teardown";
        sample(); // final pre-teardown sample
        preTeardown = List.copyOf(watched);
        var container = SubLevelContainer.getContainer(level);
        for (var sub : List.copyOf(container.getAllSubLevels())) container.removeSubLevel(sub, SubLevelRemovalReason.REMOVED);
        container.processSubLevelRemovals();
        S1Facts.event("teardown", "watched", preTeardown.size(), "sublevelsLeft", container.getAllSubLevels().size());
    }

    private void postTeardownStage() {
        S1Facts.stage = "post-teardown";
        verifier.reconcile(tick); // fast-forward the ghost backstop to the exit window
        sample();
        int eagerPending = 0;
        int lazyPending = 0;
        for (var uuid : preTeardown) {
            var key = new CraftKey(Level.OVERWORLD, uuid);
            if (state.registry().scope(key) == Scope.PENDING) eagerPending++;
            if (verifier.answer(key) == Scope.PENDING) lazyPending++;
        }
        S1Facts.event("post-teardown", "watched", preTeardown.size(),
            "eagerPending", eagerPending, "lazyPending", lazyPending, "entries", verifier.entryCount());
        check.accept("s1 post-teardown eager forget covers watched crafts", eagerPending == preTeardown.size());
        check.accept("s1 post-teardown lazy answers pending", lazyPending == preTeardown.size());
    }

    private void finishChecks() {
        S1Facts.stage = "finish-checks";
        check.accept("s1 lazy published at least one WORLD claim", S1Facts.counter("publish.world") >= 1);
        check.accept("s1 cadence revalidation fired", S1Facts.counter("revalidate.run") >= 1);
        check.accept("s1 verifier retains no entries after teardown", verifier.entryCount() == 0);
    }

    private void finish() {
        S1Facts.stage = "done";
        S1Facts.event("diff-summary", "summary", diff.summary());
        S1Facts.event("verifier-state", "entries", verifier.stateDump());
        check.accept("s1 no unresolved eager/lazy divergences", diff.unresolved().isEmpty());
        check.accept("s1 dangerous divergences heal within cadence",
            diff.maxDangerousHealTicks() <= S1Verifier.REVALIDATE_INTERVAL);
        S1Facts.dump();
    }

    private void watch(UUID uuid) {
        if (uuid != null && !watched.contains(uuid)) {
            watched.add(uuid);
            S1Facts.event("watch.add", "craft", S1Verifier.shortId(uuid), "tick", tick);
        }
    }

    /** Per-tick sampled query diff: eager registry answer versus lazy shadow answer. */
    private void sample() {
        var container = SubLevelContainer.getContainer(level);
        for (var sub : List.copyOf(container.getAllSubLevels())) watch(sub.getUniqueId());
        for (var uuid : List.copyOf(watched)) {
            var sub = container.getSubLevel(uuid);
            var key = sub != null ? IsolationRuntime.key(sub) : new CraftKey(Level.OVERWORLD, uuid);
            diff.sample(uuid, state.registry().scope(key), verifier.answer(key), tick, S1Facts.stage);
        }
    }

    private String registryLabel(ServerSubLevel sub) {
        try {
            var snapshot = state.registry().snapshot(IsolationRuntime.key(sub));
            return snapshot.status() + " n=" + snapshot.positions().size();
        } catch (RuntimeException error) { return "error:" + error; }
    }

    private static String describeCoverage(ServerSubLevel sub) {
        if (sub == null) return "-";
        try {
            var positions = new ArrayList<String>();
            for (var holder : sub.getPlot().getLoadedChunks()) positions.add(holder.getPos().toString());
            return "n=" + positions.size() + " chunks=" + positions;
        } catch (RuntimeException error) { return "error:" + error; }
    }
}