package dev.tassis.createfieldwork.mixin.schematic.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.content.schematics.client.SchematicHandler;
import com.simibubi.create.content.schematics.client.tools.DeployTool;
import com.simibubi.create.content.schematics.client.tools.ISchematicTool;
import dev.tassis.createfieldwork.schematic.input.BlueprintLocalDeployment;
import dev.tassis.createfieldwork.schematic.input.BlueprintSelection;
import dev.tassis.createfieldwork.schematic.BlueprintSyncEchoes;
import dev.tassis.createfieldwork.schematic.client.SchematicClientState;
import dev.tassis.createfieldwork.schematic.client.ControllerGesture;
import dev.tassis.createfieldwork.schematic.client.OffhandProjectionBuffer;
import dev.tassis.createfieldwork.schematic.client.SchematicGhostRenderer;
import dev.tassis.createfieldwork.schematic.client.SchematicHandlerAccess;
import net.minecraft.world.level.block.Mirror;
import java.util.Set;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.schematics.client.SchematicRenderer;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the upstream selection and supply an offhand fallback only when it found nothing. */
@Mixin(value = SchematicHandler.class, remap = false)
public abstract class SchematicHandlerMixin implements SchematicHandlerAccess {
    @Shadow private int activeHotbarSlot;
    @Shadow private ItemStack activeSchematicItem;
    @Shadow private boolean active;
    @Shadow private int syncCooldown;
    @Shadow @org.spongepowered.asm.mixin.Final private SchematicRenderer[] renderers;
    @Unique private int fieldwork$previousSlot = -1;
    @Unique private ItemStack fieldwork$previous = ItemStack.EMPTY;
    @Unique private Level fieldwork$world;
    @Unique private Player fieldwork$player;
    @Unique private final BlueprintSyncEchoes fieldwork$echoes = new BlueprintSyncEchoes();

    @Override
    public int fieldwork$slot() {
        return activeHotbarSlot;
    }

    @Override
    public void fieldwork$clearSyncCooldown() {
        syncCooldown = 0;
    }

    @WrapMethod(method = "findBlueprintInHand(Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/item/ItemStack;")
    private ItemStack fieldwork$select(Player player, Operation<ItemStack> upstream) {
        var selected = upstream.call(player);
        var minecraft = Minecraft.getInstance();
        boolean worldChanged = fieldwork$world != minecraft.level || fieldwork$player != player;
        if (worldChanged) fieldwork$echoes.clear();
        fieldwork$world = minecraft.level;
        fieldwork$player = player;
        // Create selects by filename, but loadSettings leaves the outline and
        // bounds uninitialized if the stack is still missing its dimensions.
        if (selected == activeSchematicItem && BlueprintSelection.missingBounds(selected)) {
            activeSchematicItem = null;
            selected = null;
        }
        if (selected == null && !BlueprintSelection.valid(player.getMainHandItem())
            && BlueprintSelection.valid(player.getOffhandItem())) {
            selected = player.getOffhandItem();
            activeSchematicItem = selected;
            activeHotbarSlot = BlueprintSelection.OFFHAND_SLOT;
        }
        if (!BlueprintSelection.valid(selected) || selected != activeSchematicItem) {
            fieldwork$previousSlot = -1;
            fieldwork$previous = ItemStack.EMPTY;
            fieldwork$echoes.clear();
            return selected;
        }
        var snapshot = BlueprintSyncEchoes.normalized(selected);
        boolean changed = !ItemStack.matches(fieldwork$previous, snapshot);
        boolean echoed = changed && fieldwork$echoes.consume(activeHotbarSlot, selected);
        if (worldChanged || fieldwork$previousSlot != activeHotbarSlot || changed && !echoed) {
            // Never sync a previous deployment into a different same-name stack.
            active = false;
            syncCooldown = 0;
        }
        fieldwork$previousSlot = activeHotbarSlot;
        fieldwork$previous = snapshot;
        return selected;
    }
    @Inject(method = "sync", at = @At("HEAD"), require = 1, allow = 1)
    private void fieldwork$expectEcho(CallbackInfo ci) {
        var handler = (SchematicHandler) (Object) this;
        if (BlueprintSelection.valid(activeSchematicItem) && handler.getTransformation() != null)
            fieldwork$echoes.expect(activeHotbarSlot, activeSchematicItem, handler.getTransformation().getAnchor(), handler.getTransformation().toSettings(), handler.isDeployed());
    }
    @WrapOperation(method = "setupRenderer", at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/schematics/SchematicItem;loadSchematic(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;"), require = 1, allow = 1)
    private StructureTemplate fieldwork$capture(Level level, ItemStack stack, Operation<StructureTemplate> upstream) {
        var template = upstream.call(level, stack);
        // Only offhand assistance consumes the template; main hand retains its
        // native preview without comparison discovery or extra HUD state.
        if (activeHotbarSlot == BlueprintSelection.OFFHAND_SLOT) SchematicClientState.capture(template);
        else SchematicClientState.clear();
        return template;
    }
    @Inject(method = "onMouseInput", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void fieldwork$controllerFirst(int button, boolean pressed, CallbackInfoReturnable<Boolean> cir) {
        if (OffhandProjectionBuffer.activeOffhand((SchematicHandler) (Object) this) && button == 1 && pressed && ControllerGesture.preferNative()) cir.setReturnValue(false);
    }
    @WrapOperation(method = "onMouseInput(IZ)Z",
        at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/schematics/client/tools/ISchematicTool;handleRightClick()Z"), require = 1, allow = 1)
    private boolean fieldwork$localDeployment(ISchematicTool tool, Operation<Boolean> upstream) {
        var local = tool instanceof DeployTool
            ? BlueprintLocalDeployment.begin(fieldwork$deploymentSelection()) : null;

        boolean handled = upstream.call(tool);

        if (!handled || local == null) {
            return handled;
        }
        var handler = (SchematicHandler) (Object) this;
        var transformation = handler.getTransformation();
        var snapshot = transformation == null ? null : local.acknowledge(fieldwork$deploymentSelection(),
            ((SchematicTransformationAccessor) transformation).fieldwork$positionTarget(), handler.isDeployed());
        if (snapshot != null) {
            fieldwork$previous = snapshot;
        }
        return handled;
    }
    @Unique
    private BlueprintLocalDeployment.Selection fieldwork$deploymentSelection() {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (!active || player == null || minecraft.level != fieldwork$world || player != fieldwork$player) {
            return null;
        }
        var selected = BlueprintSelection.select(player);
        if (selected == null || selected.slot() != activeHotbarSlot || selected.slot() != fieldwork$previousSlot
            || selected.stack() != activeSchematicItem) {
            return null;
        }
        return new BlueprintLocalDeployment.Selection(minecraft.level, player, selected.slot(), selected.stack(), fieldwork$previous);
    }
    @WrapOperation(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/createmod/catnip/render/SuperRenderTypeBuffer;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/schematics/client/SchematicRenderer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/createmod/catnip/render/SuperRenderTypeBuffer;)V"), require = 3, allow = 3)
    private void fieldwork$offhandOpacity(SchematicRenderer renderer, PoseStack pose, SuperRenderTypeBuffer buffers, Operation<Void> upstream) {
        boolean offhand = OffhandProjectionBuffer.activeOffhand((SchematicHandler) (Object) this);
        Mirror variant = renderer == renderers[1] ? Mirror.FRONT_BACK : renderer == renderers[2] ? Mirror.LEFT_RIGHT : Mirror.NONE;
        ((SchematicGhostRenderer) renderer).fieldwork$visibility(offhand ? SchematicClientState.hiddenGhosts((SchematicHandler) (Object) this) : Set.of(), variant, SchematicClientState.templateSize());
        upstream.call(renderer, pose, OffhandProjectionBuffer.forGhost((SchematicHandler) (Object) this, buffers));
    }
}
