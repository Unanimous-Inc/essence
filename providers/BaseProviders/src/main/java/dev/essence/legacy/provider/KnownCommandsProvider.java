package dev.essence.legacy.provider;

import org.bukkit.command.Command;

import java.util.Map;

public interface KnownCommandsProvider extends Provider {
    Map<String, Command> getKnownCommands();
}
