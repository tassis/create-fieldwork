package dev.tassis.createfieldwork.acceptance;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * S0 empirical probes for the lazy verified-membership proposal
 * (docs/design/verified-membership.md section 10). Facts only; assertions cover
 * probe mechanics, never the empirical answers themselves. Every observed event
 * is tagged with the driver stage, so a tag proves synchronous execution inside
 * that stage's call. Stages are spread over ticks so Sable's queued holding
 * processing (processChanges) can be observed between manual calls. Results
 * land in s0-facts.json and the findings doc.
 *
 * <p>Plot blocks live in the host (overworld) level's chunk system at far-away
 * plot-space coordinates, routed through Sable plot holders inside
 * ServerChunkCache; events therefore record Level identity hashes so the
 * findings doc can verify which level each write/callback landed in.
 */
final class S0ProbeAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private final List<String> tickFrames = new ArrayList<>();
    private int observerTicks;

    private ServerSubLevel craft;
    private java.util.UUID uuid;
    private BlockPos center;
    private BlockPos origin;
    private ServerSubLevel craft2;
    private BlockPos origin2;

    S0ProbeAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
        this.level = level;
        this.check = check;
    }

    /**
     * Stage schedule; mirrors the OwnershipAcceptance final-tick contract. A
     * failing stage is recorded as a fact and never aborts the run, so a partial
     * probe still dumps its evidence at the finish tick.
     */
    boolean tick(int ticks) {
        boolean done = false;
        try {
            switch (ticks) {
                case 21 -> runStages();
                case 23 -> unloadStage();
                case 25 -> loadStage();
                case 27 -> moveUnloadStage();
                case 29 -> moveObserveStage();
                case 31 -> moveLoadStage();
                case 33 -> coverageSetupStage();
                case 35 -> coverageUnforceStage();
                case 37 -> coverageObserve("coverage-observe");
                case 41 -> coverageRestoreStage();
                case 43 -> coverageObserve("coverage-reobserve");
                case 45 -> { finish(); done = true; }
                default -> { }
            }
        } catch (RuntimeException error) {
            S0Probe.event("stage-error", "ticks", ticks, "error", String.valueOf(error));
            done = ticks >= 45;
        }
        return done;
    }

    private void runStages() {
        var container = SubLevelContainer.getContainer(level);
        var holding = container.getHoldingChunkMap();
        holdingRef = holding;
        origin = new BlockPos(320, 120, 0);
        level.setChunkForced(origin.getX() >> 4, origin.getZ() >> 4, true);
        level.setChunkForced((origin.getX() + 48) >> 4, origin.getZ() >> 4, true);
        registerObserver(container);

        // World setup: floor platform plus one marker, all before any Sable traffic.
        S0Probe.stage = "world-setup";
        S0Probe.event("overworld-identity", "levelHash", System.identityHashCode(level),
            "levelClass", level.getClass().getSimpleName());
        var floor = List.of(origin.below(), origin.east().below());
        for (var p : floor) level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
        BlockPos worldMarker = origin;
        level.setBlock(worldMarker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);

        // Assembly: does assembleBlocks fire observer/block callbacks synchronously?
        S0Probe.stage = "assemble";
        craft = SubLevelAssemblyHelper.assembleBlocks(level, origin, floor, BoundingBox3i.from(floor));
        center = craft.getPlot().getCenterBlock();
        uuid = craft.getUniqueId();
        S0Probe.event("assembled", "uuid", uuid.toString(), "center", center.toString(),
            "plotClass", craft.getPlot().getClass().getSimpleName(),
            "craftLevelHash", System.identityHashCode(craft.getLevel()),
            "craftLevelClass", craft.getLevel().getClass().getSimpleName(),
            "craftLevelDimension", String.valueOf(craft.getLevel().dimension().location()),
            "loadedChunks", describeChunks(craft));

        // In-ship placement via the ordinary move path (Create assembly move).
        var transform = new SubLevelAssemblyHelper.AssemblyTransform(worldMarker, center, 0, Rotation.NONE, level);
        SubLevelAssemblyHelper.moveBlocks(level, transform, List.of(worldMarker));
        var afterMove = IsolationRuntime.markers(craft);
        check.accept("s0 marker visible by plot scan immediately after move", afterMove.contains(center));
        S0Probe.event("after-move", "markers", afterMove.toString(),
            "registry", registrySnapshot(craft));

        // In-ship direct setBlock place, still inside the plot footprint.
        S0Probe.stage = "inship-place";
        BlockPos placed = center.east();
        level.setBlock(placed, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        S0Probe.event("inship-place-after", "registry", registrySnapshot(craft),
            "state", level.getBlockState(placed).is(FieldworkContent.ISOLATOR.get()));

        // In-ship direct removeBlock.
        S0Probe.stage = "inship-break";
        level.removeBlock(placed, false);
        S0Probe.event("inship-break-after", "registry", registrySnapshot(craft));

        // Explosion within plot bounds. explode() only collects; NeoForge's
        // default IBlockExtension.onBlockExploded performs the AIR write, so
        // finalizeExplosion(true) is required for actual destruction.
        S0Probe.stage = "explode";
        BlockPos bomb = center.east(3);
        level.setBlock(bomb, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        S0Probe.event("explode-before", "registry", registrySnapshot(craft));
        String explodeError = null;
        try {
            var explosion = new Explosion(level, null, bomb.getX() + 0.5, bomb.getY() + 0.5, bomb.getZ() + 0.5,
                3.0f, false, Explosion.BlockInteraction.DESTROY);
            explosion.explode();
            explosion.finalizeExplosion(true);
        } catch (RuntimeException error) {
            explodeError = error.toString();
        }
        check.accept("s0 explosion executed without error", explodeError == null);
        S0Probe.event("explode-after", "error", String.valueOf(explodeError),
            "bombMarkerStillThere", level.getBlockState(bomb).is(FieldworkContent.ISOLATOR.get()),
            "centerMarkerStillThere", level.getBlockState(center).is(FieldworkContent.ISOLATOR.get()),
            "registry", registrySnapshot(craft),
            "sublevels", SubLevelContainer.getContainer(level).getAllSubLevels().size());
    }

    private dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap holdingRef;

    /** Lazily (re-)acquires the holding map so an early stage failure cannot NPE later stages. */
    private dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap holdingMap() {
        if (holdingRef == null) {
            holdingRef = SubLevelContainer.getContainer(level).getHoldingChunkMap();
        }
        return holdingRef;
    }

    private void unloadStage() {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = "unload";
        if (craft == null) { S0Probe.event("unload", "skipped", "no craft"); return; }
        holdingMap().moveToUnloaded(craft, new ChunkPos(origin));
        var handle = holdingMap().getHoldingSubLevel(uuid);
        check.accept("s0 unload entered holding map", handle != null);
        S0Probe.event("unload-after", "stillContainer", container.getSubLevel(uuid) != null,
            "holdingEntry", String.valueOf(handle),
            "sublevels", container.getAllSubLevels().size());
    }

    private void loadStage() {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = "load";
        var handle = holdingMap().getHoldingSubLevel(uuid);
        var present = container.getSubLevel(uuid);
        // The entry may already be gone: queued holding processing can consume a
        // holding entry whose destination chunk is loaded. Record which state the
        // probe found, then only manually load when an entry actually exists.
        S0Probe.event("load-entry-state", "holdingEntryPresent", handle != null,
            "inContainer", present != null,
            "center", present == null ? "-" : present.getPlot().getCenterBlock().toString(),
            "sublevels", container.getAllSubLevels().size());
        if (handle != null) {
            holdingMap().loadHoldingSubLevel(handle);
        }
        var restored = (ServerSubLevel) container.getSubLevel(uuid);
        check.accept("s0 holding load restored same UUID", restored != null && restored.getUniqueId().equals(uuid));
        craft = restored;
        S0Probe.event("load-after", "markersImmediate", restored == null ? "-" : IsolationRuntime.markers(restored).toString(),
            "registry", restored == null ? "-" : registrySnapshot(restored),
            "loadedChunks", describeChunks(restored));
    }

    private void moveUnloadStage() {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = "move-unload";
        if (craft == null) { S0Probe.event("move-unload", "skipped", "no craft"); return; }
        moveFrom = craft.getPlot().getCenterBlock();
        S0Probe.event("move-unload-before", "center", moveFrom.toString(),
            "registry", registrySnapshot(craft));
        var dest = new ChunkPos(origin.east(48));
        holdingMap().moveToUnloaded(craft, dest);
        var handle = holdingMap().getHoldingSubLevel(uuid);
        S0Probe.event("move-unload-after", "stillContainer", container.getSubLevel(uuid) != null,
            "holdingEntry", String.valueOf(handle), "dest", dest.toString());
    }

    private BlockPos moveFrom;

    /** Pure observation: did queued holding processing reload or move anything by itself? */
    private void moveObserveStage() {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = "move-observe";
        var present = container.getSubLevel(uuid);
        var handle = holdingMap().getHoldingSubLevel(uuid);
        S0Probe.event("move-observe", "inContainer", present != null,
            "center", present == null ? "-" : present.getPlot().getCenterBlock().toString(),
            "holdingEntry", String.valueOf(handle));
    }

    private void moveLoadStage() {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = "move-load";
        var handle = holdingMap().getHoldingSubLevel(uuid);
        if (handle != null) {
            holdingMap().loadHoldingSubLevel(handle);
        }
        var relocated = (ServerSubLevel) container.getSubLevel(uuid);
        check.accept("s0 move retained same UUID", relocated == null || relocated.getUniqueId().equals(uuid));
        S0Probe.event("move-load-after", "hadHoldingEntry", handle != null,
            "centerBefore", moveFrom == null ? "-" : moveFrom.toString(),
            "centerAfter", relocated == null ? "-" : relocated.getPlot().getCenterBlock().toString(),
            "markers", relocated == null ? "-" : IsolationRuntime.markers(relocated).toString(),
            "registry", relocated == null ? "-" : registrySnapshot(relocated));
        if (relocated != null) craft = relocated;
    }

    /**
     * Coverage semantics (proposal §10): a second craft whose floor spans two
     * overworld chunks, assembled with both chunks force-loaded. Later stages
     * drop the forced flag on the second chunk and observe what the plot
     * reports, which pins down the API surface for R1's full-coverage rule.
     */
    private void coverageSetupStage() {
        S0Probe.stage = "coverage-setup";
        origin2 = new BlockPos(400, 120, 0);
        level.setChunkForced(origin2.getX() >> 4, origin2.getZ() >> 4, true);
        level.setChunkForced((origin2.getX() + 23) >> 4, origin2.getZ() >> 4, true);
        var floor2 = new ArrayList<BlockPos>();
        for (int x = 0; x < 24; x++) floor2.add(origin2.offset(x, -1, 0));
        for (var p : floor2) level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(origin2, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        craft2 = SubLevelAssemblyHelper.assembleBlocks(level, origin2, floor2, BoundingBox3i.from(floor2));
        BlockPos center2 = craft2.getPlot().getCenterBlock();
        S0Probe.event("coverage-assembled", "uuid", craft2.getUniqueId().toString(),
            "center", center2.toString(),
            "loadedChunks", describeCoverage(craft2),
            "markers", IsolationRuntime.markers(craft2).toString(),
            "registry", registrySnapshot(craft2),
            "sublevels", SubLevelContainer.getContainer(level).getAllSubLevels().size());

        // Transfer the marker into the multi-chunk plot so coverage stages
        // observe a genuinely marker-bearing plot (mirrors runStages' move).
        var transform2 = new SubLevelAssemblyHelper.AssemblyTransform(origin2, center2, 0, Rotation.NONE, level);
        SubLevelAssemblyHelper.moveBlocks(level, transform2, List.of(origin2));
        var afterMove2 = IsolationRuntime.markers(craft2);
        check.accept("s0 coverage plot marker visible after move", afterMove2.contains(center2));
        S0Probe.event("coverage-after-move", "markers", afterMove2.toString(),
            "registry", registrySnapshot(craft2));
    }

    private void coverageUnforceStage() {
        S0Probe.stage = "coverage-unforce";
        // Chunk (26,0) loses its forced flag; with no players it becomes
        // unload-eligible. Nothing else touches the plot directly.
        level.setChunkForced((origin2.getX() + 23) >> 4, origin2.getZ() >> 4, false);
        S0Probe.event("coverage-unforce", "loadedChunks", describeCoverage(craft2),
            "chunkLoaded", String.valueOf(level.hasChunk((origin2.getX() + 23) >> 4, origin2.getZ() >> 4)));
    }

    private void coverageRestoreStage() {
        S0Probe.stage = "coverage-restore";
        level.setChunkForced((origin2.getX() + 23) >> 4, origin2.getZ() >> 4, true);
        S0Probe.event("coverage-restore", "loadedChunks", describeCoverage(craft2),
            "chunkLoaded", String.valueOf(level.hasChunk((origin2.getX() + 23) >> 4, origin2.getZ() >> 4)));
    }

    private void coverageObserve(String stageName) {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = stageName;
        var present = craft2 == null ? null : (ServerSubLevel) container.getSubLevel(craft2.getUniqueId());
        S0Probe.event("coverage-state", "inContainer", present != null,
            "loadedChunks", describeCoverage(present),
            "chunk26Loaded", String.valueOf(level.hasChunk(26, 0)),
            "chunk25Loaded", String.valueOf(level.hasChunk(25, 0)),
            "markers", present == null ? "-" : IsolationRuntime.markers(present).toString(),
            "registry", present == null ? "-" : registrySnapshot(present),
            "sublevels", container.getAllSubLevels().size());
    }

    /** Loaded-chunk positions of a plot, via the proven reflective holder access. */
    private static String describeCoverage(ServerSubLevel sub) {
        if (sub == null) return "-";
        try {
            var chunks = sub.getPlot().getLoadedChunks();
            var positions = new ArrayList<String>();
            if (chunks instanceof java.util.Collection<?> collection) {
                for (var holder : collection) {
                    try {
                        var chunk = holder.getClass().getMethod("getChunk").invoke(holder);
                        var pos = chunk.getClass().getMethod("getPos").invoke(chunk);
                        positions.add(String.valueOf(pos));
                    } catch (ReflectiveOperationException inner) {
                        positions.add("holder-error:" + inner);
                    }
                }
            }
            int size = chunks instanceof java.util.Collection<?> collection ? collection.size() : -1;
            return "n=" + size + " chunks=" + positions;
        } catch (RuntimeException error) {
            return "error:" + error;
        }
    }

    private void finish() {
        var container = SubLevelContainer.getContainer(level);
        S0Probe.stage = "ticks";
        S0Probe.event("observer-tick-summary", "calls", observerTicks, "sableCallSites", tickFrames);
        S0Probe.event("post-stages-state", "sublevels", container.getAllSubLevels().size());
        for (var sub : List.copyOf(container.getAllSubLevels())) {
            container.removeSubLevel(sub, SubLevelRemovalReason.REMOVED);
        }
        container.processSubLevelRemovals();
        S0Probe.stage = "done";
        S0Probe.dump();
    }

    private void registerObserver(SubLevelContainer container) {
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelAdded(SubLevel added) {
                S0Probe.event("observer.onSubLevelAdded", "uuid", added.getUniqueId().toString(),
                    "sableStack", S0Probe.sableFrames());
            }
            @Override public void onSubLevelRemoved(SubLevel removed, SubLevelRemovalReason reason) {
                S0Probe.event("observer.onSubLevelRemoved", "uuid", removed.getUniqueId().toString(),
                    "reason", String.valueOf(reason), "sableStack", S0Probe.sableFrames());
            }
            @Override public void tick(SubLevelContainer ticking) {
                observerTicks++;
                if (tickFrames.size() < 3) {
                    var frames = S0Probe.sableFrameSignatures(4);
                    if (!frames.isEmpty()) tickFrames.add("call" + observerTicks + ":" + frames);
                }
            }
        });
    }

    private String registrySnapshot(ServerSubLevel sub) {
        try {
            var state = FieldworkStateAccess.get(level.getServer());
            var snapshot = state.registry().snapshot(IsolationRuntime.key(sub));
            return snapshot.status() + " positions=" + snapshot.positions();
        } catch (RuntimeException error) {
            return "error:" + error;
        }
    }

    private static String describeChunks(ServerSubLevel sub) {
        if (sub == null) return "-";
        try {
            var chunks = sub.getPlot().getLoadedChunks();
            int size = -1;
            String holderLevels = "-";
            if (chunks instanceof java.util.Collection<?> collection) {
                size = collection.size();
                var levels = new ArrayList<String>();
                for (var holder : collection) {
                    try {
                        var chunk = holder.getClass().getMethod("getChunk").invoke(holder);
                        var chunkLevel = chunk.getClass().getMethod("getLevel").invoke(chunk);
                        levels.add(chunk.getClass().getSimpleName() + "@"
                            + System.identityHashCode(chunkLevel) + "/"
                            + chunkLevel.getClass().getSimpleName());
                    } catch (ReflectiveOperationException inner) {
                        levels.add("holder-error:" + inner);
                    }
                }
                holderLevels = String.join(",", levels);
            } else if (chunks instanceof Map<?, ?> map) {
                size = map.size();
            }
            return chunks.getClass().getSimpleName() + "[" + size + "] holders=" + holderLevels;
        } catch (RuntimeException error) {
            return "error:" + error;
        }
    }
}