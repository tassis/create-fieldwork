package dev.tassis.createfieldwork.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Index supported loaded transmitters on the cold chunk path, including packed block entities. */
public final class FieldworkChunkEvents {
    private FieldworkChunkEvents() {}
    public static void started(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        var state = FieldworkStateAccess.get(event.getServer());
        state.membership().begin(event.getServer());
        state.transitions().finishInitialization();
    }

    public static void loaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        ordered(level, chunk.getPos(), () -> {
            var state = FieldworkStateAccess.get(level.getServer());
            state.publications().trackChunk(level, chunk);
            state.refresh().trackChunk(level, chunk);
            state.bindings().trackChunk(level, chunk);
        });
    }

    public static void tick(ServerTickEvent.Post event) {
        var state = FieldworkStateAccess.get(event.getServer());
        state.transitions().retryPending();
        state.visuals().retry();
        state.controllers().postTick();
        state.membership().postTick();
    }

    public static void changedDimension(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
            FieldworkStateAccess.get(player.server).playerSessions().bind(player);
    }

    public static void cloned(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof net.minecraft.server.level.ServerPlayer original) ||
            !(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer replacement)) return;
        var state = FieldworkStateAccess.get(original.server);
        // The old identity must be gone (and its endpoints withdrawn) before the
        // already-created replacement can become the current UUID session.
        state.controllers().playerRemoved(original);
        state.playerSessions().bind(replacement);
    }

    public static void loggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)) return;
        var server = player.server;
        Runnable cleanup = () -> {
            if (!server.isStopped()) FieldworkStateAccess.get(server).controllers().playerRemoved(player);
        };
        if (server.isSameThread()) cleanup.run();
        else server.execute(cleanup);
    }

    public static void unloaded(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var chunk = event.getChunk().getPos();
        ordered(level, chunk, () -> {
            var state = FieldworkStateAccess.get(level.getServer());
            state.publications().unloaded(level, chunk);
            state.refresh().unloaded(level, chunk);
            state.bindings().unloaded(level, chunk);
        });
    }

    private static void ordered(ServerLevel level, net.minecraft.world.level.ChunkPos chunk, Runnable operation) {
        var server = level.getServer();
        var order = FieldworkStateAccess.get(server).chunkEvents();
        long generation = order.begin(level.dimension(), chunk);
        Runnable current = () -> {
            if (!order.claim(level.dimension(), chunk, generation) || server.isStopped()) return;
            operation.run();
        };
        if (server.isSameThread()) current.run();
        else server.execute(current);
    }
}
