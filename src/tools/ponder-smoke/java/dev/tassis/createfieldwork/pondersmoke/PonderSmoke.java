package dev.tassis.createfieldwork.pondersmoke;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.schematics.client.SchematicHandler;
import dev.tassis.createfieldwork.platform.AeronauticsIntegration;
import dev.tassis.createfieldwork.platform.CreateFieldwork;
import dev.tassis.createfieldwork.schematic.client.SchematicClientState;
import dev.tassis.createfieldwork.schematic.client.SchematicHandlerAccess;
import dev.tassis.createfieldwork.schematic.mask.GhostMask;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.registration.PonderLocalization;
import net.createmod.ponder.foundation.registration.PonderSceneRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Separate client driver. Production scenes supply every storyboard and animation. */
@Mod(value = "fieldwork_ponder_smoke", dist = Dist.CLIENT)
@EventBusSubscriber(modid = "fieldwork_ponder_smoke", value = Dist.CLIENT)
public final class PonderSmoke {
    private static final JsonObject RESULT = new JsonObject();
    private static boolean finished;
    private static boolean verified;
    private static int ticks;
    private static boolean languageConfigured;

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (!finished && !verified && Boolean.getBoolean("fieldwork.ponder.radio") && AeronauticsIntegration.active()) {
            RadioChecks.frame();
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (finished) return;
        try {
            if (++ticks > 2400) throw new AssertionError("Client verification timed out");
            if (mc.getOverlay() != null || mc.screen == null && mc.level == null) return;
            if (!languageConfigured) {
                languageConfigured = true;
                String language = System.getProperty("fieldwork.ponder.language", "en_us");
                RESULT.addProperty("language", language);
                if (!mc.options.languageCode.equals(language)) {
                    mc.options.languageCode = language;
                    mc.getLanguageManager().setSelected(language);
                    mc.reloadResourcePacks();
                    return;
                }
            }
            if (!PonderVisualSmoke.worldReady()) return;
            if (!verified) {
                if (Boolean.getBoolean("fieldwork.ponder.radio")) {
                    require(AeronauticsIntegration.active(), "Radio checks require the full integration");
                    if (!RadioChecks.tick(mc, RESULT)) return;
                }
                verify();
                verified = true;
            }
            if (Boolean.getBoolean("fieldwork.ponder.visual") && !PonderVisualSmoke.capture(RESULT)) return;
            RESULT.addProperty("passed", true);
            finish();
        } catch (Throwable error) {
            error.printStackTrace();
            RESULT.addProperty("passed", false);
            RESULT.addProperty("error", error.toString());
            finish();
        }
    }

    private static void verifySchematicHands() throws ReflectiveOperationException {
        var player = Minecraft.getInstance().player;
        var originalMain = player.getMainHandItem();
        var originalOff = player.getOffhandItem();
        var main = AllItems.SCHEMATIC.asStack();
        main.set(AllDataComponents.SCHEMATIC_FILE, "fieldwork-hand-check.nbt");
        main.set(AllDataComponents.SCHEMATIC_BOUNDS, new Vec3i(3, 2, 4));
        main.set(AllDataComponents.SCHEMATIC_ANCHOR, BlockPos.ZERO);
        main.set(AllDataComponents.SCHEMATIC_DEPLOYED, false);
        var off = main.copy();
        off.set(AllDataComponents.SCHEMATIC_ANCHOR, BlockPos.ZERO.above());
        var handler = com.simibubi.create.CreateClient.SCHEMATIC_HANDLER;
        var slots = (SchematicHandlerAccess) handler;
        try {
            var incomplete = off.copy();
            incomplete.remove(AllDataComponents.SCHEMATIC_BOUNDS);
            for (boolean deployed : new boolean[]{false, true}) {
                incomplete.set(AllDataComponents.SCHEMATIC_DEPLOYED, deployed);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setItemInHand(InteractionHand.OFF_HAND, incomplete);
                handler.tick();
                require(!handler.isActive(), "Offhand schematic without bounds activated an incomplete transformation");
                player.setItemInHand(InteractionHand.MAIN_HAND, incomplete);
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                handler.tick();
                require(!handler.isActive(), "Main-hand schematic without bounds activated an incomplete transformation");
            }
            player.setItemInHand(InteractionHand.OFF_HAND, off);
            handler.tick();
            require(handler.getActiveSchematicItem() == off && slots.fieldwork$slot() == 40,
                "Incomplete main-hand schematic blocked valid offhand");
            RESULT.addProperty("missingBounds", true);
            player.setItemInHand(InteractionHand.MAIN_HAND, main);
            player.setItemInHand(InteractionHand.OFF_HAND, off);
            handler.tick();
            require(handler.getActiveSchematicItem() == main && slots.fieldwork$slot() == player.getInventory().selected,
                "Native main-hand schematic lost priority");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            handler.tick();
            require(handler.getActiveSchematicItem() == off && slots.fieldwork$slot() == 40,
                "Missing offhand fallback");
            var cooldown = SchematicHandler.class.getDeclaredField("syncCooldown");
            cooldown.setAccessible(true);
            handler.markDirty();
            require(cooldown.getInt(handler) > 0, "Create did not schedule its schematic sync");
            slots.fieldwork$clearSyncCooldown();
            require(cooldown.getInt(handler) == 0, "Schematic sync still queued after clearing the cooldown");
            verifyOffhandMask(handler, off);
            player.setItemInHand(InteractionHand.MAIN_HAND, main);
            handler.tick();
            require(handler.getActiveSchematicItem() == main && slots.fieldwork$slot() == player.getInventory().selected,
                "Same-name main-hand schematic did not take priority again");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            handler.tick();
            require(!handler.isActive(), "Schematic stayed active with empty hands");
            RESULT.addProperty("schematicHands", true);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, originalMain);
            player.setItemInHand(InteractionHand.OFF_HAND, originalOff);
        }
    }

    private static void verifyOffhandMask(SchematicHandler handler, ItemStack off) {
        var mc = Minecraft.getInstance();
        var pos = mc.player.blockPosition().above(5);
        var chunk = mc.level.getChunkAt(pos);
        var prior = chunk.getBlockState(pos);
        require(prior.isAir(), "Expected an empty block above the test player");
        var size = new Vec3i(1, 1, 1);
        var settings = off.copy();
        settings.set(AllDataComponents.SCHEMATIC_ANCHOR, pos);
        settings.set(AllDataComponents.SCHEMATIC_BOUNDS, size);
        settings.set(AllDataComponents.SCHEMATIC_DEPLOYED, true);
        try {
            chunk.setBlockState(pos, Blocks.STONE.defaultBlockState(), false);
            var template = new StructureTemplate();
            template.fillFromWorld(mc.level, pos, size, false, null);
            handler.loadSettings(settings);
            SchematicClientState.capture(template);
            for (int tick = 0; tick < GhostMask.ADDITION_INTERVAL; tick++) {
                SchematicClientState.tick(handler);
            }
            require(SchematicClientState.hiddenGhosts(handler).size() == 1, "Matching offhand ghost remained visible");
            chunk.setBlockState(pos, Blocks.DIRT.defaultBlockState(), false);
            SchematicClientState.tick(handler);
            require(SchematicClientState.hiddenGhosts(handler).isEmpty(), "Changed block still hidden on the next tick");
            RESULT.addProperty("offhandMask", true);
        } finally {
            SchematicClientState.clear();
            chunk.setBlockState(pos, prior, false);
            handler.loadSettings(off);
        }
    }

    private static void verify() throws Exception {
        verifySchematicHands();
        boolean integrated = AeronauticsIntegration.active();
        RESULT.addProperty("integrated", integrated);
        RESULT.addProperty("visual", Boolean.getBoolean("fieldwork.ponder.visual"));
        require(integrated == Boolean.getBoolean("fieldwork.ponder.expectedIntegrated"), "Wrong actual integration mode");
        if (!integrated) {
            for (String id : List.of("sable", "aeronautics", "simulated")) {
                require(!ModList.get().isLoaded(id), "Create-only run still loads " + id);
            }
        }
        var english = json("lang/en_us.json");
        var chinese = json("lang/zh_tw.json");
        Map<String, Set<String>> expected = new HashMap<>();
        if (integrated) {
            expected.put("redstone_link_isolator", Set.of("isolator_basics", "isolator_lectern", "smart_controller_binding"));
            expected.put("brass_redstone_link_isolator", Set.of("isolator_basics", "smart_controller_binding"));
        }
        PonderIndex.gatherSharedText();
        var localization = (PonderLocalization) PonderIndex.getLangAccess();
        Map<String, Set<String>> actual = new HashMap<>();
        Set<String> visited = new HashSet<>();
        for (var entry : PonderIndex.getSceneAccess().getRegisteredEntries()) {
            var board = entry.getValue();
            if (!board.getNamespace().equals(CreateFieldwork.MOD_ID)) continue;
            String id = board.getSchematicLocation().getPath();
            require(entry.getKey().getNamespace().equals(CreateFieldwork.MOD_ID), "Unexpected component namespace");
            require(actual.computeIfAbsent(entry.getKey().getPath(), ignored -> new HashSet<>()).add(id), "Duplicate association " + id);
            if (!visited.add(id)) continue;
            PonderSceneRegistry.compileScene(localization, board, null);
            String key = "create_fieldwork.ponder." + id + ".header";
            require(english.get(key).getAsString().equals(localization.specific.get(board.getSchematicLocation()).get("header")), "Title registration " + id);
            require(chinese.has(key) && !chinese.get(key).getAsString().isBlank(), "Missing translated title " + id);
            var template = PonderSceneRegistry.loadSchematic(board.getSchematicLocation());
            require(template.getSize().getX() > 1 && template.getSize().getY() > 1, "Empty structure " + id);
            try (var input = CreateFieldwork.class.getResourceAsStream("/assets/create_fieldwork/ponder/" + id + ".nbt")) {
                var nbt = NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());
                for (var element : nbt.getList("palette", Tag.TAG_COMPOUND)) {
                    var state = (net.minecraft.nbt.CompoundTag) element;
                    String matcher = state.getString("Name");
                    if (state.contains("Properties")) {
                        var properties = state.getCompound("Properties");
                        matcher += "[" + String.join(",", properties.getAllKeys().stream()
                            .map(k -> k + "=" + properties.getString(k)).toList()) + "]";
                    }
                    BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), matcher, false);
                }
            }
            var scene = PonderIndex.getSceneAccess().compile(List.of(board)).getFirst();
            int stages = switch (id) {
                case "isolator_basics" -> 4;
                case "isolator_lectern" -> 1;
                case "smart_controller_binding" -> 3;
                default -> throw new AssertionError("Unexpected story " + id);
            };
            require(scene.getKeyframeCount() >= stages, "Missing instructional stages " + id);
            play(scene, id);
            scene.reset();
            play(scene, id);
        }
        require(actual.equals(expected), "Wrong item associations " + actual);
        if (integrated) {
            for (var component : List.of("redstone_link_isolator", "brass_redstone_link_isolator")) {
                var chapters = PonderIndex.getSceneAccess().compile(ResourceLocation.fromNamespaceAndPath(CreateFieldwork.MOD_ID, component));
                var expectedOrder = component.equals("redstone_link_isolator")
                    ? List.of("isolator_basics", "isolator_lectern", "smart_controller_binding")
                    : List.of("isolator_basics", "smart_controller_binding");
                require(chapters.stream().map(scene -> scene.getId().getPath()).toList()
                    .equals(expectedOrder), "Wrong shared/specific chapter order " + component);
            }
        }
        String prefix = "create_fieldwork.ponder.shared.";
        for (var entry : english.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) continue;
            String key = entry.getKey().substring(prefix.length());
            require(entry.getValue().getAsString().equals(localization.shared.get(ResourceLocation.fromNamespaceAndPath(CreateFieldwork.MOD_ID, key))), "Shared caption " + key);
            require(chinese.has(entry.getKey()) && !chinese.get(entry.getKey()).getAsString().isBlank(), "Translated caption " + key);
        }
        RESULT.addProperty("scenes", visited.size());
        RESULT.addProperty("replays", visited.size());
        RESULT.addProperty("associations", actual.toString());
        RESULT.addProperty("source", CreateFieldwork.class.getProtectionDomain().getCodeSource().getLocation().toString());
    }

    private static void play(PonderScene scene, String id) {
        var circuit = IsolatorSceneChecks.forScene(id);
        scene.begin();
        for (int tick = 0; tick <= scene.getTotalTime() + 5; tick++) {
            scene.tick();
            if (circuit != null) circuit.tick(scene);
        }
        require(scene.getCurrentTime() >= scene.getTotalTime(), "Incomplete playback " + id);
        if (circuit != null) circuit.complete();
    }

    private static JsonObject json(String path) throws Exception {
        try (var input = CreateFieldwork.class.getResourceAsStream("/assets/create_fieldwork/" + path)) {
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static List<net.createmod.ponder.api.registration.StoryBoardEntry> boards() {
        var result = new ArrayList<net.createmod.ponder.api.registration.StoryBoardEntry>();
        Set<ResourceLocation> seen = new HashSet<>();
        for (var entry : PonderIndex.getSceneAccess().getRegisteredEntries()) {
            var board = entry.getValue();
            if (board.getNamespace().equals(CreateFieldwork.MOD_ID) && seen.add(board.getSchematicLocation())) result.add(board);
        }
        return result;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void finish() {
        finished = true;
        try {
            Path report = Path.of(System.getProperty("fieldwork.ponder.report"));
            Files.createDirectories(report.getParent());
            Files.writeString(report, RESULT.toString());
            System.out.println("FIELDWORK_PONDER_RESULT " + RESULT);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        } finally {
            Minecraft.getInstance().stop();
        }
    }
}
