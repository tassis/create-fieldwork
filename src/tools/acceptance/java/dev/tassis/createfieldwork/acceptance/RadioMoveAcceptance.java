package dev.tassis.createfieldwork.acceptance;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.simulated_team.simulated.content.blocks.redstone.AbstractLinkedReceiverBlockEntity;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Move the transmitting endpoint into an actual child assembly; the receiving
 * endpoint and isolator stay in the parent craft. No manual refresh or heatmap
 * ticks. (The moved-receiver direction was removed: it exercised an upstream
 * Create gap — a moved receiver is not re-registered into the radio network —
 * not a Fieldwork guarantee.)
 */
final class RadioMoveAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private int index;
    private BlockPos source;
    private BlockPos receiver;
    private BlockPos marker;
    private BlockPos weak;

    RadioMoveAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) {
        this.level = level;
        this.check = check;
    }

    private boolean simulated() { return (index & 1) != 0; }
    private int expected() { return (index & 2) != 0 ? 9 : 0; }

    void tick(int tick) {
        var name = "case=" + index + " sim=" + simulated() + " tick=" + tick;
        switch ((tick - 20) % 5) {
            case 0 -> setup();
            case 2 -> {
                link(source).transmit(15);
                if (weak != null) link(weak).transmit(9);
                if (simulated()) sim().updateSignal();
                check.accept(name + " private baseline=" + signal(), signal() == 15);
                var blocks = List.of(source.below(), source);
                var child = SubLevelAssemblyHelper.assembleBlocks(level, source, blocks, BoundingBox3i.from(blocks));
                // The child is assembled inside this same driver tick, so the
                // async membership scan has not run for it yet; settle it before
                // consuming its scope answer (the parent craft was assembled two
                // ticks earlier and is already scanned to PRIVATE).
                MembershipSettle.settle(FieldworkStateAccess.get(level.getServer()), IsolationRuntime.key(child));
                source = child.getPlot().getCenterBlock();
                int first = signal();
                check.accept(name + " first=" + first, ScopeResolver.at(level, source) == Scope.WORLD
                    && ScopeResolver.at(level, marker).equals(ScopeResolver.at(level, receiver))
                    && ScopeResolver.at(level, marker) instanceof Scope.Private);
                link(source).transmit(12);
                check.accept(name + " changed source=12 actual=" + signal(), link(source).getSignal() == 12
                    && (signal() == 15 || signal() == expected() || signal() == 0));
            }
            case 3 -> {
                check.accept(name + " T+1 expected=" + expected() + " actual=" + signal()
                    + " weak=" + (weak == null ? 0 : link(weak).getSignal()), signal() == expected()
                    && (weak == null || link(weak).getSignal() == 9));
                link(source).transmit(14);
                check.accept(name + " changed source=14 actual=" + signal(), signal() == expected());
            }
            case 4 -> {
                check.accept(name + " stable=" + signal(), signal() == expected());
                index++;
            }
        }
    }

    private void setup() {
        var origin = new BlockPos(1, 120, 4 + 16 * index);
        var chunk = new ChunkPos(origin);
        level.setChunkForced(chunk.x, chunk.z, true);
        var blocks = new ArrayList<BlockPos>();
        for (int x = 0; x <= 10; x++) {
            var floor = origin.east(x).below();
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            blocks.add(floor);
        }
        var craft = SubLevelAssemblyHelper.assembleBlocks(level, origin, blocks, BoundingBox3i.from(blocks));
        source = craft.getPlot().getCenterBlock();
        marker = source.east(5);
        receiver = source.east(10);
        level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        place(source, false);
        place(receiver, true);
        weak = null;
        if (expected() == 9) {
            weak = source.east(3);
            place(weak, false);
        }
    }

    private void place(BlockPos pos, boolean listening) {
        LinkBehaviour behaviour;
        if (listening && simulated()) {
            level.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(pos, SimBlocks.DIRECTIONAL_LINKED_RECEIVER.getDefaultState()
                .setValue(DirectionalBlock.FACING, Direction.WEST), 3);
            sim().tick();
            behaviour = sim().getBehaviour(LinkBehaviour.TYPE);
        } else {
            level.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
            var be = link(pos);
            be.tick();
            if (listening) {
                level.setBlock(pos, be.getBlockState().setValue(RedstoneLinkBlock.RECEIVER, true), 3);
                be.tick();
            }
            behaviour = be.getBehaviour(LinkBehaviour.TYPE);
        }
        var keys = List.of(Items.DIAMOND, Items.EMERALD, Items.IRON_INGOT, Items.GOLD_INGOT,
            Items.COAL, Items.APPLE, Items.REDSTONE, Items.LAPIS_LAZULI);
        behaviour.setFrequency(true, new ItemStack(keys.get(index)));
        behaviour.setFrequency(false, new ItemStack(Items.EMERALD));
    }

    private RedstoneLinkBlockEntity link(BlockPos pos) {
        return (RedstoneLinkBlockEntity) level.getBlockEntity(pos);
    }

    private AbstractLinkedReceiverBlockEntity sim() {
        return (AbstractLinkedReceiverBlockEntity) level.getBlockEntity(receiver);
    }

    private int signal() {
        if (level.getBlockEntity(receiver) == null) {
            throw new AssertionError("missing receiver " + receiver + " " + level.getBlockState(receiver)
                + " floor=" + level.getBlockState(receiver.below()) + " scope=" + ScopeResolver.at(level, receiver));
        }
        return simulated() ? sim().receivedSignal : link(receiver).getReceivedSignal();
    }
}
