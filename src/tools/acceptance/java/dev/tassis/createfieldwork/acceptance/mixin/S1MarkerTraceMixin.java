package dev.tassis.createfieldwork.acceptance.mixin;

import dev.tassis.createfieldwork.acceptance.S1Verifier;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * S1 shadow invalidation seam: the lazy verifier's marker-event hook, using the
 * same proven IsolatorBlock onPlace/onRemove callbacks S0 traced. Read-only with
 * respect to production state; only active during the s1 phase. The `present`
 * value is recomputed from the live block state because the onRemove HEAD still
 * sees the marker before the AIR write; the verifier's next scan decides truth.
 */
@Mixin(value = IsolatorBlock.class, remap = false)
public abstract class S1MarkerTraceMixin {
    @Unique private static final boolean S1_ENABLED = "s1".equals(System.getProperty("fieldwork.acceptance.phase", ""));

    @Inject(method = "onPlace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V", at = @At("HEAD"))
    private void s1$onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moved, CallbackInfo ci) {
        if (!S1_ENABLED) return;
        S1Verifier.markerCallback(level, pos);
    }

    @Inject(method = "onRemove(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V", at = @At("HEAD"))
    private void s1$onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved, CallbackInfo ci) {
        if (!S1_ENABLED) return;
        S1Verifier.markerCallback(level, pos);
    }
}