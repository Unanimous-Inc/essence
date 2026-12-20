package dev.essence.core.xmpp;

import dev.essence.core.User;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.commands.NotEnoughArgumentsException;
import org.bukkit.Server;

public class Commandsetxmpp extends EssenceCommand {
    public Commandsetxmpp() {
        super("setxmpp");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws NotEnoughArgumentsException {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        if (EssenceXMPP.getInstance().linkAddress(user.getBase(), args[0])) {
            user.sendMessage("XMPP address set to " + args[0]);
        } else {
            // The store answered nothing to serve: the file refused the write, so saying "set" would be a link the
            // player believes in and the server does not have.
            user.sendMessage("Your XMPP address was not saved, so it is not set. Check the server console for the file"
                    + " error.");
        }
    }
}
