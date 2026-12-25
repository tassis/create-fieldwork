package dev.tassis.createfieldwork.acceptance.mixin;

import dev.tassis.createfieldwork.acceptance.S0Probe;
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
 * S0 read-only probe: records every IsolatorBlock onPlace/onRemove callback with
 * the driver stage and whether Sable frames are on the stack. Tells us whether
 * Sable-driven block traffic (assembly, holding load, explosions) reaches ordinary
 * block callbacks or bypasses them silently.
 */
@Mixin(value = IsolatorBlock.class, remap = false)
public abstract class S0TraceMixin {
    @Unique private static final boolean S0_ENABLED = "s0".equals(System.getProperty("fieldwork.acceptance.phase", ""));

    @Inject(method = "onPlace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V", at = @At("HEAD"))
    private void s0$onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moved, CallbackInfo ci) {
        if (!S0_ENABLED) return;
        S0Probe.event("isolator.onPlace", "pos", pos.toString(), "moved", moved, "sableStack", S0Probe.sableFrames());
    }

    @Inject(method = "onRemove(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V", at = @At("HEAD"))
    private void s0$onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved, CallbackInfo ci) {
        if (!S0_ENABLED) return;
        S0Probe.event("isolator.onRemove", "pos", pos.toString(), "moved", moved, "sableStack", S0Probe.sableFrames());
    }
}
