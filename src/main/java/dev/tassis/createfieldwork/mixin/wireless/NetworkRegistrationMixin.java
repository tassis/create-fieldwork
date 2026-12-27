package dev.tassis.createfieldwork.mixin.wireless;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.controller.routing.ControllerEndpoint;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;

/** Local visibility cache invalidation, including upstream's last-member removal early return. */
@Mixin(value = RedstoneLinkNetworkHandler.class, remap = false)
public abstract class NetworkRegistrationMixin {
    @WrapMethod(method = "addToNetwork")
    private void fieldwork$added(LevelAccessor level, IRedstoneLinkable endpoint, Operation<Void> upstream) {
        if (!(level instanceof ServerLevel server)) {
            upstream.call(level, endpoint);
            return;
        }
        var state = FieldworkStateAccess.get(server.getServer());
        state.invalidateVisibility();
        if (!(endpoint instanceof ControllerEndpoint)) {
            upstream.call(level, endpoint);
            if (endpoint instanceof LinkBehaviour behaviour) {
                state.publications().published(server, behaviour.blockEntity.getBlockPos());
            }
            return;
        }

        // Only manual entries carry Fieldwork's packet provenance. Leaving a
        // newly inserted one behind on failure would orphan its authority.
        boolean present = fieldwork$present(server, endpoint);
        var controllers = state.controllers();
        var snapshot = controllers.beginNativeAdd(endpoint, server);
        try {
            upstream.call(level, endpoint);
            controllers.nativeAdded(server, endpoint);
        } catch (RuntimeException | Error error) {
            try {
                if (!present && fieldwork$present(server, endpoint)) {
                    com.simibubi.create.Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(server, endpoint);
                }
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != error) error.addSuppressed(cleanup);
            }
            try {
                controllers.nativeAddFailed(snapshot);
            } catch (RuntimeException | Error rollback) {
                if (rollback != error) error.addSuppressed(rollback);
            }
            throw error;
        }
    }

    @WrapMethod(method = "removeFromNetwork")
    private void fieldwork$removed(LevelAccessor level, IRedstoneLinkable endpoint, Operation<Void> upstream) {
        if (!(level instanceof ServerLevel server)) {
            upstream.call(level, endpoint);
            return;
        }
        var state = FieldworkStateAccess.get(server.getServer());
        state.invalidateVisibility();
        if (!(endpoint instanceof ControllerEndpoint)) {
            upstream.call(level, endpoint);
            return;
        }
        try {
            upstream.call(level, endpoint);
        } catch (RuntimeException | Error error) {
            state.controllers().nativeRemovalFailed(server, endpoint);
            throw error;
        }
        state.controllers().nativeRemoved(server, endpoint);
    }

    @WrapMethod(method = "onUnloadWorld(Lnet/minecraft/world/level/LevelAccessor;)V")
    private void fieldwork$unloaded(LevelAccessor level, Operation<Void> upstream) {
        upstream.call(level);
        if (level instanceof ServerLevel server)
            FieldworkStateAccess.get(server.getServer()).controllers().levelUnloaded(server);
    }

    private static boolean fieldwork$present(LevelAccessor level, IRedstoneLinkable endpoint) {
        var bucket = com.simibubi.create.Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(endpoint.getNetworkKey());
        if (bucket == null) return false;
        for (var candidate : bucket) if (candidate == endpoint) return true;
        return false;
    }
}
