package dev.tassis.createfieldwork.mixin.wireless;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.condition.RedstoneLinkCondition;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.wireless.train.TrainConditionQuery;
import net.createmod.catnip.data.Couple;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = RedstoneLinkCondition.class, remap = false)
public abstract class TrainConditionMixin {
    @Shadow @Final private Couple<Frequency> freq;

    @WrapMethod(method = "tickCompletion")
    private boolean fieldwork$condition(Level world, Train train, CompoundTag context, Operation<Boolean> upstream) {
        if (world == null || context == null) return false;
        if (!(world instanceof ServerLevel level)) return upstream.call(world, train, context);
        var state = FieldworkStateAccess.get(level.getServer());
        int power = Create.REDSTONE_LINK_NETWORK_HANDLER.globalPowerVersion.get();
        boolean changed = !context.hasUUID("FieldworkSession") || !context.getUUID("FieldworkSession").equals(state.session())
            || context.getLong("FieldworkVisibility") != state.visibilityEpoch();
        boolean cached = !changed && context.contains("LastChecked") && context.getInt("LastChecked") == power;
        var query = state.trainQuery();
        TrainConditionQuery.Prepared expected = null;
        if (!cached) {
            // A source callback can change the condition's mutable Couple during the scan.
            var frequency = Couple.create(freq.getFirst(), freq.getSecond());
            var result = query.query(frequency);
            if (result == TrainConditionQuery.Power.PENDING) return false;
            expected = new TrainConditionQuery.Prepared(frequency, result);
            if (changed) context.remove("LastChecked");
        }
        // A nested cache hit must not borrow the enclosing condition's result.
        var previous = query.prepared();
        query.prepared(expected);
        try {
            boolean complete = upstream.call(world, train, context);
            if (query.prepared() != expected || (expected != null && !expected.frequency().equals(freq))) {
                // Reject the whole condition: returning zero power alone would satisfy LOW.
                context.remove("LastChecked");
                return false;
            }
            if (cached) return complete;
            context.putUUID("FieldworkSession", state.session());
            context.putLong("FieldworkVisibility", state.visibilityEpoch());
            return complete;
        } finally {
            query.prepared(previous);
        }
    }

    @WrapOperation(method = "tickCompletion", at = @At(value = "INVOKE", target =
        "Lcom/simibubi/create/content/redstone/link/RedstoneLinkNetworkHandler;hasAnyLoadedPower(Lnet/createmod/catnip/data/Couple;)Z"), require = 1, allow = 1)
    private boolean fieldwork$publicPower(RedstoneLinkNetworkHandler handler, Couple<Frequency> frequency,
                                         Operation<Boolean> upstream, Level world, Train train, CompoundTag context) {
        boolean raw = upstream.call(handler, frequency);
        if (!(world instanceof ServerLevel level)) return raw;
        var query = FieldworkStateAccess.get(level.getServer()).trainQuery();
        var prepared = query.prepared();
        if (prepared == null || !prepared.frequency().equals(frequency)) {
            query.prepared(new TrainConditionQuery.Prepared(frequency, TrainConditionQuery.Power.PENDING));
            return false;
        }
        return prepared.power() == TrainConditionQuery.Power.PRESENT;
    }
}
