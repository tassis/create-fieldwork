package dev.tassis.createfieldwork.acceptance;

import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.schematic.table.ScribingTableLayout;
import dev.tassis.createfieldwork.schematic.table.ScribingTableMenu;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.util.function.BiConsumer;

/** Actual native container transfer and stable indices after the presentation re-layout. */
final class ScribingMenuAcceptance {
    static void run(ScribingFixtures fixtures, BiConsumer<String, Boolean> check) {
        var table = fixtures.table(ScribingFixtures.TABLE.north(24));
        var actor = fixtures.actor(table.getBlockPos());
        var menu = fixtures.menu(table, actor);
        clientFactory(actor, table.getBlockPos(), check);
        for (int index = 0; index < 39; index++) {
            var point = index < 3 ? ScribingTableLayout.tableSlot(index) : ScribingTableLayout.playerSlot(index - 3);
            var slot = menu.getSlot(index);
            check.accept("production menu slot matches shared UI geometry " + index, slot.x == point.x() && slot.y == point.y());
        }
        check.accept("work and inventory slots remain available without a settings overlay",
            menu.slots.stream().allMatch(net.minecraft.world.inventory.Slot::isActive) && table.isEmpty());

        actor.getInventory().setItem(9, fixtures.blueprint(ScribingFixtures.ANCHOR));
        actor.getInventory().setItem(10, new ItemStack(Items.BOOK, 2));
        quickMove(actor, menu, 3);
        quickMove(actor, menu, 4);
        check.accept("native quick-move packets route schematic and book to unchanged semantic slots", table.getItem(0).getCount() == 1
            && table.getItem(1).is(Items.BOOK) && table.getItem(1).getCount() == 2 && table.getItem(2).isEmpty());
        menu.clickMenuButton(actor, ScribingTableMenu.PRINT);
        check.accept("quick-move workflow starts a real job without consuming inputs", table.isPrinting()
            && table.getItem(1).getCount() == 2 && table.getItem(2).isEmpty());
        ScribingFixtures.complete(table);
        check.accept("re-layout still prints one result without consuming schematic", table.getItem(0).getCount() == 1
            && table.getItem(1).getCount() == 1 && table.getItem(2).is(Items.WRITTEN_BOOK));
        quickMove(actor, menu, 2);
        check.accept("native quick-move retrieves output without duplication", table.getItem(2).isEmpty()
            && actor.getInventory().items.stream().filter(stack -> stack.is(Items.WRITTEN_BOOK)).mapToInt(ItemStack::getCount).sum() == 1);
        quickMove(actor, menu, 0);
        quickMove(actor, menu, 1);
        check.accept("quick-move returns both inputs and leaves table empty", table.isEmpty()
            && actor.getInventory().items.stream().filter(stack -> stack.is(Items.BOOK)).mapToInt(ItemStack::getCount).sum() == 1
            && actor.getInventory().items.stream().filter(stack -> com.simibubi.create.AllItems.SCHEMATIC.isIn(stack))
                .mapToInt(ItemStack::getCount).sum() == 1);
    }

    private static void clientFactory(ServerPlayer actor, BlockPos pos, BiConsumer<String, Boolean> check) {
        var type = FieldworkContent.SCRIBING_TABLE_MENU.get();
        var inventory = actor.getInventory();
        var absent = type.create(18, inventory);
        check.accept("menu factory without extra data creates only a client view",
            absent.table() == null && absent.position().equals(BlockPos.ZERO)
                && !absent.clickMenuButton(actor, ScribingTableMenu.PRINT));
        var data = new RegistryFriendlyByteBuf(Unpooled.buffer(), actor.registryAccess(), ConnectionType.OTHER);
        try {
            data.writeBlockPos(pos);
            data.writerIndex(Long.BYTES - 1);
            var incomplete = type.create(19, inventory, data);
            check.accept("short menu position is ignored without a partial read",
                incomplete.position().equals(BlockPos.ZERO) && data.readerIndex() == 0);
            data.writerIndex(Long.BYTES);
            var complete = type.create(20, inventory, data);
            check.accept("complete menu position round trips", complete.position().equals(pos) && !data.isReadable());
        } finally {
            data.release();
        }
    }

    static void quickMove(ServerPlayer actor, ScribingTableMenu menu, int slot) {
        actor.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(), slot, 0,
            ClickType.QUICK_MOVE, ItemStack.EMPTY, new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>()));
    }

    private ScribingMenuAcceptance() {}
}
