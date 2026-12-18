package dev.essence.core.commands;

import dev.essence.core.Jails;
import dev.essence.core.User;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandsetjail extends EssenceCommand {
    public Commandsetjail() {
        super("setjail");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        final String jail = Jails.canonicalName(args[0]);
        try {
            ess.getJails().setJail(jail, user.getLocation());
        } catch (final Exception refused) {
            // The store keeps nothing it could not write, so this jail does not exist. An admin who is told "Jail
            // cell has been set" and finds nothing there after a restart has no way to know the write was refused.
            ess.getLogger().log(Level.WARNING, "Could not write jail '" + jail + "' to jail.yml, so it was not created: "
                    + refused.getMessage(), refused);
            throw new TranslatableException(refused, "jailSetFailed", StringUtil.sanitizeString(jail));
        }
        user.sendTl("jailSet", StringUtil.sanitizeString(jail));
    }
}
