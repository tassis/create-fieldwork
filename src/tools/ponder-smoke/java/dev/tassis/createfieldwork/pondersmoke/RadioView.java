package dev.tassis.createfieldwork.pondersmoke;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlockEntity;
import dev.tassis.createfieldwork.isolator.smart.BrassIsolatorBlockEntity;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;

import java.util.UUID;

/** Locate each deck independently on each side, including after plot reuse. */
record RadioView(BlockPos first, UUID firstId, BlockPos second, UUID secondId, String status) {
    static RadioView observe(Level level, boolean markerRemoved) {
        var first = RadioChecks.A;
        var second = RadioChecks.B;
        UUID firstId = null;
        UUID secondId = null;
        for (var craft : SubLevelContainer.getContainer(level).getAllSubLevels()) {
            var center = craft.getPlot().getCenterBlock();
            var assembler = findAssembler(level, center);
            if (assembler == null) return invalid("missing assembler near " + center);
            var deck = level.getBlockState(assembler.below());
            if (deck.is(RadioChecks.DECK.get(0)) && firstId == null) {
                first = assembler.east();
                firstId = craft.getUniqueId();
            } else if (deck.is(RadioChecks.DECK.get(1)) && secondId == null) {
                second = assembler.east();
                secondId = craft.getUniqueId();
            } else {
                return invalid("unexpected or duplicate craft " + craft.getUniqueId() + " deck=" + deck);
            }
        }
        return new RadioView(first, firstId, second, secondId,
            row(level, first, 0, false) + "/" + row(level, second, 1, markerRemoved)
                + "/" + row(level, RadioChecks.W, 2, false));
    }

    private static RadioView invalid(String message) {
        return new RadioView(null, null, null, null, message);
    }

    private static BlockPos findAssembler(Level level, BlockPos center) {
        for (int x = -3; x <= 3; x++) {
            for (int y = -2; y <= 2; y++) {
                var pos = center.offset(x, y, 0);
                if (level.getBlockState(pos).is(SimBlocks.PHYSICS_ASSEMBLER.get())) return pos;
            }
        }
        return null;
    }

    private static String row(Level level, BlockPos pos, int index, boolean removed) {
        var original = RadioChecks.ROWS.get(index);
        boolean assembled = !pos.equals(original);
        boolean active = assembled && !removed;
        if (removed && !assembled) return "removing the marker dismantled the craft";
        if (index < 2) {
            var marker = level.getBlockState(pos);
            var type = index == 0 ? FieldworkContent.BRASS_ISOLATOR.get() : FieldworkContent.ISOLATOR.get();
            if (removed && !marker.isAir()) return "marker not removed";
            if (!removed) {
                if (!marker.is(type)) return "wrong marker: " + marker;
                if (marker.getValue(IsolatorBlock.ACTIVE) != active) return "wrong ACTIVE: " + marker;
                var entity = level.getBlockEntity(pos);
                if (index == 0 ? !(entity instanceof BrassIsolatorBlockEntity) : !(entity instanceof IsolatorBlockEntity)) {
                    return "wrong marker block entity: " + entity;
                }
            }
            if (!level.getBlockState(pos.west()).is(SimBlocks.PHYSICS_ASSEMBLER.get())) return "assembler missing";
        }
        for (int x = -3; x <= 2; x++) {
            var deck = pos.offset(x, -1, 0);
            if (!level.getBlockState(deck).is(RadioChecks.DECK.get(index))) return "missing deck at " + deck;
            var old = original.offset(x, 0, 0);
            if (assembled && (!level.getBlockState(old).isAir() || !level.getBlockState(old.below()).isAir())) {
                return "old world copy at " + old;
            }
        }
        var rx = level.getBlockState(pos.east());
        var tx = level.getBlockState(pos.west(2));
        var lamp = level.getBlockState(pos.east(2));
        var lever = level.getBlockState(pos.west(3));
        if (!rx.is(AllBlocks.REDSTONE_LINK.get()) || !rx.getValue(RedstoneLinkBlock.RECEIVER)) return "RX " + rx;
        if (!tx.is(AllBlocks.REDSTONE_LINK.get()) || tx.getValue(RedstoneLinkBlock.RECEIVER)) return "TX " + tx;
        if (!lamp.is(Blocks.REDSTONE_LAMP) || !lever.is(Blocks.LEVER)) return "lamp/lever " + lamp + lever;
        if (!(level.getBlockEntity(pos.east()) instanceof RedstoneLinkBlockEntity receiver)
            || !(level.getBlockEntity(pos.west(2)) instanceof RedstoneLinkBlockEntity)) {
            return "link block entity missing";
        }
        boolean on = lamp.getValue(RedstoneLampBlock.LIT);
        if (level instanceof ServerLevel && receiver.getReceivedSignal() != (on ? 15 : 0)) {
            return "receiver=" + receiver.getReceivedSignal() + " " + lamp;
        }
        return (active ? "1" : "0") + (on ? "1" : "0") + (lever.getValue(LeverBlock.POWERED) ? "1" : "0");
    }
}
