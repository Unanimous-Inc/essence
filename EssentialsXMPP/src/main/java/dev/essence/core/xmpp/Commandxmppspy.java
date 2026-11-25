package dev.essence.core.xmpp;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.commands.EssentialsLoopCommand;
import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandxmppspy extends EssentialsLoopCommand {
    public Commandxmppspy() {
        super("xmppspy");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws NotEnoughArgumentsException, TranslatableException {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        loopOnlinePlayers(server, sender, false, true, args[0], args);
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) {
        try {
            sender.sendMessage("XMPP Spy " + (EssentialsXMPP.getInstance().toggleSpy(user.getBase()) ? "enabled" : "disabled") + " for " + user.getDisplayName());
        } catch (final Exception ex) {
            sender.sendMessage("Error: " + ex.getMessage());
        }
    }
}
