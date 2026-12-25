package dev.tassis.createfieldwork.isolator.lifecycle;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.tassis.createfieldwork.isolator.state.MarkerPosition;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.isolator.state.IsolatorBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashSet;
import java.util.Set;

/** Derived visuals never roll back a committed radio policy; failed synchronization is retried cold. */
public final class VisualUpdates {
    private final FieldworkServerState state;
    private final Set<MarkerPosition> pending = new HashSet<>();
    public VisualUpdates(FieldworkServerState state) { this.state = state; }
    public int pendingCount() { state.checkThread(); return pending.size(); }

    public void update(ServerLevel level, BlockPos pos) {
        state.checkThread();
        MarkerPosition position = new MarkerPosition(level.dimension(), pos);
        try {
            boolean active = false;
            if (IsolatorBlocks.marker(level.getBlockState(pos))) {
                var owner = Sable.HELPER.getContaining(level, pos);
                if (owner != null) {
                    active = state.membership().indexed(IsolationRuntime.key(owner), pos);
                }
                IsolationRuntime.visual(level, pos, active);
            }
            pending.remove(position);
        } catch (RuntimeException | LinkageError | AssertionError error) {
            if (pending.add(position)) LogUtils.getLogger().warn("Fieldwork visual synchronization queued at {}; radio policy remains committed", position, error);
        }
    }

    /** Queue a cold visual retry after a failed direct marker-callback synchronization. */
    public void queue(ServerLevel level, BlockPos pos, Throwable error) {
        state.checkThread();
        if (pending.add(new MarkerPosition(level.dimension(), pos)))
            LogUtils.getLogger().warn("Fieldwork visual synchronization queued at {}; radio policy remains committed", pos, error);
    }

    public void retry() {
        state.checkThread();
        int budget = 128;
        for (var position : Set.copyOf(pending)) {
            if (budget-- == 0) break;
            var level = state.server().getLevel(position.dimension());
            if (level == null) pending.remove(position);
            else if (level.hasChunkAt(position.pos())) update(level, position.pos());
        }
    }
    public void clear() { state.checkThread(); pending.clear(); }
}