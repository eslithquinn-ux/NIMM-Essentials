package dev.nimm.essentials;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

@Mod("nimm_essentials")
public final class NimmEssentials {
    public NimmEssentials() {
        NeoForge.EVENT_BUS.addListener(this::registerCommands);
    }

    private void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("nimmessentials")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("version").executes(context -> {
                context.getSource().sendSuccess(
                    () -> Component.literal("Nimm Essentials 0.1.0-alpha"), false);
                return 1;
            })));
    }
}
