package dev.tassis.createfieldwork.pondersmoke;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;

/** Check the client's actual world after native disassembly, without clicking or resending blocks. */
final class DisassemblyChecks {
    private static final BlockPos TARGET = new BlockPos(9, 120, 4);
    private static boolean started;
    private static volatile boolean returned;
    private static volatile Throwable failure;
    private static int clientTicks;
    private int age;
    private ServerSubLevel craft;

    static boolean observe(Minecraft mc) {
        if (!started) {
            started = true;
            NeoForge.EVENT_BUS.addListener(new DisassemblyChecks()::tick);
        }
        if (failure != null) throw new AssertionError("Disassembly fixture failed", failure);
        if (!returned || ++clientTicks < 20) return false;
        checkReturned(mc.level, "client");
        return true;
    }

    private void tick(ServerTickEvent.Pre event) {
        if (returned || failure != null) return;
        ServerLevel level = event.getServer().overworld();
        try {
            if (++age == 1) {
                var floor = List.of(TARGET.below(), TARGET.east().below());
                for (var pos : floor) level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                craft = SubLevelAssemblyHelper.assembleBlocks(level, TARGET, floor, BoundingBox3i.from(floor));
                var center = craft.getPlot().getCenterBlock();
                level.setBlock(center, FieldworkContent.BRASS_ISOLATOR.get().defaultBlockState(), 3);
                level.setBlock(center.east(), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
            } else if (age == 12) {
                var center = craft.getPlot().getCenterBlock();
                if (!level.getBlockState(center).getValue(IsolatorBlock.ACTIVE)
                    || !level.getBlockState(center.east()).getValue(IsolatorBlock.ACTIVE))
                    throw new AssertionError("Expected both isolators active before disassembly");
                SimAssemblyHelper.disassembleSubLevel(level, craft, center, TARGET, Rotation.NONE, true);
            } else if (age == 16) {
                checkReturned(level, "server");
                craft = null;
                returned = true;
            }
        } catch (Throwable error) {
            failure = error;
        }
    }

    private static void checkReturned(Level level, String side) {
        var brass = level.getBlockState(TARGET);
        var ordinary = level.getBlockState(TARGET.east());
        if (!level.getBlockState(TARGET.below()).is(Blocks.STONE)
            || !brass.is(FieldworkContent.BRASS_ISOLATOR.get()) || brass.getValue(IsolatorBlock.ACTIVE)
            || !ordinary.is(FieldworkContent.ISOLATOR.get()) || ordinary.getValue(IsolatorBlock.ACTIVE)) {
            throw new AssertionError(side + " after disassembly: brass=" + brass + ", ordinary=" + ordinary);
        }
    }
}
