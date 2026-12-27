package dev.tassis.createfieldwork.pondersmoke;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import com.simibubi.create.content.redstone.link.controller.LinkedControllerInputPacket;
import com.simibubi.create.content.redstone.link.controller.LecternControllerBlockEntity;
import com.simibubi.create.content.redstone.link.controller.LinkedControllerStopLecternPacket;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.simulated_team.simulated.network.packets.AssemblePacket;
import dev.tassis.createfieldwork.isolator.binding.ControllerDevice;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** One disposable integrated world. Only terrain, inventory, glue, frequency and camera
 * setup run on the server. All circuit interactions originate on the client. */
final class RadioChecks {
    static final BlockPos A = new BlockPos(7, 82, 5);
    static final BlockPos B = A.south(3);
    static final BlockPos W = B.south(3);
    static final List<BlockPos> ROWS = List.of(A, B, W);
    static final List<Block> DECK = List.of(Blocks.LIGHT_BLUE_CONCRETE, Blocks.ORANGE_CONCRETE, Blocks.WHITE_CONCRETE);
    private static final List<Step> steps = new ArrayList<>();
    private static final JsonArray renderChecks = new JsonArray();
    private static Minecraft mc;
    private static int index, age, stable;
    private static int firstServerMatch, checks, previousFov;
    private static boolean previousHideGui;
    private static BlockPos a = A, b = B;
    private static String last;
    private static boolean removed;
    private static boolean held;
    private static BlockPos lectern;
    private static RadioFrames frames;
    private record Step(String name, Runnable action, int waitTicks, String expected) {}

    static void frame() {
        if (frames != null) frames.sample(mc, age, stable);
    }

    static boolean tick(Minecraft client, JsonObject report) throws Exception {
        if (steps.isEmpty()) {
            mc = client;
            previousHideGui = mc.options.hideGui;
            previousFov = mc.options.fov().get();
            plan();
        }
        if (index == steps.size()) {
            mc.options.hideGui = previousHideGui;
            mc.options.fov().set(previousFov);
            report.addProperty("radioSteps", index);
            report.addProperty("radioChecks", checks);
            report.add("radioFrames", renderChecks);
            report.addProperty("radioPassed", true);
            return true;
        }
        var step = steps.get(index);
        if (age++ == 0) {
            System.out.println("RADIO start " + index + " " + step.name);
            step.action.run();
            if (step.expected != null) {
                frames = new RadioFrames(index + "-" + step.name, step.expected, lectern != null, removed);
            }
        }
        if (held && age % 3 == 0) input(true);
        if (step.expected != null) {
            var server = client.getSingleplayerServer();
            boolean markerRemoved = removed;
            var remote = server.submit(() -> RadioView.observe(server.overworld(), markerRemoved))
                .orTimeout(10, TimeUnit.SECONDS).join();
            var local = RadioView.observe(client.level, markerRemoved);
            String actual = "server=" + remote + " client=" + local;
            if (!actual.equals(last)) System.out.println("RADIO " + step.name + " tick=" + age + " " + actual);
            last = actual;
            if (age > 160 || frames.failure != null) {
                capture("failure-" + index);
                throw new AssertionError(step.name + " expected=" + step.expected + " " + actual
                    + " frame=" + frames.last, frames.failure);
            }
            if (!remote.status().equals(step.expected)) firstServerMatch = 0;
            else if (firstServerMatch == 0) firstServerMatch = age;
            if (!remote.equals(local) || firstServerMatch == 0) {
                stable = 0;
                frames.reset();
                return false;
            }
            if (++stable < 4 || age < step.waitTicks || !frames.ready()) return false;
            a = local.first();
            b = local.second();
            renderChecks.add(frames.finish());
            frames = null;
            checks++;
            int bothMatch = age - stable + 1;
            System.out.println("RADIO PASS " + step.name + " serverTick=" + firstServerMatch
                + " bothTick=" + bothMatch + " gap=" + (bothMatch - firstServerMatch) + " " + actual);
        } else if (age < step.waitTicks) {
            return false;
        }
        firstServerMatch = 0;
        stable = 0;
        age = 0;
        index++;
        return false;
    }

    private static void capture(String name) throws Exception {
        var folder = ScribingScreenChecks.folder().resolve("radio");
        Files.createDirectories(folder);
        try (var frame = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            frame.writeToFile(folder.resolve(name + ".png").toFile());
        }
    }

    private static void server(Consumer<ServerLevel> task) {
        var server = mc.getSingleplayerServer();
        server.submit(() -> task.accept(server.overworld())).orTimeout(10, TimeUnit.SECONDS).join();
    }

    private static void setup(ServerLevel level) {
        for (int x = 1; x <= 13; x++) {
            for (int z = 2; z <= 14; z++) {
                level.setBlock(new BlockPos(x, 80, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            }
        }
        for (var row : ROWS) {
            for (int x = -3; x <= 2; x++) {
                level.setBlock(row.offset(x, -1, 0), DECK.get(ROWS.indexOf(row)).defaultBlockState(), 3);
            }
        }
        var player = level.players().getFirst();
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.teleportTo(level, 7.0, 84.65, 8.5, 180, 90);
        var bar = List.of(Items.LEVER.getDefaultInstance(), AllBlocks.REDSTONE_LINK.asStack(),
            SimBlocks.PHYSICS_ASSEMBLER.asStack(), FieldworkContent.BRASS_ISOLATOR_ITEM.get().getDefaultInstance(),
            FieldworkContent.ISOLATOR_ITEM.get().getDefaultInstance(), Items.REDSTONE_LAMP.getDefaultInstance(),
            ItemStack.EMPTY, AllItems.LINKED_CONTROLLER.asStack(), Items.LECTERN.getDefaultInstance());
        bar.get(7).set(AllDataComponents.LINKED_CONTROLLER_ITEMS, ItemContainerContents.fromItems(List.of(
            new ItemStack(Items.AMETHYST_SHARD), new ItemStack(Items.LAPIS_LAZULI))));
        for (int i = 0; i < bar.size(); i++) player.getInventory().setItem(i, bar.get(i));
        player.inventoryMenu.broadcastChanges();
    }

    private static void configure(ServerLevel level) {
        for (var row : ROWS) {
            for (var pos : List.of(row.west(2), row.east())) {
                var be = (RedstoneLinkBlockEntity) level.getBlockEntity(pos);
                if (be == null) throw new AssertionError("missing link " + pos + " " + level.getBlockState(pos));
                var link = be.getBehaviour(LinkBehaviour.TYPE);
                link.setFrequency(true, new ItemStack(Items.AMETHYST_SHARD));
                link.setFrequency(false, new ItemStack(Items.LAPIS_LAZULI));
            }
            if (!row.equals(W)) {
                level.addFreshEntity(new SuperGlueEntity(level, SuperGlueEntity.span(row.west(3).below(), row.east(2))));
            }
        }
    }

    private static void use(int slot, BlockPos target) {
        mc.player.getInventory().selected = slot;
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(target).add(0, 1, 0), Direction.UP, target, false);
        var response = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        System.out.println("RADIO use " + target + " slot=" + slot + " " + response);
    }

    private static void toggle(BlockPos origin) {
        mc.getConnection().send(new AssemblePacket(origin.west()));
    }

    private static void input(boolean down) {
        held = down;
        CatnipServices.NETWORK.sendToServer(new LinkedControllerInputPacket(List.of(0), down, lectern));
    }

    private static void crouchUse(int slot, BlockPos target) {
        mc.player.input.shiftKeyDown = true;
        mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY));
        try {
            use(slot, target);
        } finally {
            mc.player.input.shiftKeyDown = false;
            mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
        }
    }

    private static void action(String name, int ticks, Runnable action) {
        steps.add(new Step(name, action, ticks, null));
    }

    private static void check(String name, String expected, Runnable action) {
        steps.add(new Step(name, action, 13, expected));
    }

    private static void plan() {
        action("setup", 24, () -> {
            mc.options.hideGui = true;
            mc.options.fov().set(110);
            server(RadioChecks::setup);
        });
        for (var row : ROWS) {
            action("lever", 3, () -> use(0, row.west(3).below()));
            action("sender", 3, () -> use(1, row.west(2).below()));
            if (!row.equals(W)) {
                action("assembler", 3, () -> use(2, row.west().below()));
                action("isolator", 3, () -> use(row.equals(A) ? 3 : 4, row.below()));
            }
            action("receiver", 3, () -> use(1, row.east().below()));
            action("lamp", 3, () -> use(5, row.east(2).below()));
            action("mode", 5, () -> crouchUse(6, row.east()));
        }
        // Row order: A / B / WORLD. Each triplet is active marker, lit lamp, powered lever.
        check("placed", "000/000/000", () -> server(RadioChecks::configure));
        check("public-on", "010/010/011", () -> use(6, W.west(3)));
        // Leave each new craft alone so recovery cannot depend on the next input.
        steps.add(new Step("assemble-A", () -> toggle(A), 40, "100/010/011"));
        steps.add(new Step("assemble-B", () -> toggle(B), 40, "100/100/011"));
        check("world-off", "100/100/000", () -> use(6, W.west(3)));
        check("A-on", "111/100/000", () -> use(6, a.west(3)));
        check("A-off", "100/100/000", () -> use(6, a.west(3)));
        check("B-on", "100/111/000", () -> use(6, b.west(3)));
        check("B-off", "100/100/000", () -> use(6, b.west(3)));
        action("select-controller", 4, () -> mc.player.getInventory().selected = 7);
        check("ordinary-hand", "100/100/010", () -> input(true));
        check("ordinary-release", "100/100/000", () -> input(false));
        action("bind", 10, () -> crouchUse(7, a));
        check("smart-hand", "110/100/000", () -> {
            if (ControllerDevice.read(mc.player.getMainHandItem()) == null) throw new AssertionError("binding missing");
            input(true);
        });
        check("smart-release", "100/100/000", () -> input(false));
        action("place-lectern", 5, () -> use(8, W.below()));
        action("insert", 5, () -> use(7, W));
        action("approach", 10, () -> server(level -> level.players().getFirst().teleportTo(level, 7.5, 81.5, 12.7, 180, 15)));
        action("operate", 8, () -> use(6, W));
        check("smart-lectern", "110/100/000", () -> {
            if (!(mc.level.getBlockEntity(W) instanceof LecternControllerBlockEntity be)
                || !be.isUsedBy(mc.player) || ControllerDevice.read(be.getController()) == null) {
                throw new AssertionError("lectern not in use: " + mc.level.getBlockState(W));
            }
            lectern = W;
            input(true);
        });
        check("lectern-release", "100/100/000", () -> input(false));
        action("leave", 6, () -> {
            CatnipServices.NETWORK.sendToServer(new LinkedControllerStopLecternPacket(W));
            lectern = null;
        });
        action("overhead", 10, () -> server(level -> level.players().getFirst().teleportTo(level, 7.0, 84.65, 8.5, 180, 90)));
        check("world-on", "100/100/011", () -> use(6, W.west(3)));
        check("remove-marker", "100/010/011", () -> {
            removed = true;
            mc.gameMode.startDestroyBlock(b, Direction.UP);
        });
        check("replace-marker", "100/100/011", () -> {
            removed = false;
            use(4, b.below());
        });
        check("world-release", "100/100/000", () -> use(6, W.west(3)));
        check("disassemble-B", "100/000/000", () -> toggle(b));
        check("disassemble-A", "000/000/000", () -> toggle(a));
        check("public-again", "011/010/010", () -> use(6, A.west(3)));
        for (int n = 1; n <= 5; n++) {
            check("repeat-assemble-" + n, "111/000/000", () -> toggle(A));
            check("repeat-disassemble-" + n, "011/010/010", () -> toggle(a));
        }
    }
}
