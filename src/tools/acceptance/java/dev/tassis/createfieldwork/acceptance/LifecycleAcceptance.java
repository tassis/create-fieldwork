package dev.tassis.createfieldwork.acceptance;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import dev.tassis.createfieldwork.isolator.ordinary.IsolatorBlock;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.VerifiedMembership;
import dev.tassis.createfieldwork.platform.registry.FieldworkContent;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Normal lifecycle APIs and a real observer exception, without a research registry or behavior mixin. */
final class LifecycleAcceptance {
    private final ServerLevel level;
    private final BiConsumer<String, Boolean> check;
    LifecycleAcceptance(ServerLevel level, BiConsumer<String, Boolean> check) { this.level = level; this.check = check; }

    void run() {
        var state = FieldworkStateAccess.get(level.getServer());
        var container = SubLevelContainer.getContainer(level);
        BlockPos origin = new BlockPos(192, 120, 0);
        var pose = new Pose3d();
        pose.position().set(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
        boolean[] directFault = {true};
        SubLevel[] interrupted = {null};
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelAdded(SubLevel added) {
                if (directFault[0]) {
                    directFault[0] = false;
                    interrupted[0] = added;
                    throw new IllegalStateException("acceptance direct allocation observer failure");
                }
            }
        });
        try {
            container.allocateNewSubLevel(pose);
            throw new AssertionError("direct observer failure did not propagate");
        }
        catch (IllegalStateException expected) {
            if (!expected.getMessage().equals("acceptance direct allocation observer failure")) throw expected;
        }
        check.accept("direct observer fault exercised", interrupted[0] != null);
        verifyInterrupted(interrupted[0].getUniqueId(), interrupted[0].getPlot().getCenterBlock(), "direct", null);
        var direct = (ServerSubLevel) container.allocateNewSubLevel(pose);
        var directKey = IsolationRuntime.key(direct);
        var directCenter = direct.getPlot().getCenterBlock();
        var directMarker = directCenter.above();
        state.membership().postTick();
        check.accept("empty plot without holders stays pending", ScopeResolver.at(level, directCenter) == Scope.PENDING);
        direct.getPlot().newEmptyChunk(direct.getPlot().getCenterChunk());
        MembershipSettle.settle(state, directKey);
        check.accept("direct allocation settles marker-free WORLD craft",
            state.membership().answer(directKey) == Scope.WORLD);
        // AC4: the same UUID queried in another dimension must never reuse this entry.
        var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        check.accept("acceptance world exposes a second dimension", nether != null);
        if (nether != null) {
            var crossKey = new CraftKey(nether.dimension(), direct.getUniqueId());
            check.accept("cross-dimension query with same UUID stays PENDING",
                state.membership().answer(crossKey) == Scope.PENDING
                    && state.membership().stateOf(crossKey) == VerifiedMembership.State.ABSENT);
            check.accept("cross-dimension query does not disturb the settled entry",
                state.membership().answer(directKey) == Scope.WORLD
                    && state.membership().stateOf(directKey) == VerifiedMembership.State.WORLD);
            var otherContainer = SubLevelContainer.getContainer(nether);
            var twin = (ServerSubLevel) otherContainer.allocateSubLevel(direct.getUniqueId(), 0, 0, pose);
            twin.getPlot().newEmptyChunk(twin.getPlot().getCenterChunk());
            var alternate = twin.getPlot().getCenterBlock();
            nether.setBlock(alternate, Blocks.STONE.defaultBlockState(), 3);
            nether.setBlock(alternate.above(), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
            MembershipSettle.settle(state, crossKey);
            check.accept("same UUID independent PRIVATE and WORLD publications",
                state.membership().answer(crossKey).equals(Scope.privateCraft(crossKey))
                    && state.membership().answer(directKey) == Scope.WORLD);
            nether.removeBlock(alternate.above(), false);
            check.accept("same UUID independent invalidation", state.membership().answer(crossKey) == Scope.PENDING
                && state.membership().answer(directKey) == Scope.WORLD);
            MembershipSettle.settle(state, crossKey);
            check.accept("independent rescan", state.membership().answer(crossKey) == Scope.WORLD);
            otherContainer.removeSubLevel(twin, SubLevelRemovalReason.REMOVED);
            otherContainer.processSubLevelRemovals();
            check.accept("same UUID independent removal", state.membership().stateOf(crossKey) == VerifiedMembership.State.ABSENT
                && state.membership().answer(directKey) == Scope.WORLD);
        }
        level.setBlock(directCenter, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(directMarker, FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        MembershipSettle.settle(state, directKey);
        check.accept("direct allocation accepts later isolator mutation",
            state.membership().answer(directKey).equals(Scope.privateCraft(directKey)));
        level.removeBlock(directMarker, false);
        MembershipSettle.settle(state, directKey);
        check.accept("direct allocation releases after later isolator removal",
            state.membership().answer(directKey) == Scope.WORLD);
        container.removeSubLevel(direct, SubLevelRemovalReason.REMOVED);
        container.processSubLevelRemovals();
        var source = link(origin, false);
        link(origin.offset(6, 0, 0), true);
        var outside = link(origin.offset(10, 0, 0), true);
        var positions = new ArrayList<BlockPos>();
        for (int x = 0; x <= 6; x++) {
            var floor = origin.offset(x, -1, 0);
            level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3); positions.add(floor);
        }
        level.setBlock(origin.offset(1, 0, 0), FieldworkContent.ISOLATOR.get().defaultBlockState(), 3);
        positions.add(origin); positions.add(origin.offset(1, 0, 0)); positions.add(origin.offset(6, 0, 0));
        source.transmit(15);
        var craft = SubLevelAssemblyHelper.assembleBlocks(level, origin, positions, BoundingBox3i.from(positions));
        var stored = craft.getPlot().getCenterBlock();
        source = initialized(stored); source.transmit(15);
        initialized(stored.offset(6, 0, 0)); state.refresh().refresh();
        signal("main lifecycle baseline private denies WORLD", outside, 0);
        var uuid = craft.getUniqueId();
        var holding = container.getHoldingChunkMap();
        holding.moveToUnloaded(craft, new ChunkPos(origin));
        check.accept("normal unload enters actual Sable holding map", holding.getHoldingSubLevel(uuid) != null);
        holding.loadHoldingSubLevel(holding.getHoldingSubLevel(uuid));
        var restored = (ServerSubLevel) container.getSubLevel(uuid);
        MembershipSettle.settle(state, IsolationRuntime.key(craft));
        check.accept("holding load restores same UUID and private membership", restored != null
            && state.membership().answer(IsolationRuntime.key(restored)).equals(Scope.privateCraft(IsolationRuntime.key(restored))));
        initialized(stored).transmit(15); initialized(stored.offset(6, 0, 0)); state.refresh().refresh();
        signal("holding load cannot leak private source", outside, 0);
        var data = SubLevelSerializer.toData(restored, List.of());
        check.accept("duplicate load is rejected by real upstream", SubLevelSerializer.fullyLoad(level, data) == null);

        holding.moveToUnloaded(restored, new ChunkPos(origin));
        var retained = holding.getHoldingSubLevel(uuid);
        boolean[] failOnce = {true};
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelAdded(SubLevel added) {
                if (failOnce[0] && added.getUniqueId().equals(uuid)) {
                    failOnce[0] = false;
                    throw new IllegalStateException("acceptance allocation observer failure");
                }
            }
        });
        try { holding.loadHoldingSubLevel(retained); }
        catch (IllegalStateException expected) {
            if (!expected.getMessage().equals("acceptance allocation observer failure")) throw expected;
        }
        check.accept("real observer fault was exercised", !failOnce[0]);
        verifyInterrupted(uuid, stored, "holding load", outside);
        holding.loadHoldingSubLevel(retained);
        restored = (ServerSubLevel) container.getSubLevel(uuid);
        check.accept("normal retry restores the holding load", restored != null);
        MembershipSettle.settle(state, IsolationRuntime.key(restored));
        check.accept("retry reconstructs actual marker, not remembered count", IsolationRuntime.markers(restored).size() == 1
            && state.membership().answer(IsolationRuntime.key(restored)).equals(Scope.privateCraft(IsolationRuntime.key(restored))));
        initialized(stored).transmit(15); initialized(stored.offset(6, 0, 0));

        for (int i = 0; i < 128; i++) restored.getHeatMapManager().tick();
        int beforeSplit = container.getAllSubLevels().size();
        level.removeBlock(stored.offset(3, -1, 0), false);
        for (int i = 0; i < 512 && container.getAllSubLevels().size() == beforeSplit; i++) restored.getHeatMapManager().tick();
        check.accept("actual heatmap creates split child with main lifecycle hooks", container.getAllSubLevels().size() > beforeSplit);
        for (var child : List.copyOf(container.getAllSubLevels())) {
            var markers = IsolationRuntime.markers(child);
            Scope expected = markers.isEmpty() ? Scope.WORLD : Scope.privateCraft(IsolationRuntime.key(child));
            MembershipSettle.settle(state, IsolationRuntime.key(child));
            check.accept("split child membership matches actual blocks " + child.getUniqueId(), state.membership().answer(IsolationRuntime.key(child)).equals(expected));
        }
        var marked = container.getAllSubLevels().stream().filter(child -> !IsolationRuntime.markers(child).isEmpty()).findFirst().orElseThrow();
        BlockPos target = new BlockPos(256, 120, 0);
        var transform = new SubLevelAssemblyHelper.AssemblyTransform(marked.getPlot().getCenterBlock(), target, 0, Rotation.NONE, level);
        var returnedMarkers = IsolationRuntime.markers(marked).stream().map(transform::apply).toList();
        SimAssemblyHelper.disassembleSubLevel(level, marked, marked.getPlot().getCenterBlock(), target, Rotation.NONE, false);
        for (var marker : returnedMarkers) {
            boolean returned = level.getBlockState(marker).is(FieldworkContent.ISOLATOR.get());
            // Disassembly copies the marker back into the world without firing
            // vanilla block callbacks, so its derived ACTIVE visual is stale.
            // The design normalizes it through the world-side derived-visual
            // re-validation that BE onLoad in the world relies on
            // (verified-membership §6; behavior-contract "Disassembly
            // normalizes returned world blocks to inactive"). Drive that
            // re-validation and confirm the marker is inactive in the world.
            state.visuals().update(level, marker);
            check.accept("disassembled marker returns to WORLD with inactive visual",
                returned && !level.getBlockState(marker).getValue(IsolatorBlock.ACTIVE));
        }
        container.processSubLevelRemovals();
    }

    private void verifyInterrupted(UUID id, BlockPos center, String path, RedstoneLinkBlockEntity outside) {
        var container = SubLevelContainer.getContainer(level);
        var membership = FieldworkStateAccess.get(level.getServer()).membership();
        var key = new CraftKey(level.dimension(), id);
        check.accept(path + " immediately pending", ScopeResolver.at(level, center) == Scope.PENDING);
        for (int i = 0; i < 202; i++) {
            membership.postTick();
            if (ScopeResolver.at(level, center) != Scope.PENDING)
                throw new AssertionError(path + " published at membership tick " + (i + 1));
        }
        check.accept(path + " pending through coverage retry", membership.answer(key) == Scope.PENDING);
        if (outside != null) signal("failed holding load keeps private power off WORLD", outside, 0);
        // Fixture teardown only: release the plot before the next independent load.
        var partial = container.getSubLevel(id);
        if (partial != null) {
            container.removeSubLevel(partial, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
        }
        check.accept(path + " removal clears membership", membership.stateOf(key) == VerifiedMembership.State.ABSENT);
    }

    private RedstoneLinkBlockEntity link(BlockPos pos, boolean receiver) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.REDSTONE_LINK.getDefaultState().setValue(RedstoneLinkBlock.FACING, Direction.UP), 3);
        var entity = initialized(pos);
        if (receiver) { level.setBlock(pos, entity.getBlockState().setValue(RedstoneLinkBlock.RECEIVER, true), 3); entity.tick(); }
        var link = entity.getBehaviour(LinkBehaviour.TYPE);
        link.setFrequency(true, new ItemStack(Items.COPPER_INGOT)); link.setFrequency(false, new ItemStack(Items.IRON_INGOT));
        return entity;
    }
    private RedstoneLinkBlockEntity initialized(BlockPos pos) {
        var entity = (RedstoneLinkBlockEntity) level.getBlockEntity(pos);
        if (entity == null) throw new AssertionError("Missing lifecycle link at " + pos);
        entity.tick(); return entity;
    }
    private void signal(String name, RedstoneLinkBlockEntity receiver, int expected) {
        check.accept(name + " expected=" + expected + " actual=" + receiver.getReceivedSignal(), receiver.getReceivedSignal() == expected);
    }
}
