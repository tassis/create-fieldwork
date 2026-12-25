package dev.tassis.createfieldwork.acceptance.mixin;

import com.mojang.logging.LogUtils;
import dev.tassis.createfieldwork.isolator.lifecycle.TransitionCoordinator;
import dev.tassis.createfieldwork.isolator.lifecycle.TransitionCoordinator.Position;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only probes. Observe the actual frame and holder indexes, never recompute join policy. */
@Mixin(value = TransitionCoordinator.class, remap = false)
public abstract class SplitTraceMixin {
    @Shadow @Final private Deque<?> stack;
    @Shadow @Final private Map<CraftKey, Set<Long>> crafts;
    @Shadow @Final private Map<Position, Set<Long>> positions;

    @Unique private final boolean acceptance$trace = "split".equals(System.getProperty("fieldwork.acceptance.phase"));

    @Unique
    private static Object acceptance$field(Object target, String name) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    @Unique
    private static Object acceptance$id(Object tx) {
        return acceptance$field(tx, "id");
    }

    @Inject(method = "begin(Ljava/lang/String;Lnet/minecraft/server/level/ServerLevel;Ljava/lang/Iterable;)V", at = @At("HEAD"))
    private void acceptance$input(String kind, ServerLevel level, Iterable<BlockPos> input, CallbackInfo ci) {
        if (!acceptance$trace || !kind.equals("assemble") || !(input instanceof List<?> list)) return;
        int count = 0;
        int air = 0;
        int captured = 0;
        var parent = stack.isEmpty() ? null : acceptance$field(stack.peek(), "transaction");
        var footprint = parent == null ? Set.of() : (Set<?>) acceptance$field(parent, "positions");
        for (var pos : input) {
            count++;
            if (level.getBlockState(pos).isAir()) air++;
            if (footprint.contains(new Position(level.dimension(), pos))) captured++;
        }
        LogUtils.getLogger().info("SPLIT_TRACE #{} assembly input={} air={} captured={} first={}",
            parent == null ? "-" : acceptance$id(parent), count, air, captured, list.isEmpty() ? "-" : list.getFirst());
    }

    @Inject(method = {"begin(Ljava/lang/String;Lnet/minecraft/server/level/ServerLevel;Ljava/lang/Iterable;Ldev/tassis/createfieldwork/controller/routing/ControllerSources$BindingChange;)V",
        "beginAllocation"}, at = @At("RETURN"))
    private void acceptance$frame(CallbackInfo ci) {
        if (!acceptance$trace) return;
        var frames = stack.iterator();
        var frame = frames.next();
        var tx = acceptance$field(frame, "transaction");
        LogUtils.getLogger().info("SPLIT_TRACE begin #{} kind={} parent={} root={} positions={} failed={}",
            acceptance$id(tx), acceptance$field(frame, "kind"),
            frames.hasNext() ? acceptance$id(acceptance$field(frames.next(), "transaction")) : "-",
            acceptance$field(frame, "root"), ((Set<?>) acceptance$field(tx, "positions")).size(), acceptance$field(tx, "failed"));
    }

    @Inject(method = "touch", at = @At("HEAD"))
    private void acceptance$craft(@Coerce Object tx, CraftKey key, CallbackInfo ci) {
        if (acceptance$trace) acceptance$overlap(tx, key, crafts.get(key));
    }

    @Inject(method = "position", at = @At("HEAD"))
    private void acceptance$position(@Coerce Object tx, ServerLevel level, BlockPos pos, CallbackInfo ci) {
        if (acceptance$trace) acceptance$overlap(tx, pos, positions.get(new Position(level.dimension(), pos)));
    }

    @Unique
    private void acceptance$overlap(Object tx, Object key, Set<Long> holders) {
        if (holders == null || Boolean.TRUE.equals(acceptance$field(tx, "failed"))) return;
        for (var holder : holders) {
            if (!holder.equals(acceptance$id(tx))) {
                LogUtils.getLogger().info("SPLIT_TRACE #{} first=overlap key={} holders={}", acceptance$id(tx), key, holders);
                return;
            }
        }
    }

    @Inject(method = "allocationFailed", at = @At("HEAD"))
    private void acceptance$allocation(CallbackInfo ci) {
        if (acceptance$trace) acceptance$callback("allocation", false);
    }

    @Inject(method = "end", at = @At("HEAD"))
    private void acceptance$end(String kind, boolean success, CallbackInfo ci) {
        if (acceptance$trace) acceptance$callback(kind, success);
    }

    @Unique
    private void acceptance$callback(String kind, boolean success) {
        var tx = acceptance$field(stack.peek(), "transaction");
        LogUtils.getLogger().info("SPLIT_TRACE #{} callback={} success={} alreadyFailed={}",
            acceptance$id(tx), kind, success, acceptance$field(tx, "failed"));
    }

    @Inject(method = "validLedger", at = @At("RETURN"))
    private void acceptance$ledger(@Coerce Object tx, CallbackInfoReturnable<Boolean> cir) {
        if (acceptance$trace) LogUtils.getLogger().info("SPLIT_TRACE #{} ledger={}", acceptance$id(tx), cir.getReturnValue());
    }

    @Inject(method = "publish", at = @At("HEAD"))
    private void acceptance$publish(@Coerce Object tx, CallbackInfoReturnable<Set<Position>> cir) {
        if (!acceptance$trace) return;
        for (var key : (Set<?>) acceptance$field(tx, "crafts")) {
            LogUtils.getLogger().info("SPLIT_TRACE #{} publish={} holders={}", acceptance$id(tx), key, crafts.get(key));
        }
    }

    @Inject(method = "publish", at = @At("RETURN"))
    private void acceptance$commit(@Coerce Object tx, CallbackInfoReturnable<Set<Position>> cir) {
        if (acceptance$trace) LogUtils.getLogger().info("SPLIT_TRACE #{} {}",
            acceptance$id(tx), cir.getReturnValue() == null ? "deferred" : "committed");
    }

    @Inject(method = "fail", at = @At("HEAD"))
    private void acceptance$fail(@Coerce Object tx, Throwable error, CallbackInfo ci) {
        if (acceptance$trace) LogUtils.getLogger().info("SPLIT_TRACE #{} withheld error={}", acceptance$id(tx), String.valueOf(error));
    }
}
