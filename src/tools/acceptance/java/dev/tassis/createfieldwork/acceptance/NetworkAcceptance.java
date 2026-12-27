package dev.tassis.createfieldwork.acceptance;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.schedule.condition.RedstoneLinkCondition;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.simulated_team.simulated.content.blocks.redstone.AbstractLinkedReceiverBlockEntity;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlockEntity;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.refresh.RefreshScope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;

import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import net.createmod.catnip.data.Couple;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;

/** Actual main marker, resolver, lifecycle and radio hooks. No research behavior is loaded. */
final class NetworkAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;

    NetworkAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) { this.level = level; this.check = check; }

    void run() {
        var state = FieldworkStateAccess.get(level.getServer());
        check.accept("actual shaped isolator recipe loaded", level.getRecipeManager()
            .byKey(ResourceLocation.fromNamespaceAndPath("create_fieldwork", "redstone_link_isolator")).isPresent());
        content();
        var worldSource = link(new BlockPos(0, 120, 0), false);
        var outside = link(new BlockPos(8, 120, 0), true);
        worldSource.transmit(7);
        state.refresh().refresh();
        signal("public network keeps upstream strength", outside, 7);
        BlockPos origin = new BlockPos(32, 120, 0);
        var source = link(origin, false);
        link(origin.offset(3, 0, 0), true);
        level.setBlock(origin.offset(1, 0, 0), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        var positions = new ArrayList<BlockPos>();
        for (int x = 0; x <= 3; x++) {
            BlockPos floor = origin.offset(x, -1, 0);
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            positions.add(floor);
        }
        positions.add(origin); positions.add(origin.offset(1, 0, 0)); positions.add(origin.offset(3, 0, 0));
        source.transmit(15);
        var craft = SubLevelAssemblyHelper.assembleBlocks(level, origin, positions, BoundingBox3i.from(positions));
        check.accept("actual main lifecycle assembled craft", craft != null);
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        BlockPos stored = craft.getPlot().getCenterBlock();
        var insideSource = initialized(stored);
        var inside = initialized(stored.offset(3, 0, 0));
        insideSource.transmit(15);
        state.refresh().refresh();
        check.accept("main reconstruction finds actual isolator", state.membership().positions(IsolationRuntime.key(craft)).contains(stored.offset(1, 0, 0)));
        check.accept("actual marker ACTIVE derives from membership", level.getBlockState(stored.offset(1, 0, 0)).getValue(IsolatorBlock.ACTIVE));
        signal("same craft keeps signal", inside, 15);
        signal("private15 does not replace public7", outside, 7);
        insideSource.transmit(0); worldSource.transmit(15);
        state.refresh().refresh();
        signal("world15 cannot feed private receiver", inside, 0);
        insideSource.transmit(15); worldSource.transmit(7);
        // Both sources are west of this directional receiver; do not mistake
        // upstream directional rejection for a scope-refresh failure.
        var simPos = new BlockPos(40, 120, 0);
        level.setBlock(simPos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(simPos, SimBlocks.DIRECTIONAL_LINKED_RECEIVER.getDefaultState().setValue(DirectionalBlock.FACING, Direction.WEST), 3);
        var simulated = (AbstractLinkedReceiverBlockEntity) level.getBlockEntity(simPos);
        simulated.tick();
        frequency(simulated.getBehaviour(LinkBehaviour.TYPE));
        simulated.updateSignal();
        check.accept("main Simulated consumer rejects private15 and keeps world7", simulated.receivedSignal == 7);

        level.removeBlock(stored.offset(1, 0, 0), false);
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        check.accept("last actual marker removal publishes WORLD", state.membership().answer(IsolationRuntime.key(craft)) == Scope.WORLD);
        signal("last-marker return already refreshed outside", outside, 15);
        check.accept("last-marker return refreshed Simulated expected=15 actual=" + simulated.receivedSignal, simulated.receivedSignal == 15);

        level.setBlock(stored.offset(1, 0, 0), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        signal("first-marker return already withdrew private15", outside, 7);
        check.accept("first-marker return withdrew Simulated", simulated.receivedSignal == 7);
        level.setBlock(stored.offset(2, 0, 0), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        level.removeBlock(stored.offset(1, 0, 0), false);
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        signal("two-to-one stays private", outside, 7);
        check.accept("membership contains only the remaining actual marker", state.membership().positions(IsolationRuntime.key(craft)).size() == 1);
        missingContainer(IsolationRuntime.key(craft), stored);
        train(worldSource, insideSource, stored.offset(2, 0, 0), IsolationRuntime.key(craft));
        trainEdgeCases(worldSource);
        callbacksAndFailure(craft, worldSource, insideSource, stored.offset(2, 0, 0));
        refreshRange(worldSource, insideSource, outside, stored.offset(2, 0, 0), IsolationRuntime.key(craft));
        lateRegistration(worldSource);
        afterVisualFault(craft, outside, stored.offset(2, 0, 0));
    }

    private void missingContainer(CraftKey key, BlockPos stored) {
        var publications = FieldworkStateAccess.get(level.getServer()).publications();
        var pos = new BlockPos(242, 120, 0);
        try {
            var field = ServerLevel.class.getDeclaredField("sable$plotContainer");
            field.setAccessible(true);
            var original = field.get(level);
            publications.expect(level, pos, null);
            try {
                field.set(level, null);
                check.accept("missing container defers world and plot locations",
                    ScopeResolver.at(level, pos) == Scope.PENDING && ScopeResolver.at(level, stored) == Scope.PENDING);
                check.accept("missing container defers a verified craft", ScopeResolver.craft(level, key) == Scope.PENDING);
                check.accept("missing container cannot exclude a pending transmitter",
                    publications.unresolvedIn(level, Set.of(key), Set.of()));
            } finally {
                field.set(level, original);
                publications.published(level, pos);
            }
            check.accept("restoring container recovers world and private ownership",
                ScopeResolver.at(level, pos) == Scope.WORLD && ScopeResolver.at(level, stored) instanceof Scope.Private);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private RedstoneLinkBlockEntity link(BlockPos pos, boolean receiver) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.RECEIVER, false)
            .setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        var entity = initialized(pos);
        if (receiver) {
            level.setBlock(pos, entity.getBlockState().setValue(RedstoneLinkBlock.RECEIVER, true), 3);
            entity.tick();
        }
        frequency(entity.getBehaviour(LinkBehaviour.TYPE));
        return entity;
    }

    private RedstoneLinkBlockEntity initialized(BlockPos pos) {
        var entity = (RedstoneLinkBlockEntity) level.getBlockEntity(pos);
        if (entity == null) throw new AssertionError("Missing actual link at " + pos);
        entity.tick();
        return entity;
    }

    private void frequency(LinkBehaviour behaviour) {
        behaviour.setFrequency(true, new ItemStack(Items.DIAMOND));
        behaviour.setFrequency(false, new ItemStack(Items.EMERALD));
    }

    private void signal(String name, RedstoneLinkBlockEntity receiver, int expected) {
        check.accept(name + " expected=" + expected + " actual=" + receiver.getReceivedSignal(), receiver.getReceivedSignal() == expected);
    }

    private RedstoneLinkCondition condition(boolean low) {
        var condition = new RedstoneLinkCondition();
        condition.setItem(0, new ItemStack(Items.DIAMOND));
        condition.setItem(1, new ItemStack(Items.EMERALD));
        condition.getData().putInt("Inverted", low ? 1 : 0);
        return condition;
    }

    private void train(RedstoneLinkBlockEntity world, RedstoneLinkBlockEntity privateSource, BlockPos marker, CraftKey key) {
        var state = FieldworkStateAccess.get(level.getServer());
        world.transmit(0); privateSource.transmit(15);
        MembershipSettle.settle(state, key);
        // Train is intentionally not consulted by the approved public-observer contract.
        check.accept("fixed WORLD train HIGH ignores private-only", !condition(false).tickCompletion(level, null, new CompoundTag()));
        check.accept("fixed WORLD train LOW accepts private-only absence", condition(true).tickCompletion(level, null, new CompoundTag()));
        var high = condition(false);
        var context = new CompoundTag();
        check.accept("train public absence is cached", !high.tickCompletion(level, null, context) && context.contains("LastChecked"));
        level.removeBlock(marker, false);
        MembershipSettle.settle(state, key);
        check.accept("train source scope-only change invalidates absence", high.tickCompletion(level, null, context));
        check.accept("unchanged decisive train cache preserves upstream false", !high.tickCompletion(level, null, context));
        context.putUUID("FieldworkSession", UUID.randomUUID());
        check.accept("train session mismatch rechecks", high.tickCompletion(level, null, context));
        level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        MembershipSettle.settle(state, key);
        // The D02 publication-pending window is dormant since R1; the fixed-WORLD
        // query only observes registered public sources.
        check.accept("unrelated global caller remains unfiltered", Create.REDSTONE_LINK_NETWORK_HANDLER.hasAnyLoadedPower(privateSource.getBehaviour(LinkBehaviour.TYPE).getNetworkKey()));
    }

    private void callbacksAndFailure(ServerSubLevel craft, RedstoneLinkBlockEntity world, RedstoneLinkBlockEntity source, BlockPos marker) {
        var state = FieldworkStateAccess.get(level.getServer());
        var frequency = source.getBehaviour(LinkBehaviour.TYPE).getNetworkKey();
        var child = new Listener(new BlockPos(8, 120, 0), frequency);
        var callback = new Listener(new BlockPos(8, 120, 1), frequency);
        Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, child);
        child.throwOnce = true;
        try {
            Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, callback);
            throw new AssertionError("expected a callback failure after native insertion");
        } catch (IllegalStateException expected) {
            if (!"acceptance receiver failure".equals(expected.getMessage())) throw expected;
        }
        check.accept("Fieldwork leaves third-party endpoint registration to its owner",
            Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(frequency).contains(callback));
        Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(level, callback);
        Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, callback);
        boolean[] observed = {false};
        int[] childValue = {-1};
        callback.callback = signal -> {
            if (signal == 15 && !observed[0]) {
                observed[0] = true;
                // Since R1 the callback fires from the committed WORLD publication
                // (an UNVERIFIED craft would filter the 15 out entirely), so the
                // reentrant query must observe that same committed cache answer.
                var nested = ScopeResolver.at(level, source.getBlockPos());
                check.accept("reentrant callback query sees the committed cache answer, actual=" + nested, nested == Scope.WORLD);
                // Create does not set a custom non-LinkBehaviour anchor's own
                // received field. Recompute via the real registered WORLD source
                // and observe child as a distinct receiver in that nested call.
                Create.REDSTONE_LINK_NETWORK_HANDLER.updateNetworkOf(level, world.getBehaviour(LinkBehaviour.TYPE));
                childValue[0] = child.signal;
            }
        };
        level.removeBlock(marker, false);
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        check.accept("final refresh callback was exercised", observed[0]);
        check.accept("reentrant network call receives the committed public scope; actual=" + childValue[0], childValue[0] == 15);
        level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        callback.callback = signal -> {};
        callback.throwOnce = true;
        boolean receiverFailed = false;
        try {
            level.removeBlock(marker, false);
            state.refresh().refresh();
        } catch (IllegalStateException expected) {
            receiverFailed = expected.getMessage().equals("acceptance receiver failure");
        }
        check.accept("receiver failure propagates after marker write", receiverFailed && level.getBlockState(marker).isAir());
        check.accept("failed scope remains PENDING", ScopeResolver.at(level, source.getBlockPos()) == Scope.PENDING);

        BlockPos independent = new BlockPos(160, 120, 0);
        level.setBlock(independent.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(independent, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        var blocks = java.util.List.of(independent, independent.below());
        var other = SubLevelAssemblyHelper.assembleBlocks(level, independent, blocks, BoundingBox3i.from(blocks));
        MembershipSettle.settle(state, IsolationRuntime.key(other));
        check.accept("independent B settles private", state.membership().answer(IsolationRuntime.key(other)).equals(Scope.privateCraft(IsolationRuntime.key(other))));
        var unrelatedLow = condition(true);
        unrelatedLow.setItem(0, new ItemStack(Items.GOLD_INGOT));
        check.accept("known unrelated frequency is not globally frozen by A failure", unrelatedLow.tickCompletion(level, null, new CompoundTag()));
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        check.accept("craft A settles WORLD after actual removal", state.membership().answer(IsolationRuntime.key(craft)) == Scope.WORLD);
        level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(level, callback);
        Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(level, child);
    }

    static final class Listener implements IRedstoneLinkable {
        final BlockPos position;
        Couple<Frequency> frequency;
        int signal;
        boolean throwOnce;
        IntConsumer callback = value -> {};
        Listener(BlockPos position, Couple<Frequency> frequency) { this.position = position; this.frequency = frequency; }
        @Override public int getTransmittedStrength() { return 0; }
        @Override public boolean isListening() { return true; }
        @Override public void setReceivedStrength(int value) {
            if (throwOnce) { throwOnce = false; throw new IllegalStateException("acceptance receiver failure"); }
            signal = value; callback.accept(value);
        }
        @Override public boolean isAlive() { return true; }
        @Override public BlockPos getLocation() { return position; }
        @Override public Couple<Frequency> getNetworkKey() { return frequency; }
    }

    private void refreshRange(RedstoneLinkBlockEntity world, RedstoneLinkBlockEntity source,
                              RedstoneLinkBlockEntity outside, BlockPos marker, CraftKey key) {
        var state = FieldworkStateAccess.get(level.getServer());
        var range = com.simibubi.create.infrastructure.config.AllConfigs.server().logistics.linkRange;
        int previous = range.get();
        var middle = link(new BlockPos(20, 120, 0), true);
        try {
            range.set(16);
            level.removeBlock(marker, false);
            MembershipSettle.settle(state, key);
            signal("cold refresh keeps only in-range WORLD7 at receiver8", outside, 7);
            signal("cold refresh gives public craft15 only to in-range receiver20", middle, 15);
            level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
            MembershipSettle.settle(state, key);
            signal("private transition withdraws in-range15 without granting distant7", middle, 0);
            signal("private transition preserves still-legal WORLD7", outside, 7);
        } finally {
            range.set(previous);
            state.refresh().refresh();
        }
    }

    private void lateRegistration(RedstoneLinkBlockEntity world) {
        BlockPos pos = new BlockPos(224, 120, 0);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        // The D02 unknown-publication flag is dormant since R1; only registered
        // public sources are observable, before and after registration.
        var source = initialized(pos);
        frequency(source.getBehaviour(LinkBehaviour.TYPE));
        source.transmit(7);
        check.accept("registered WORLD positive completes HIGH", condition(false).tickCompletion(level, null, new CompoundTag()));
        level.removeBlock(pos, false);
        world.transmit(7);
    }

    private void content() {
        var tab = dev.tassis.createfieldwork.platform.registry.OptionalFieldworkContent.FIELDWORK_TAB.get();
        check.accept("Fieldwork has a registered dedicated creative tab", ResourceLocation.fromNamespaceAndPath("create_fieldwork", "main")
            .equals(net.minecraft.core.registries.BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab)));
        check.accept("Fieldwork creative tab uses the isolator icon", tab.getIconItem().is(FieldworkContent.ISOLATOR_ITEM.get()));
        tab.buildContents(new net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), false, level.registryAccess()));
        check.accept("Fieldwork tab exposes both isolators and the desk without operator permissions", tab.shouldDisplay()
            && tab.getDisplayItems().size() == 3 && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(FieldworkContent.ISOLATOR_ITEM.get()))
            && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(FieldworkContent.BRASS_ISOLATOR_ITEM.get()))
            && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(FieldworkContent.SCRIBING_TABLE_ITEM.get())));
        check.accept("Fieldwork tab also exposes the isolator to creative search", tab.getSearchTabDisplayItems().stream()
            .anyMatch(stack -> stack.is(FieldworkContent.ISOLATOR_ITEM.get())));
        var recipeId = ResourceLocation.fromNamespaceAndPath("create_fieldwork", "redstone_link_isolator");
        var holder = level.getRecipeManager().byKey(recipeId).orElseThrow();
        check.accept("isolator recipe is ordinary shaped crafting", holder.value() instanceof ShapedRecipe);
        var recipe = (ShapedRecipe) holder.value();
        var ingredients = new ArrayList<>(java.util.List.of(
            new ItemStack(Items.OBSIDIAN), AllItems.ANDESITE_ALLOY.asStack(), new ItemStack(Items.OBSIDIAN),
            AllItems.ELECTRON_TUBE.asStack(), AllBlocks.REDSTONE_LINK.asStack(), AllItems.ELECTRON_TUBE.asStack(),
            AllItems.ANDESITE_ALLOY.asStack(), AllItems.PRECISION_MECHANISM.asStack(), AllItems.ANDESITE_ALLOY.asStack()));
        var input = CraftingInput.of(3, 3, ingredients);
        check.accept("approved OBO/ELE/BPB ingredients match actual recipe", recipe.matches(input, level));
        var output = recipe.assemble(input, level.registryAccess());
        check.accept("approved recipe outputs exactly one actual isolator item", output.is(FieldworkContent.ISOLATOR_ITEM.get()) && output.getCount() == 1);
        ingredients.set(4, ItemStack.EMPTY);
        check.accept("recipe cannot omit the Redstone Link", !recipe.matches(CraftingInput.of(3, 3, ingredients), level));
        var pos = new BlockPos(16, 120, 16);
        level.setBlock(pos, FieldworkContent.ISOLATOR.get().defaultBlockState().setValue(IsolatorBlock.ACTIVE, true), 3);
        var block = level.getBlockState(pos);
        check.accept("WORLD placement normalizes misleading saved ACTIVE", !block.getValue(IsolatorBlock.ACTIVE));
        check.accept("actual isolator has registered block entity", level.getBlockEntity(pos) instanceof IsolatorBlockEntity);
        boolean noSignal = true;
        for (var direction : Direction.values()) noSignal &= block.getSignal(level, pos, direction) == 0;
        check.accept("isolator emits no ordinary redstone", noSignal && !block.isSignalSource());
        var drops = net.minecraft.world.level.block.Block.getDrops(block, level, pos, level.getBlockEntity(pos), null, new ItemStack(Items.DIAMOND_PICKAXE));
        check.accept("actual loot table drops one isolator", drops.size() == 1 && drops.getFirst().is(FieldworkContent.ISOLATOR_ITEM.get()) && drops.getFirst().getCount() == 1);
        check.accept("diamond pickaxe satisfies registered tool tags", new ItemStack(Items.DIAMOND_PICKAXE).isCorrectToolForDrops(block));
        check.accept("wooden pickaxe does not satisfy registered tier", !new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(block));
        check.accept("recipe unlock advancement loaded", level.getServer().getAdvancements().get(ResourceLocation.fromNamespaceAndPath("create_fieldwork", "recipes/redstone_link_isolator")) != null);
        level.removeBlock(pos, false);
    }

    private void trainEdgeCases(RedstoneLinkBlockEntity world) {
        var state = FieldworkStateAccess.get(level.getServer());
        var key = Couple.create(Frequency.of(new ItemStack(Items.REDSTONE)), Frequency.of(new ItemStack(Items.GLOWSTONE_DUST)));
        var source = new CountingSource(new BlockPos(240, 120, 0), key);
        Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, source);
        var high = condition(false); var low = condition(true);
        missingEndpointData(source, high, low);
        for (var condition : java.util.List.of(high, low)) {
            condition.setItem(0, new ItemStack(Items.REDSTONE)); condition.setItem(1, new ItemStack(Items.GLOWSTONE_DUST));
            check.accept("missing schedule data defers " + (condition == high ? "HIGH" : "LOW"),
                !condition.tickCompletion(level, null, null) && !condition.tickCompletion(null, null, new CompoundTag()));
            // Simulate a missing query context inside the native global power read.
            var interrupted = new CompoundTag();
            source.onRead = () -> {
                if (state.trainQuery().prepared() != null) {
                    state.trainQuery().prepared(null);
                    source.onRead = null;
                }
            };
            check.accept("lost context defers " + (condition == high ? "HIGH" : "LOW"),
                !condition.tickCompletion(level, null, interrupted) && source.onRead == null
                    && !interrupted.contains("LastChecked") && state.trainQuery().prepared() == null);
            check.accept("next tick rechecks " + (condition == high ? "HIGH" : "LOW"),
                condition.tickCompletion(level, null, interrupted) == (condition == high) && interrupted.contains("LastChecked"));
            var changed = new CompoundTag();
            source.onRead = () -> {
                source.onRead = null;
                condition.setItem(0, new ItemStack(Items.GOLD_INGOT));
            };
            check.accept("frequency mutation defers " + (condition == high ? "HIGH" : "LOW"),
                !condition.tickCompletion(level, null, changed) && source.onRead == null && !changed.contains("LastChecked"));
            check.accept("changed frequency re-evaluated " + (condition == high ? "HIGH" : "LOW"),
                condition.tickCompletion(level, null, changed) == (condition == low) && changed.contains("LastChecked"));
            condition.setItem(0, new ItemStack(Items.REDSTONE));
        }
        var context = new CompoundTag();
        check.accept("known public positive remains decisive", high.tickCompletion(level, null, context));
        var lowContext = new CompoundTag();
        check.accept("sole public source prevents LOW before unregister", !low.tickCompletion(level, null, lowContext));
        source.onRead = () -> {
            var enclosing = state.trainQuery().prepared();
            if (enclosing == null) return;
            source.onRead = null;
            int before = source.reads;
            check.accept("nested LOW cache hit preserves the enclosing HIGH result without a source scan",
                !low.tickCompletion(level, null, lowContext) && source.reads == before
                    && state.trainQuery().prepared() == enclosing);
        };
        check.accept("outer HIGH completes and releases its context after a cached nested query",
            high.tickCompletion(level, null, new CompoundTag()) && source.onRead == null && state.trainQuery().prepared() == null);
        int version = Create.REDSTONE_LINK_NETWORK_HANDLER.globalPowerVersion.get();
        Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(level, source);
        check.accept("upstream last-member removal leaves power version unchanged", Create.REDSTONE_LINK_NETWORK_HANDLER.globalPowerVersion.get() == version);
        check.accept("local visibility epoch handles last-member removal cache", low.tickCompletion(level, null, lowContext));

        // The fixed-WORLD train observer must see a live public positive source
        // on the condition's frequency regardless of the tiny link range below.
        world.transmit(7);
        var range = com.simibubi.create.infrastructure.config.AllConfigs.server().logistics.linkRange;
        int previous = range.get();
        try {
            range.set(2);
            check.accept("WORLD train query introduces no range restriction", condition(false).tickCompletion(level, null, new CompoundTag()));
        } finally { range.set(previous); }
        world.transmit(0);
        var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        BlockPos pos = new BlockPos(0, 200, 0);
        nether.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        nether.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        var remote = (RedstoneLinkBlockEntity) nether.getBlockEntity(pos); remote.tick();
        frequency(remote.getBehaviour(LinkBehaviour.TYPE)); remote.transmit(9);
        check.accept("WORLD train still observes public sources across dimensions", condition(false).tickCompletion(level, null, new CompoundTag()));
        nether.removeBlock(pos, false);
        check.accept("PRIVATE-only remains invisible after remote WORLD removal", condition(true).tickCompletion(level, null, new CompoundTag()));
        world.transmit(7);
    }

    private void missingEndpointData(CountingSource source, RedstoneLinkCondition high, RedstoneLinkCondition low) {
        var state = FieldworkStateAccess.get(level.getServer());
        var network = Create.REDSTONE_LINK_NETWORK_HANDLER;
        var pos = source.position;
        var listener = new Listener(pos.east(), source.key);
        network.addToNetwork(level, listener);
        try {
            state.refresh().refresh(RefreshScope.frequency(level.dimension(), source.key));
            check.accept("external listener initially sees power", listener.signal == 5);
            source.position = null;
            check.accept("missing source position denies direct and pair reads",
                !ScopeResolver.direct(level, source, listener.position) && !ScopeResolver.pair(level, source, listener));
            for (var condition : java.util.List.of(high, low)) {
                condition.setItem(0, new ItemStack(Items.REDSTONE));
                condition.setItem(1, new ItemStack(Items.GLOWSTONE_DUST));
                var context = new CompoundTag();
                check.accept("missing source position defers " + (condition == high ? "HIGH" : "LOW"),
                    !condition.tickCompletion(level, null, context) && !context.contains("LastChecked"));
            }
            var affected = state.refresh().affected(Set.of(level.dimension()), Set.of(), Set.of());
            check.accept("unknown position includes its frequency in withdrawal", affected.isFrequency(level.dimension(), source.key));
            state.refresh().refresh(affected);
            check.accept("missing source position withdraws external listener", listener.signal == 0);
            network.updateNetworkOf(level, source);
            check.accept("unlocated anchor cannot broadcast", listener.signal == 0);
            source.position = pos;
            state.refresh().refresh(affected);
            check.accept("position recovery restores external listener", listener.signal == 5);
            source.missingKey = true;
            state.refresh().refresh(affected);
            check.accept("missing source frequency cannot power its old bucket", listener.signal == 0
                && !high.tickCompletion(level, null, new CompoundTag()) && !low.tickCompletion(level, null, new CompoundTag()));
            source.missingKey = false;
            state.refresh().refresh(affected);
            check.accept("source frequency recovery restores external listener", listener.signal == 5);
            listener.frequency = null;
            state.refresh().refresh(affected);
            check.accept("unresolved listener frequency withdraws stale power", listener.signal == 0);
            listener.frequency = source.key;
            state.refresh().refresh(affected);
            check.accept("frequency recovery restores external listener", listener.signal == 5);
        } finally {
            source.position = pos;
            source.missingKey = false;
            listener.frequency = source.key;
            network.removeFromNetwork(level, listener);
        }
    }

    private static final class CountingSource implements IRedstoneLinkable {
        BlockPos position;
        final Couple<Frequency> key;
        boolean missingKey;
        int reads;
        Runnable onRead;
        CountingSource(BlockPos position, Couple<Frequency> key) { this.position = position; this.key = key; }
        @Override public int getTransmittedStrength() {
            reads++;
            if (onRead != null) onRead.run();
            return 5;
        }
        @Override public void setReceivedStrength(int value) {}
        @Override public boolean isListening() { return false; }
        @Override public boolean isAlive() { return true; }
        @Override public BlockPos getLocation() { return position; }
        @Override public Couple<Frequency> getNetworkKey() { return missingKey ? null : key; }
    }

    private void afterVisualFault(ServerSubLevel craft, RedstoneLinkBlockEntity outside, BlockPos marker) {
        var state = FieldworkStateAccess.get(level.getServer());
        var key = IsolationRuntime.key(craft);
        // R1: the transaction publication seam is retired; the visual seam
        // remains. A failed visual synchronization never breaks the
        // authoritative marker write and stays queued for cold retry.
        level.removeBlock(marker, false);
        MembershipSettle.settle(state, key);
        AcceptanceFaults.throwVisual = true;
        try { level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3); }
        finally { AcceptanceFaults.throwVisual = false; }
        check.accept("visual failure was exercised", AcceptanceFaults.visualReached);
        check.accept("failed visual is queued for cold retry", state.visuals().pendingCount() > 0);
        MembershipSettle.settle(state, key);
        check.accept("visual failure leaves radio private and committed", state.membership().answer(key).equals(Scope.privateCraft(key)));
        signal("visual failure cannot leave private source publicly authorized", outside, 7);
        check.accept("membership-driven visuals derive ACTIVE from committed membership",
            level.getBlockState(marker).getValue(IsolatorBlock.ACTIVE));
    }
}
