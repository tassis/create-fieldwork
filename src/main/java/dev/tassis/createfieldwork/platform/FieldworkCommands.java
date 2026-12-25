package dev.tassis.createfieldwork.platform;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class FieldworkCommands {
    private FieldworkCommands() {}

    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("fieldwork").requires(source -> source.hasPermission(2))
            .then(Commands.literal("status").executes(context -> {
                var state = FieldworkStateAccess.get(context.getSource().getServer());
                var membership = state.membership();
                context.getSource().sendSuccess(() -> Component.literal("Fieldwork membership: "
                    + membership.entryCount() + " entries, begun=" + membership.begun()
                    + ", visual backlog=" + state.visuals().pendingCount()), false);
                return 1;
            })));
    }
}