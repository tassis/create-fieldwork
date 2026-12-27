package dev.tassis.createfieldwork.wireless.scope;

import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.controller.routing.ControllerEndpoint;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Constant-time endpoint ownership lookups; never reconstructs a craft. Since
 * R1 the verified-membership cache is the sole authority (design §§5, 10):
 * an un-begun state, an unknown craft or a lost container handle answers
 * PENDING (deny-when-unknown, N1). No barriers, candidate views or eager
 * registry fallback remain.
 */
public final class ScopeResolver {
    private ScopeResolver() {}

    public static Scope at(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return Scope.PENDING;
        var craft = Sable.HELPER.getContaining(level, pos);
        if (craft == null) {
            var container = SubLevelContainer.getContainer(level);
            return container == null || container.inBounds(pos) ? Scope.PENDING : Scope.WORLD;
        }
        if (craft.isRemoved()) return Scope.PENDING;
        return craft(level, IsolationRuntime.key(craft));
    }

    public static Scope craft(ServerLevel level, CraftKey key) {
        if (level == null || key == null || !key.dimension().equals(level.dimension())) return Scope.PENDING;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return Scope.PENDING;
        var owner = container.getSubLevel(key.id());
        if (owner == null || owner.isRemoved()) return Scope.PENDING;
        var state = FieldworkStateAccess.get(level.getServer());
        if (!state.membership().begun()) return Scope.PENDING;
        return state.membership().answer(key);
    }

    public static Scope endpoint(ServerLevel level, IRedstoneLinkable endpoint) {
        if (level == null || endpoint == null) return Scope.PENDING;
        if (endpoint instanceof ControllerEndpoint tagged)
            return FieldworkStateAccess.get(level.getServer()).controllers().scope(level, tagged);
        // An external endpoint can lose its key while still in the old bucket.
        // Native LinkBehaviour always constructs a fresh Couple on each read.
        if (!(endpoint instanceof LinkBehaviour) && endpoint.getNetworkKey() == null) return Scope.PENDING;
        return at(level, endpoint.getLocation());
    }

    public static boolean located(IRedstoneLinkable a, IRedstoneLinkable b) {
        return a != null && b != null && a.getLocation() != null && b.getLocation() != null;
    }

    public static boolean pair(ServerLevel level, IRedstoneLinkable a, IRedstoneLinkable b) {
        return PairPolicy.allows(endpoint(level, a), endpoint(level, b));
    }

    public static boolean direct(ServerLevel level, IRedstoneLinkable source, BlockPos receiver) {
        Scope from = endpoint(level, source), to = at(level, receiver);
        boolean restricted = from != Scope.WORLD || to != Scope.WORLD;
        return PairPolicy.allows(from, to) && (!restricted || source.isAlive());
    }
}
