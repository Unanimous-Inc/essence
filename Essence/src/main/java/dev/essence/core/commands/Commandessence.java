package dev.essence.core.commands;

import dev.essence.core.commands.essence.CleanupCommand;
import dev.essence.core.commands.essence.CommandMapCommand;
import dev.essence.core.commands.essence.DebugCommand;
import dev.essence.core.commands.essence.DumpCommand;
import dev.essence.core.commands.essence.HomesCommand;
import dev.essence.core.commands.essence.ItemTestCommand;
import dev.essence.core.commands.essence.MenuNode;
import dev.essence.core.commands.essence.MetricsCommand;
import dev.essence.core.commands.essence.MooCommand;
import dev.essence.core.commands.essence.NyanCommand;
import dev.essence.core.commands.essence.ReloadCommand;
import dev.essence.core.commands.essence.UsermapCommand;
import dev.essence.core.commands.essence.VersionCommand;

// This command has 4 undocumented behaviours #EasterEgg
public class Commandessence extends EssenceTreeCommand {
    public Commandessence() {
        super("essence");
        registerNode(new VersionCommand());
        registerNode(new DebugCommand());
        registerNode(new CommandMapCommand());
        registerNode(new DumpCommand());
        registerNode(new ReloadCommand());
        registerNode(new CleanupCommand());
        registerNode(new HomesCommand());
        registerNode(new MenuNode());
        registerNode(new MetricsCommand());
        registerNode(new UsermapCommand());
        registerNode(new ItemTestCommand());
        registerNode(new NyanCommand());
        registerNode(new MooCommand());
    }
}
