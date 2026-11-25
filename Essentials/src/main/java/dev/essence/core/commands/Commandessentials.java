package dev.essence.core.commands;

import dev.essence.core.commands.essentials.CleanupCommand;
import dev.essence.core.commands.essentials.CommandMapCommand;
import dev.essence.core.commands.essentials.DebugCommand;
import dev.essence.core.commands.essentials.DumpCommand;
import dev.essence.core.commands.essentials.HomesCommand;
import dev.essence.core.commands.essentials.ItemTestCommand;
import dev.essence.core.commands.essentials.MooCommand;
import dev.essence.core.commands.essentials.NyanCommand;
import dev.essence.core.commands.essentials.ReloadCommand;
import dev.essence.core.commands.essentials.UsermapCommand;
import dev.essence.core.commands.essentials.VersionCommand;

// This command has 4 undocumented behaviours #EasterEgg
public class Commandessentials extends EssentialsTreeCommand {
    public Commandessentials() {
        super("essentials");
        registerNode(new VersionCommand());
        registerNode(new DebugCommand());
        registerNode(new CommandMapCommand());
        registerNode(new DumpCommand());
        registerNode(new ReloadCommand());
        registerNode(new CleanupCommand());
        registerNode(new HomesCommand());
        registerNode(new UsermapCommand());
        registerNode(new ItemTestCommand());
        registerNode(new NyanCommand());
        registerNode(new MooCommand());
    }
}
