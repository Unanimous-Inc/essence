package dev.essence.core.xmpp;

import dev.essence.core.User;
import dev.essence.core.commands.EssentialsCommand;
import dev.essence.core.commands.NotEnoughArgumentsException;
import org.bukkit.Server;

public class Commandsetxmpp extends EssentialsCommand {
    public Commandsetxmpp() {
        super("setxmpp");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws NotEnoughArgumentsException {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        EssentialsXMPP.getInstance().setAddress(user.getBase(), args[0]);
        user.sendMessage("XMPP address set to " + args[0]);
    }
}
