package dev.tassis.createfieldwork.wireless.refresh;

import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity;
import dev.simulated_team.simulated.content.blocks.redstone.AbstractLinkedReceiverBlockEntity;
import dev.tassis.createfieldwork.isolator.state.MarkerPosition;
import dev.tassis.createfieldwork.wireless.scope.ScopeResolver;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** One Create network receiver pass; Simulated discovery is reported to the owner. */
final class CreateReceiverRefreshPass {
    void run(ServerLevel level, RefreshScope.Selection selection,
             WirelessRefresh owner, Set<MarkerPosition> movedReceivers) {
        Set<IRedstoneLinkable> endpoints = Collections.newSetFromMap(new IdentityHashMap<>());
        var networks = Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level);
        if (selection.all()) {
            for (var bucket : new ArrayList<>(networks.values())) {
                endpoints.addAll(new ArrayList<>(bucket));
            }
        } else {
            for (var key : selection.frequencies()) {
                var bucket = networks.get(key);
                if (bucket != null) {
                    endpoints.addAll(new ArrayList<>(bucket));
                }
            }
        }

        // Receive NBT is restored before the first native addToNetwork. Use
        // the actual new BE as an anchor without registering or ticking it.
        for (var entry : movedReceivers) {
            if (entry.dimension().equals(level.dimension()) && level.hasChunkAt(entry.pos())
                && level.getBlockEntity(entry.pos()) instanceof RedstoneLinkBlockEntity link) {
                var behaviour = link.getBehaviour(LinkBehaviour.TYPE);
                if (behaviour != null) endpoints.add(behaviour);
            }
        }
        for (var endpoint : endpoints) {
            if (!endpoint.isAlive()) {
                continue;
            }
            if (endpoint.isListening()) {
                var key = endpoint.getNetworkKey();
                if (key == null) {
                    // Updating by a missing key would create a new null-key bucket.
                    if (selection.unrestrictedUnknown() || selection.acceptsUnknown(ScopeResolver.endpoint(level, endpoint))) {
                        endpoint.setReceivedStrength(0);
                    }
                } else if (selection.includes(key)
                    && (!selection.filtered(key)
                    || selection.accepts(key, ScopeResolver.endpoint(level, endpoint)))) {
                    owner.invoke(
                        endpoint,
                        () -> Create.REDSTONE_LINK_NETWORK_HANDLER.updateNetworkOf(level, endpoint)
                    );
                }
            }
            if (endpoint instanceof LinkBehaviour behaviour
                && behaviour.blockEntity instanceof AbstractLinkedReceiverBlockEntity simulated) {
                owner.remember(simulated);
            }
        }
    }
}
