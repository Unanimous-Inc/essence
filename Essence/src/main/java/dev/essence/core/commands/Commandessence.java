package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.essence.CleanupCommand;
import dev.essence.core.commands.essence.CommandMapCommand;
import dev.essence.core.commands.essence.DebugCommand;
import dev.essence.core.commands.essence.DoctorCommand;
import dev.essence.core.commands.essence.DumpCommand;
import dev.essence.core.commands.essence.HomesCommand;
import dev.essence.core.commands.essence.ItemTestCommand;
import dev.essence.core.commands.essence.MenuNode;
import dev.essence.core.commands.essence.MetricsCommand;
import dev.essence.core.commands.essence.MigrateCommand;
import dev.essence.core.commands.essence.MooCommand;
import dev.essence.core.commands.essence.NyanCommand;
import dev.essence.core.commands.essence.ReloadCommand;
import dev.essence.core.commands.essence.ResetDataCommand;
import dev.essence.core.commands.essence.UsermapCommand;
import dev.essence.core.commands.essence.VersionCommand;
import org.bukkit.Server;

// This command has 4 undocumented behaviours #EasterEgg
public class Commandessence extends EssenceTreeCommand {
    /** The alias {@code /menu} reaches this command under: the name of the one node it stands for. */
    private static final String MENU_LABEL = "menu";

    public Commandessence() {
        super("essence");
        registerNode(new VersionCommand());
        registerNode(new DebugCommand());
        registerNode(new CommandMapCommand());
        registerNode(new DumpCommand());
        registerNode(new DoctorCommand());
        registerNode(new ReloadCommand());
        registerNode(new CleanupCommand());
        registerNode(new ResetDataCommand());
        registerNode(new HomesCommand());
        registerNode(new MenuNode());
        registerNode(new MetricsCommand());
        registerNode(new MigrateCommand());
        registerNode(new UsermapCommand());
        registerNode(new ItemTestCommand());
        registerNode(new NyanCommand());
        registerNode(new MooCommand());
    }

    /**
     * {@code /menu} is the alias for this command's {@code menu} node, so a bare {@code /menu} is that node with no
     * arguments and anything typed after it is refused by this command's own usage line rather than being read as a
     * node name. Every other label reaches the tree unchanged.
     */
    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args)
            throws Exception {
        if (!MENU_LABEL.equalsIgnoreCase(commandLabel)) {
            super.run(server, sender, commandLabel, args);
            return;
        }
        if (args.length > 0) {
            throw new NotEnoughArgumentsException();
        }
        super.run(server, sender, commandLabel, new String[]{MENU_LABEL});
    }
}
