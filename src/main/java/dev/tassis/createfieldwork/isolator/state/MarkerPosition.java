package dev.tassis.createfieldwork.isolator.state;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Dimension-qualified block position used by the refresh/visual indexes.
 * R1 replacement for the former coordinator-nested position record.
 */
public record MarkerPosition(ResourceKey<Level> dimension, BlockPos pos) {
    public MarkerPosition { pos = pos.immutable(); }
}