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
import dev.tassis.createfieldwork.isolator.state.VerifiedMembership;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * S2-A shadow driver (docs/design/verified-membership.md section 10): runs the
 * S1 lifecycle matrix while the production verified-membership cache answers in
 * shadow. The cache is driven by real production wiring only: FieldworkChunkEvents
 * started/tick on the game bus call begin()/postTick(); this driver never advances
 * the cache itself. Parity oracle is ground truth from live block state
 * (IsolationRuntime.markers), not the eager registry: the registry is purely
 * marker-event driven and would mislabel marker-free crafts the cache correctly
 * verifies as WORLD. A Listener bridge copies cache counters/events into S1Facts.
 * S2 deviation from the S1 matrix: craft2's chunk-32 unforce moves after the
 * release so the finding-1 fix (bbox-chunk coverage basis, no center gate) is
 * directly observable as a WORLD claim.
 */
final class S2Acceptance {
    private static final int FINISH = 251;
    private static final int CADENCE_BOUND = 200; // VerifiedMembership.REVALIDATE_INTERVAL

    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private final FieldworkServerState state;
    private final VerifiedMembership.Listener bridge = new VerifiedMembership.Listener() {
        @Override public void count(String name) { S1Facts.count(name); }
        @Override public void event(String name, Map<String, Object> fields) {
            S1Facts.count("cache-event." + name);
            // Track the fault ghost's actual cleanup path: Sable rolls a
            // fault-discarded allocation back synchronously, so the cache's
            // ghost entry dies through observer.removed and the orphan
            // backstop stays unexercised insurance (same as the S1 matrix).
            if ("observer.removed".equals(name) && discardedUuid != null
                && shortId(discardedUuid).equals(String.valueOf(fields.get("craft")))) {
                ghostRemovedByObserver = true;
            }
            Object[] kv = new Object[fields.size() * 2];
            int i = 0;
            for (var field : fields.entrySet()) { kv[i++] = field.getKey(); kv[i++] = field.getValue(); }
            S1Facts.event(name, kv);
        }
    };
    private S1Diff diff;
    private final List<UUID> watched = new ArrayList<>();
    private List<UUID> preTeardown = List.of();
    private dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap holdingRef;

    private UUID discardedUuid;
    private boolean ghostRemovedByObserver;
    private ServerSubLevel craftA;
    private BlockPos aCenter;
    private ServerSubLevel craft;
    private BlockPos center;
    private BlockPos originB;
    private ServerSubLevel craft2;
    private BlockPos center2;
    private UUID splitChildId;
    private int tick;

    S2Acceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
        this.level = level;
        this.check = check;
        this.state = FieldworkStateAccess.get(level.getServer());
        // Re-asserted on first driver tick as well, in case begin() ran first.
        state.membership().setListener(bridge);
    }

    boolean tick(int ticks) {
        tick = ticks;
        if (diff == null) {
            diff = new S1Diff();
            state.membership().setListener(bridge);
        }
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
                    throw new IllegalStateException("s2 direct allocation observer failure");
                }
            }
        });
        try { container.allocateNewSubLevel(pose); }
        catch (IllegalStateException expected) {
            if (!expected.getMessage().equals("s2 direct allocation observer failure")) throw expected;
        }
        check.accept("s2 fault allocation discarded", discardedUuid != null
            && container.getSubLevel(discardedUuid) == null && container.getAllSubLevels().size() == before);
        check.accept("s2 fault rollback released the transaction",
            state.transitions().failedTokens().isEmpty() && !state.transitions().active());
        craftA = (ServerSubLevel) container.allocateNewSubLevel(pose);
        aCenter = craftA.getPlot().getCenterBlock();
        watch(craftA.getUniqueId());
        watch(discardedUuid);
        craftA.getPlot().newEmptyChunk(craftA.getPlot().getCenterChunk());
        level.setBlock(aCenter, Blocks.STONE.defaultBlockState(), 3);
        S1Facts.event("alloc", "aCenter", aCenter.toString(), "discarded", shortId(discardedUuid),
            "sublevels", container.getAllSubLevels().size());
    }

    private void aMarkerStage() {
        S1Facts.stage = "a-marker";
        level.setBlock(aCenter.above(), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        S1Facts.event("a-marker", "registry", registryLabel(craftA), "cacheState", cacheState(craftA));
    }

    private void aReleaseStage() {
        S1Facts.stage = "a-release";
        check.accept("s2 cache observed A marker as PRIVATE",
            state.membership().stateOf(IsolationRuntime.key(craftA)) == VerifiedMembership.State.PRIVATE);
        level.removeBlock(aCenter.above(), false);
        S1Facts.event("a-release", "registry", registryLabel(craftA));
    }

    private void aExplodeStage() {
        S1Facts.stage = "a-explode";
        check.accept("s2 cache released A after marker removal",
            state.membership().stateOf(IsolationRuntime.key(craftA)) != VerifiedMembership.State.PRIVATE);
        BlockPos bomb = aCenter.east(2);
        level.setBlock(bomb, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        String error = null;
        try {
            var explosion = new Explosion(level, null, bomb.getX() + 0.5, bomb.getY() + 0.5, bomb.getZ() + 0.5,
                3.0f, false, Explosion.BlockInteraction.DESTROY);
            explosion.explode();
            explosion.finalizeExplosion(true);
        } catch (RuntimeException exp) { error = exp.toString(); }
        check.accept("s2 explosion executed without error", error == null);
        S1Facts.event("explode", "error", String.valueOf(error),
            "bombGone", !level.getBlockState(bomb).is(FieldworkContent.ISOLATOR.get()),
            "cacheState", cacheState(craftA));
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
        check.accept("s2 assembled B carries a marker", !markers.isEmpty());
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
        check.accept("s2 unload entered holding map", handle != null);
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
        check.accept("s2 holding load restored same UUID", restored != null && restored.getUniqueId().equals(uuid));
        craft = restored;
        S1Facts.event("hold-load", "markers", IsolationRuntime.markers(restored).toString(),
            "registry", registryLabel(restored), "cacheState", cacheState(restored),
            "loaded", describeCoverage(restored));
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
        check.accept("s2 heatmap created split child", container.getAllSubLevels().size() > beforeSplit);
        for (var sub : container.getAllSubLevels()) {
            watch(sub.getUniqueId());
            if (!beforeIds.contains(sub.getUniqueId())) splitChildId = sub.getUniqueId();
        }
        S1Facts.event("split", "before", beforeSplit, "after", container.getAllSubLevels().size(),
            "removedFloor", removedFloor.toString(), "child", shortId(splitChildId));
    }

    private void disassembleStage() {
        S1Facts.stage = "disassemble";
        var container = SubLevelContainer.getContainer(level);
        // The split kept the isolator with the parent floor; the marked
        // sublevel below is whichever craft still carries a marker and serves
        // as the disassembly target. The facts record its true identity.
        var marked = container.getAllSubLevels().stream()
            .filter(sub -> !IsolationRuntime.markers(sub).isEmpty()).findFirst().orElse(null);
        check.accept("s2 marked sublevel available for disassembly", marked != null);
        S1Facts.event("disassemble-target", "craft", marked == null ? "-" : shortId(marked.getUniqueId()),
            "isSplitChild", marked != null && marked.getUniqueId().equals(splitChildId),
            "parentMarkers", IsolationRuntime.markers(craft).size());
        if (marked != null) {
            var target = new BlockPos(280, 120, 0);
            var transform = new SubLevelAssemblyHelper.AssemblyTransform(marked.getPlot().getCenterBlock(), target, 0, Rotation.NONE, level);
            var returned = IsolationRuntime.markers(marked).stream().map(transform::apply).toList();
            SimAssemblyHelper.disassembleSubLevel(level, marked, marked.getPlot().getCenterBlock(), target, Rotation.NONE, false);
            for (var marker : returned)
                check.accept("s2 disassembled marker returns inactive",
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
        check.accept("s2 multi-chunk plot marker visible", markers.contains(center2));
        S1Facts.event("c2-marker", "markers", markers.toString(), "cacheState", cacheState(craft2));
    }

    private void c2ReleaseStage() {
        S1Facts.stage = "c2-release";
        // S2 deviation: the chunk-32 unforce moves to c2-observe so the
        // marker-free craft can verify WORLD under the bbox-chunk coverage
        // basis (S1 finding-1) before coverage is deliberately lost.
        level.removeBlock(center2, false);
        S1Facts.event("c2-release", "markers", IsolationRuntime.markers(craft2).toString(),
            "registry", registryLabel(craft2));
    }

    private void c2ObserveStage() {
        S1Facts.stage = "c2-observe";
        check.accept("s2 finding-1 fixed: marker-free multi-chunk craft2 verifies WORLD",
            state.membership().stateOf(IsolationRuntime.key(craft2)) == VerifiedMembership.State.WORLD);
        level.setChunkForced(32, 0, false);
        S1Facts.event("c2-observe", "loaded", describeCoverage(craft2),
            "chunk31Loaded", String.valueOf(level.hasChunk(31, 0)),
            "chunk32Loaded", String.valueOf(level.hasChunk(32, 0)),
            "cacheState", cacheState(craft2));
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
        sample();
        int cachePending = 0;
        for (var uuid : preTeardown) {
            if (state.membership().answer(new CraftKey(Level.OVERWORLD, uuid)) == Scope.PENDING) cachePending++;
        }
        S1Facts.event("post-teardown", "watched", preTeardown.size(),
            "cachePending", cachePending, "entries", state.membership().entryCount());
        check.accept("s2 post-teardown cache answers pending for every watched craft",
            cachePending == preTeardown.size());
    }

    private void finishChecks() {
        S1Facts.stage = "finish-checks";
        check.accept("s2 cache published at least one WORLD claim", S1Facts.counter("publish.world") >= 1);
        check.accept("s2 cache published PRIVATE for observed markers", S1Facts.counter("publish.private") >= 1);
        check.accept("s2 real marker events drove cache invalidation", S1Facts.counter("marker.invalidate") >= 1);
        check.accept("s2 container observers fired for real lifecycle", S1Facts.counter("cache-event.observer.added") >= 1);
        check.accept("s2 fault ghost cleaned through observer.removed, ends ABSENT",
            ghostRemovedByObserver
                && state.membership().stateOf(new CraftKey(Level.OVERWORLD, discardedUuid)) == VerifiedMembership.State.ABSENT);
        check.accept("s2 cadence revalidation fired", S1Facts.counter("revalidate.run") >= 1);
        check.accept("s2 cache retains no entries after teardown", state.membership().entryCount() == 0);
    }

    private void finish() {
        S1Facts.stage = "done";
        S1Facts.event("diff-summary", "summary", diff.summary());
        S1Facts.event("cache-state", "entries", state.membership().stateDump());
        check.accept("s2 no unresolved ground-truth divergences", diff.unresolved().isEmpty());
        check.accept("s2 dangerous divergences heal within cadence",
            diff.maxDangerousHealTicks() <= CADENCE_BOUND);
        S1Facts.dump();
    }

    private void watch(UUID uuid) {
        if (uuid != null && !watched.contains(uuid)) {
            watched.add(uuid);
            S1Facts.event("watch.add", "craft", shortId(uuid), "tick", tick);
        }
    }

    /** Per-tick sampled parity: ground truth from live markers versus cache answer. */
    private void sample() {
        var container = SubLevelContainer.getContainer(level);
        for (var sub : List.copyOf(container.getAllSubLevels())) watch(sub.getUniqueId());
        for (var uuid : List.copyOf(watched)) {
            var sub = (ServerSubLevel) container.getSubLevel(uuid);
            var key = sub != null ? IsolationRuntime.key(sub) : new CraftKey(Level.OVERWORLD, uuid);
            diff.sample(uuid, truth(sub), state.membership().answer(key), tick, S1Facts.stage);
        }
    }

    /**
     * Ground truth, independent of the cache: a live craft with isolator
     * markers is private; a live marker-free craft is public; an absent craft
     * cannot be verified. The eager registry is not used as an oracle here
     * because it only learns through marker events and would mislabel
     * marker-free crafts the cache correctly verifies.
     */
    private Scope truth(ServerSubLevel craft) {
        if (craft == null) return Scope.PENDING;
        var markers = IsolationRuntime.markers(craft);
        return markers.isEmpty() ? Scope.WORLD : Scope.privateCraft(IsolationRuntime.key(craft));
    }

    private String cacheState(ServerSubLevel sub) {
        return sub == null ? "-" : state.membership().stateOf(IsolationRuntime.key(sub)).name();
    }

    private String registryLabel(ServerSubLevel sub) {
        try {
            var snapshot = state.registry().snapshot(IsolationRuntime.key(sub));
            return snapshot.status() + " n=" + snapshot.positions().size();
        } catch (RuntimeException error) { return "error:" + error; }
    }

    private static String shortId(UUID uuid) {
        return uuid == null ? "-" : uuid.toString().substring(0, 8);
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