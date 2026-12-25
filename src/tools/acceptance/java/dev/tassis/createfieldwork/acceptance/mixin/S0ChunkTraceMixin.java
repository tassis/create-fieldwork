package dev.tassis.createfieldwork.acceptance.mixin;

import dev.tassis.createfieldwork.acceptance.S0Probe;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * S0 read-only probe: counts every LevelChunk.setBlockState write per driver
 * stage and records marker transitions in detail. High counts during Sable-driven
 * stages (assembly/load/move) prove block traffic flows through the wrapped chunk
 * write path; zero counts with observed content changes would prove a silent
 * section-level write path instead.
 */
@Mixin(LevelChunk.class)
public abstract class S0ChunkTraceMixin {
    @Unique private static final boolean S0_ENABLED = "s0".equals(System.getProperty("fieldwork.acceptance.phase", ""));

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void s0$setBlockState(BlockPos pos, BlockState next, boolean moved, CallbackInfoReturnable<BlockState> ci) {
        if (!S0_ENABLED) return;
        S0Probe.count("setBlockState@" + S0Probe.stage);
        BlockState previous = ((LevelChunk) (Object) this).getBlockState(pos);
        boolean wasMarker = previous.is(FieldworkContent.ISOLATOR.get());
        boolean isMarker = next.is(FieldworkContent.ISOLATOR.get());
        if (wasMarker || isMarker) {
            S0Probe.event("chunk.setBlockState", "pos", pos.toString(), "previous", wasMarker, "next", isMarker,
                "moved", moved, "sableStack", S0Probe.sableFrames());
        }
    }
}
