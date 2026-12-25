package dev.tassis.createfieldwork.isolator.lifecycle;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.tassis.createfieldwork.isolator.lifecycle.TransitionCoordinator.Position;
import dev.tassis.createfieldwork.isolator.lifecycle.TransitionCoordinator.Transaction;
import dev.tassis.createfieldwork.isolator.lifecycle.TransitionCoordinator.View;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.wireless.refresh.RefreshScope;
import dev.tassis.createfieldwork.wireless.refresh.WirelessRefresh;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Build a fresh view for each attempt. The coordinator owns all barriers until commit returns. */
record TransitionPublication(FieldworkServerState state, TransitionCapture capture) {
    Set<Position> commit(Transaction tx) {
        for (var level : tx.levels) {
            if (state.server().getLevel(level) == null) return null;
        }
        var candidate = reconstruct(tx);
        var grants = state.bindings().candidate(candidate, tx.positions);
        tx.devices.addAll(grants.changedDevices());
        capture.controllers(tx);
        var view = new View(tx.id, candidate, grants.grants());
        if (!refresh(tx, view)) return null;

        var updates = new HashSet<>(tx.positions);
        for (var key : tx.crafts) {
            var markers = candidate.get(key);
            if (markers == null) {
                state.registry().forget(key);
            } else {
                state.registry().publish(key, markers);
                for (var pos : markers) updates.add(new Position(key.dimension(), pos));
            }
        }
        state.publications().reclassify(view);
        state.publicationCommitted();
        return updates;
    }

    private Map<CraftKey, Set<BlockPos>> reconstruct(Transaction tx) {
        var candidate = new HashMap<CraftKey, Set<BlockPos>>();
        for (var key : tx.crafts) {
            var level = state.server().getLevel(key.dimension());
            var craft = SubLevelContainer.getContainer(level).getSubLevel(key.id());
            if (!(craft instanceof ServerSubLevel loaded) || craft.isRemoved()) continue;
            for (var chunk : loaded.getPlot().getLoadedChunks()) {
                state.publications().trackChunk(level, chunk.getChunk());
                state.refresh().trackChunk(level, chunk.getChunk());
            }
            candidate.put(key, IsolationRuntime.markers(loaded));
        }
        return candidate;
    }

    private boolean refresh(Transaction tx, View view) {
        // Preserve frequencies which disappeared when the source moved.
        tx.refreshScope = tx.refreshScope.union(state.refresh().affected(tx.levels, tx.crafts, tx.positions));
        if (tx.unknownSources) {
            for (var dimension : tx.levels) {
                tx.refreshScope = tx.refreshScope.union(RefreshScope.level(dimension));
            }
        }
        tx.refreshScope = tx.refreshScope.union(capture.stageControllers(tx, view));
        long epoch = state.visibilityEpoch();
        try {
            if (tx.movedReceivers.isEmpty()) {
                state.refresh().refresh(view, tx.refreshScope);
            } else {
                state.refresh().refresh(view, tx.refreshScope, tx.movedReceivers);
            }
        } catch (WirelessRefresh.Unstable conflict) {
            if (!tx.retryable) throw conflict;
            return false;
        }
        return state.visibilityEpoch() == epoch;
    }
}
