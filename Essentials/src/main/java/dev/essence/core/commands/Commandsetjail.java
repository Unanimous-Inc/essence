package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.core.utils.StringUtil;
import org.bukkit.Server;

public class Commandsetjail extends EssentialsCommand {
    public Commandsetjail() {
        super("setjail");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        ess.getJails().setJail(args[0], user.getLocation());
        user.sendTl("jailSet", StringUtil.sanitizeString(args[0]));
    }
}
