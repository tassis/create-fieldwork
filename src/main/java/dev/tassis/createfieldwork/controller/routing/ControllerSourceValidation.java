package dev.tassis.createfieldwork.controller.routing;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.controller.LecternControllerBlockEntity;
import dev.tassis.createfieldwork.controller.reset.ControllerReset;
import dev.tassis.createfieldwork.isolator.binding.ControllerDevice;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.Objects;

/** Read-only provenance and publication-scope decisions for controller endpoints. */
final class ControllerSourceValidation {
    private final FieldworkServerState state;

    ControllerSourceValidation(FieldworkServerState state) {
        this.state = state;
    }

    static boolean sameProvenance(ControllerSources.Source before, ControllerSources.Source after) {
        if (before == null || after == null) {
            return before == after;
        }
        return before.player().equals(after.player())
            && before.session().equals(after.session())
            && before.dimension().equals(after.dimension())
            && Objects.equals(before.lectern(), after.lectern())
            && Objects.equals(before.device(), after.device())
            && before.bindingRevision() == after.bindingRevision()
            && before.program().equals(after.program())
            && before.hand() == after.hand()
            && (before.lectern() == null || before.lecternEntity().get() == after.lecternEntity().get());
    }

    Scope scope(ServerLevel level, ControllerEndpoint endpoint) {
        var source = endpoint.fieldwork$source();
        if (source == null || endpoint instanceof IRedstoneLinkable link && link.getLocation() == null) {
            return Scope.PENDING;
        }

        boolean managed = source.device() != null;
        boolean ordinaryHand = !managed && source.lectern() == null;
        boolean historyRestricted = endpoint.fieldwork$published() instanceof Scope.Private;

        // Ordinary handheld inputs are public sources even while their operator is
        // aboard a private craft. Only a physical lectern or a managed binding may
        // select a private scope.
        boolean restricted = managed || (!ordinaryHand && historyRestricted);
        var actor = state.playerSessions().actor(source.player(), source.session());

        LecternControllerBlockEntity lectern = null;
        if (source.lectern() != null) {
            // Level.getBlockEntity can replace a removed BE while the chunk is
            // iterating its map. Only the original, still-loaded instance counts.
            var pos = source.lectern();
            if (!(source.lecternEntity().get() instanceof LecternControllerBlockEntity captured)
                || captured.isRemoved() || !captured.hasUser() || captured.getLevel() != level
                || !level.hasChunkAt(pos) || level.getChunkAt(pos).getBlockEntities().get(pos) != captured) {
                return Scope.PENDING;
            }
            lectern = captured;
        }

        boolean valid = actor != null
            && !actor.isRemoved()
            && !actor.isDeadOrDying()
            && actor.level() == level
            && actor.connection != null
            && actor.connection.isAcceptingMessages()
            && source.dimension().equals(level.dimension());
        if (!valid) {
            // Preserve upstream WORLD timeout semantics for unrestricted entries.
            return restricted ? Scope.PENDING : Scope.WORLD;
        }

        if (lectern != null && !lectern.isUsedBy(actor)) {
            return Scope.PENDING;
        }

        ItemStack actual;
        if (lectern != null) {
            actual = lectern.getController();
        } else {
            actual = source.hand() == null ? ItemStack.EMPTY : actor.getItemInHand(source.hand());
        }
        if (actual == null || ControllerReset.pending(actual) || (!managed && ControllerDevice.read(actual) != null)) {
            return Scope.PENDING;
        }
        if (managed) {
            return managedScope(level, actor, source, actual);
        }
        return ordinaryHand ? Scope.WORLD : ScopeResolver.at(level, source.lectern());
    }

    private Scope managedScope(ServerLevel level, net.minecraft.server.level.ServerPlayer actor,
                               ControllerSources.Source source, ItemStack actual) {
        if (actor.isSpectator()) {
            return Scope.PENDING;
        }

        if (source.lectern() == null && source.hand() == InteractionHand.OFF_HAND
            && actor.getMainHandItem().is(AllItems.LINKED_CONTROLLER.get())) {
            return Scope.PENDING;
        }

        boolean sameDevice = source.device().equals(ControllerDevice.read(actual));
        ItemContainerContents actualProgram = actual.getOrDefault(
            AllDataComponents.LINKED_CONTROLLER_ITEMS,
            ItemContainerContents.EMPTY
        );

        if (!actual.is(AllItems.LINKED_CONTROLLER.get())
            || !sameDevice
            || !source.program().equals(actualProgram)) {
            return Scope.PENDING;
        }

        return state.bindings().scope(source.device(), level);
    }
}
