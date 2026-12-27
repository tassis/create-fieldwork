package dev.tassis.createfieldwork.mixin.controller.session;

import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Selected-slot writes bypass inventory mutators. Drops already call Inventory.removeItem. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PlayerActionMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleSetCarriedItem", at = @At("RETURN"), require = 1, allow = 1)
    private void fieldwork$selected(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        if (!player.server.isSameThread()) return;
        FieldworkStateAccess.get(player.server).controllers().reconcilePlayer(player.getUUID());
    }
}
