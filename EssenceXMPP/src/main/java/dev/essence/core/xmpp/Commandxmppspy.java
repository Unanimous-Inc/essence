package dev.essence.core.xmpp;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceLoopCommand;
import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandxmppspy extends EssenceLoopCommand {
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
            final Boolean stored = EssenceXMPP.getInstance().toggleSpyAndConfirm(user.getBase());
            if (stored == null) {
                // Operator-facing, like the line below: this command reports to whoever runs it, so it answers the
                // sender rather than going through a message key.
                sender.sendMessage("XMPP Spy for " + user.getDisplayName() + " was not saved, so it is unchanged."
                        + " Check the server console for the file error.");
            } else {
                sender.sendMessage("XMPP Spy " + (stored.booleanValue() ? "enabled" : "disabled") + " for "
                        + user.getDisplayName());
            }
        } catch (final Exception ex) {
            sender.sendMessage("Error: " + ex.getMessage());
        }
    }
}
