package dev.tassis.createfieldwork.acceptance;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.function.BiConsumer;

/** Observe native heatmap splitting and disassembly without advancing any subsystem. */
final class TransitionAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    private final int expected;
    private final BlockPos origin;
    private ServerSubLevel parent;
    private BlockPos source;
    private BlockPos marker;
    private BlockPos receiver;
    private BlockPos weak;

    TransitionAcceptance(ServerLevel level, BiConsumer<String, Boolean> check, int expected) {
        this.level = level;
        this.check = check;
        this.expected = expected;
        origin = new BlockPos(4, 120, expected == 0 ? 4 : 36);
    }

    void tick(int age) {
        String name = "fallback=" + expected + " age=" + age;
        if (age == 0) setup(false);
        if (age == 4) {
            link(source).transmit(15);
            if (weak != null) link(weak).transmit(9);
        }
        if (age == 6) {
            check.accept(name + " private 15", signal() == 15 && ScopeResolver.at(level, source) instanceof Scope.Private
                && ScopeResolver.at(level, receiver).equals(ScopeResolver.at(level, source)));
            check.accept(name + " cut beam", level.removeBlock(source.east(8).below(), false));
        }
        if (age >= 7 && age <= 16) {
            if (level.getBlockState(receiver).isAir()) findReceiver();
            boolean registered = registered(receiver);
            var scope = ScopeResolver.at(level, receiver);
            check.accept(name + " registered=" + registered + " power=" + signal() + " scope=" + scope.getClass().getSimpleName(),
                age < 16 ? signal() == 15 || signal() == 0 || signal() == expected :
                registered && scope == Scope.WORLD && ScopeResolver.at(level, source) instanceof Scope.Private
                    && signal() == expected && (weak == null || link(weak).getSignal() == 9));
        }
        if (age == 16) {
            link(source).transmit(12);
            check.accept(name + " changed private source", link(source).getSignal() == 12 && signal() == expected);
        }
        if (age == 18) {
            check.accept(name + " still separated", signal() == expected && level.getBlockState(marker).getValue(IsolatorBlock.ACTIVE));
            level.setBlock(source.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        }
        if (age == 20) {
            check.accept(name + " private powered floor", signal() == expected && link(source).getSignal() == 15);
            SimAssemblyHelper.disassembleSubLevel(level, parent, source, origin, Rotation.NONE, false);
            marker = origin.east(5);
            source = origin;
        }
        if (age >= 20) {
            var block = level.getBlockState(marker);
            boolean active = block.getValue(IsolatorBlock.ACTIVE);
            boolean registered = registered(source);
            check.accept(name + " returned active=" + active + " source registered=" + registered + " power=" + signal(),
                block.is(FieldworkContent.ISOLATOR.get()) && (age < 26 || !active && registered
                    && ScopeResolver.at(level, source) == Scope.WORLD && signal() == 15));
        }
    }

    void retryTick(int age, boolean inject) {
        var membership = FieldworkStateAccess.get(level.getServer()).membership();
        if (age == 0) setup(true);
        if (age == 4) {
            link(source).transmit(15);
            if (weak != null) link(weak).transmit(9);
        }
        int change = inject ? 6 : 16;
        if (age == change) {
            check.accept("initial public signal " + expected, signal() == expected);
            if (inject) BindingFaults.arm("initial-withdrawal");
            check.accept("remove isolation", level.removeBlock(marker, false));
            check.accept("authorization held pending", ScopeResolver.at(level, source) == Scope.PENDING);
        }
        if (!inject) {
            if (age == 17) check.accept("independent craft publishes on failed retry tick", signal() == 15);
            return;
        }
        if (age == 7 || age == 17) {
            check.accept("retry retained at age " + age + " power=" + signal(), BindingFaults.reached
                && membership.refreshRetriedCrafts() == 1 && signal() == 9
                && ScopeResolver.at(level, source) == Scope.PENDING);
        }
        if (age == 16) BindingFaults.arm("initial-withdrawal");
        if (age == 36) check.accept("second failure backed off", signal() == 9 && membership.refreshRetriedCrafts() == 1);
        if (age == 37) check.accept("automatic recovery with legal power", signal() == 15
            && membership.refreshRetriedCrafts() == 0 && ScopeResolver.at(level, source) == Scope.WORLD);
    }

    private void setup(boolean retry) {
        level.setChunkForced(origin.getX() >> 4, origin.getZ() >> 4, true);
        var floor = new ArrayList<BlockPos>();
        for (int i = 0; i <= 10; i++) {
            var pos = origin.east(i).below();
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
            floor.add(pos);
        }
        parent = SubLevelAssemblyHelper.assembleBlocks(level, origin, floor, BoundingBox3i.from(floor));
        source = parent.getPlot().getCenterBlock();
        receiver = retry ? origin.south(8) : source.east(10);
        if (retry) level.setBlock(receiver.below(), Blocks.STONE.defaultBlockState(), 3);
        marker = source.east(5);
        level.setBlock(marker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        place(source, false);
        place(receiver, true);
        if (expected > 0) {
            weak = origin.south(4);
            level.setBlock(weak.below(), Blocks.STONE.defaultBlockState(), 3);
            place(weak, false);
        }
    }

    private void findReceiver() {
        for (var child : SubLevelContainer.getContainer(level).getAllSubLevels()) {
            if (child == parent) continue;
            for (var pos : IsolationRuntime.blocks(child)) {
                var block = level.getBlockState(pos);
                if (block.is(AllBlocks.REDSTONE_LINK.get()) && block.getValue(RedstoneLinkBlock.RECEIVER)
                    && link(pos).getBehaviour(LinkBehaviour.TYPE).getNetworkKey().equals(link(source).getBehaviour(LinkBehaviour.TYPE).getNetworkKey())) {
                    receiver = pos;
                    return;
                }
            }
        }
        throw new AssertionError("missing split receiver");
    }

    private void place(BlockPos pos, boolean listening) {
        level.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        var link = link(pos);
        link.tick();
        if (listening) {
            level.setBlock(pos, link.getBlockState().setValue(RedstoneLinkBlock.RECEIVER, true), 3);
            link.tick();
        }
        var behaviour = link.getBehaviour(LinkBehaviour.TYPE);
        behaviour.setFrequency(true, new ItemStack(expected == 0 ? Items.DIAMOND : Items.GOLD_INGOT));
        behaviour.setFrequency(false, new ItemStack(Items.EMERALD));
    }

    private boolean registered(BlockPos pos) {
        var behaviour = link(pos).getBehaviour(LinkBehaviour.TYPE);
        var bucket = Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(behaviour.getNetworkKey());
        return bucket != null && bucket.stream().anyMatch(endpoint -> endpoint == behaviour);
    }

    private RedstoneLinkBlockEntity link(BlockPos pos) {
        return (RedstoneLinkBlockEntity) level.getBlockEntity(pos);
    }

    private int signal() {
        return link(receiver).getReceivedSignal();
    }
}
