package dev.tassis.createfieldwork.acceptance.mixin;

import dev.tassis.createfieldwork.acceptance.BindingFaults;
import dev.tassis.createfieldwork.wireless.refresh.RefreshScope;
import dev.tassis.createfieldwork.wireless.refresh.WirelessRefresh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * R1 re-anchor: the physical refresh choke point. The former transaction view
 * distinguished the initial withdrawal from the final publication refresh; both
 * now flow through the same scope refresh, so the armed fault fires there.
 */
@Mixin(value = WirelessRefresh.class, remap = false)
public abstract class BindingRefreshFaultMixin {
    @Inject(method = "refresh(Ldev/tassis/createfieldwork/wireless/refresh/RefreshScope;Ljava/util/Set;)V", at = @At("HEAD"), require = 1, allow = 1)
    private void acceptance$refresh(RefreshScope scope, java.util.Set<dev.tassis.createfieldwork.isolator.state.MarkerPosition> movedReceivers, CallbackInfo ci) {
        BindingFaults.hit("initial-withdrawal");
    }
}