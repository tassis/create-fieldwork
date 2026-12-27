package dev.tassis.createfieldwork.acceptance;

import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import com.simibubi.create.content.redstone.link.controller.LinkedControllerInputPacket;
import dev.simulated_team.simulated.content.blocks.redstone.AbstractLinkedReceiverBlockEntity;
import net.minecraft.network.protocol.game.ServerboundPickItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

import java.util.List;
import java.util.function.BiConsumer;

/** One live managed endpoint; observe both physical outputs before the next tick or input. */
record ControllerMutationAcceptance(ServerPlayer actor, RedstoneLinkBlockEntity inside,
                                    AbstractLinkedReceiverBlockEntity simulated,
                                    BiConsumer<String, Boolean> check) {
    void offhand() {
        var inventory = actor.getInventory();
        int selected = inventory.selected;
        var controller = actor.getOffhandItem();
        select(4);
        signal("offhand remains active with a nonzero selected slot", 15);
        inventory.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
        signal("direct offhand clear withdraws before setItem returns", 0);
        inventory.setItem(Inventory.SLOT_OFFHAND, controller);
        select(selected);
        pressAgain();
        signal("offhand recovers after direct restoration", 15);
    }

    void mainHand() {
        var inventory = actor.getInventory();
        int selected = inventory.selected;
        var controller = actor.getMainHandItem();
        signal("managed press before inventory work", 15);
        work("unrelated storage slot", 0, () -> inventory.setItem(12, new ItemStack(Items.STONE)));
        work("empty inventory removals", 0, () -> {
            inventory.removeItem(13, 1);
            inventory.removeItemNoUpdate(13);
        });
        var snapshot = new Inventory(actor);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            snapshot.setItem(i, inventory.getItem(i));
        }
        snapshot.selected = selected;
        work("identical inventory replacement", 3, () -> inventory.replaceWith(snapshot));
        signal("unchanged hand retains power", 15);

        work("survival pick from storage", 1,
            () -> actor.connection.handlePickItem(new ServerboundPickItemPacket(12)));
        check.accept("pick actually replaced active controller with stone", actor.getMainHandItem().is(Items.STONE));
        signal("pick withdraws both outputs before packet return", 0);
        inventory.replaceWith(snapshot);
        check.accept("replaceWith restores the selected controller", actor.getMainHandItem() == controller);
        pressAgain();
        signal("fresh press after inventory replacement", 15);
        inventory.setItem(12, ItemStack.EMPTY);
        inventory.setItem(selected, ItemStack.EMPTY);
        signal("direct main hand clear withdraws before setItem returns", 0);
        inventory.setItem(selected, controller);
        pressAgain();
        signal("fresh press after slot restoration", 15);

        work("unchanged game mode", 0, () -> actor.gameMode.changeGameModeForPlayer(GameType.SURVIVAL));
        work("direct mode change", 1, () -> actor.gameMode.changeGameModeForPlayer(GameType.SPECTATOR));
        check.accept("direct mode change committed", actor.isSpectator());
        signal("direct spectator transition withdraws both outputs", 0);
        actor.setGameMode(GameType.SURVIVAL);
        pressAgain();
        signal("survival press after direct spectator transition", 15);
    }

    private void work(String name, int expected, Runnable action) {
        var counts = ControllerWorkMetrics.measure(action);
        check.accept(name + " endpoint checks=" + counts.endpointReconciliations(),
            counts.endpointReconciliations() == expected && counts.fullSweeps() == 0);
    }

    private void select(int slot) {
        actor.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(slot));
    }

    private void pressAgain() {
        new LinkedControllerInputPacket(List.of(0), false).handle(actor);
        new LinkedControllerInputPacket(List.of(0), true).handle(actor);
    }

    private void signal(String name, int expected) {
        int create = inside.getReceivedSignal();
        int direct = simulated.receivedSignal;
        check.accept(name + " Create=" + create + " Simulated=" + direct, create == expected && direct == expected);
    }
}
