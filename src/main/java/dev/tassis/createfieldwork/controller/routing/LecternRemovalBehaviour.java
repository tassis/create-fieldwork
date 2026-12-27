package dev.tassis.createfieldwork.controller.routing;

import com.simibubi.create.content.redstone.link.controller.LecternControllerBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BehaviourType;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import net.minecraft.server.level.ServerLevel;

/** Create unloads behaviours after marking the block entity removed, including on chunk unload. */
final class LecternRemovalBehaviour extends BlockEntityBehaviour {
    private static final BehaviourType<LecternRemovalBehaviour> TYPE =
        new BehaviourType<>("create_fieldwork:lectern_removal");

    private LecternRemovalBehaviour(LecternControllerBlockEntity lectern) {
        super(lectern);
    }

    static void observe(LecternControllerBlockEntity lectern) {
        // A packet can arrive before the first tick initializes the lectern.
        if (!lectern.isRemoved() && lectern.getBehaviour(TYPE) == null) {
            lectern.attachBehaviourLate(new LecternRemovalBehaviour(lectern));
        }
    }

    @Override
    public BehaviourType<?> getType() {
        return TYPE;
    }

    @Override
    public void unload() {
        if (blockEntity.isRemoved() && getWorld() instanceof ServerLevel level && level.getServer().isSameThread()) {
            FieldworkStateAccess.get(level.getServer()).controllers().reconcileLectern(level.dimension(), getPos());
        }
    }
}
