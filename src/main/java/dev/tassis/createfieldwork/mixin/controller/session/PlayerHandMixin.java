package dev.tassis.createfieldwork.mixin.controller.session;

import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Direct hand replacement seam used by swaps, crafting and server-side item replacement. */
@Mixin(Player.class)
public abstract class PlayerHandMixin {
    @Inject(method = "setItemSlot", at = @At("RETURN"), require = 1, allow = 1)
    private void fieldwork$handChanged(EquipmentSlot slot, ItemStack stack, CallbackInfo ci) {
        if (slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND) return;
        if (!((Object) this instanceof ServerPlayer player) || !player.server.isSameThread()) return;
        FieldworkStateAccess.get(player.server).controllers().reconcilePlayer(player.getUUID());
    }
}
