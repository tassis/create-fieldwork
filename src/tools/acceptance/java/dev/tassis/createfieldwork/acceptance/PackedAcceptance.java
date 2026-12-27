package dev.tassis.createfieldwork.acceptance;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import com.simibubi.create.content.trains.schedule.condition.RedstoneLinkCondition;
import net.createmod.catnip.data.Couple;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Real serializer lazy-BE branch with keepPacked input flags; main owns all publication decisions. */
final class PackedAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    PackedAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) { this.level = level; this.check = check; }

    private ServerSubLevel loaded;
    private final CompoundTag context = new CompoundTag();

    boolean tick(int tick) {
        boolean isolated = tick >= 26 && tick < 32;
        boolean positive = tick >= 32;
        int age = (tick - 20) % 6;
        var state = FieldworkStateAccess.get(level.getServer());
        var queried = Couple.create(Frequency.of(new ItemStack(Items.DIAMOND)), Frequency.of(new ItemStack(Items.EMERALD)));
        if (tick == 20) checkAttachedRead(queried);
        if (age == 0) {
            var origin = new BlockPos(64 * ((tick - 20) / 6), 120, 0);
            level.setChunkForced(origin.getX() >> 4, 0, true);
            if (positive) {
                var other = origin.south(5);
                level.setBlock(other.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                level.setBlock(other, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
                var world = (RedstoneLinkBlockEntity) level.getBlockEntity(other);
                world.tick();
                world.getBehaviour(LinkBehaviour.TYPE).setFrequency(true, new ItemStack(Items.DIAMOND));
                world.getBehaviour(LinkBehaviour.TYPE).setFrequency(false, new ItemStack(Items.EMERALD));
                world.transmit(15);
            }
            load(isolated, origin);
            var scope = state.membership().answer(IsolationRuntime.key(loaded));
            check.accept("packed restoration awaiting verification", scope == Scope.PENDING);
            check.accept("unconfirmed packed source before native registration",
                state.publications().unconfirmedPublicSource(level, queried));
            check.accept("HIGH during load, confirmed positive=" + positive,
                condition(false).tickCompletion(level, null, context) == positive);
            check.accept("LOW waits during load", !condition(true).tickCompletion(level, null, new CompoundTag()));
        }
        if (age == 4) {
            var key = IsolationRuntime.key(loaded);
            check.accept("natural scope isolated=" + isolated,
                state.membership().answer(key).equals(isolated ? Scope.privateCraft(key) : Scope.WORLD));
            var bucket = Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(queried);
            check.accept("restored endpoint registered naturally", bucket != null && bucket.stream()
                .anyMatch(e -> e.getLocation().equals(loaded.getPlot().getCenterBlock()) && e.getTransmittedStrength() == 15));
            check.accept("no pending public source", !state.publications().unconfirmedPublicSource(level, queried));
            check.accept("registered HIGH isolated=" + isolated,
                condition(false).tickCompletion(level, null, new CompoundTag()) == !isolated);
            check.accept("registered LOW isolated=" + isolated,
                condition(true).tickCompletion(level, null, new CompoundTag()) == isolated);
            if (!positive) check.accept("pending context re-evaluated",
                condition(false).tickCompletion(level, null, context) == !isolated);
            SubLevelContainer.getContainer(level).removeSubLevel(loaded, SubLevelRemovalReason.REMOVED);
        }
        return tick == 37;
    }

    // Chunk-load indexing cannot see data read into a newly placed, attached link.
    private void checkAttachedRead(Couple<Frequency> queried) {
        var pos = new BlockPos(0, 120, 9);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        try {
            var link = (RedstoneLinkBlockEntity) level.getBlockEntity(pos);
            var tag = link.saveWithFullMetadata(level.registryAccess());
            tag.put("FrequencyFirst", new ItemStack(Items.DIAMOND).save(level.registryAccess()));
            tag.put("FrequencyLast", new ItemStack(Items.EMERALD).save(level.registryAccess()));
            var low = condition(true);
            var stamp = new CompoundTag();
            check.accept("LOW initially sees no public power", low.tickCompletion(level, null, new CompoundTag()));
            link.loadWithComponents(tag, level.registryAccess());
            check.accept("attached read sets the queried frequency", link.getBehaviour(LinkBehaviour.TYPE).getNetworkKey().equals(queried));
            check.accept("LOW waits after attached read until registration", !low.tickCompletion(level, null, stamp));
            link.tick();
            check.accept("unpowered registration confirms LOW", low.tickCompletion(level, null, stamp));
        } finally {
            level.removeBlock(pos, false);
            level.removeBlock(pos.below(), false);
        }
    }

    private void load(boolean isolated, BlockPos origin) {
        var container = SubLevelContainer.getContainer(level);
        level.setBlock(origin.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        level.setBlock(origin, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        var source = (RedstoneLinkBlockEntity) level.getBlockEntity(origin); source.tick();
        source.getBehaviour(LinkBehaviour.TYPE).setFrequency(true, new ItemStack(Items.DIAMOND));
        source.getBehaviour(LinkBehaviour.TYPE).setFrequency(false, new ItemStack(Items.EMERALD));
        var blocks = new ArrayList<BlockPos>(List.of(origin, origin.below()));
        if (isolated) {
            level.setBlock(origin.offset(1, 0, 0), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
            blocks.add(origin.offset(1, 0, 0));
        }
        var craft = SubLevelAssemblyHelper.assembleBlocks(level, origin, blocks, BoundingBox3i.from(blocks));
        var stored = craft.getPlot().getCenterBlock();
        source = (RedstoneLinkBlockEntity) level.getBlockEntity(stored); source.tick(); source.transmit(15);
        var data = SubLevelSerializer.toData(craft, List.of());
        int flags = 0;
        var chunks = data.fullTag().getCompound("plot").getCompound("chunks");
        for (String key : chunks.getAllKeys()) for (var entry : chunks.getCompound(key).getList("block_entities", 10)) {
            ((CompoundTag) entry).putBoolean("keepPacked", true); flags++;
        }
        check.accept("packed fixture actually flags saved block entities isolated=" + isolated, flags > 0);
        container.removeSubLevel(craft, SubLevelRemovalReason.REMOVED);
        loaded = SubLevelSerializer.fullyLoad(level, data);
        check.accept("real serializer restores packed fixture isolated=" + isolated, loaded != null);
    }

    private RedstoneLinkCondition condition(boolean low) {
        var condition = new RedstoneLinkCondition();
        condition.setItem(0, new ItemStack(Items.DIAMOND)); condition.setItem(1, new ItemStack(Items.EMERALD));
        condition.getData().putInt("Inverted", low ? 1 : 0);
        return condition;
    }
}
