package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Jails;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

public class Commanddeljail extends EssenceCommand {
    public Commanddeljail() {
        super("deljail");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        final String jail = Jails.canonicalName(args[0]);
        final boolean removed;
        try {
            removed = ((Jails) ess.getJails()).removeJailIfPresent(jail);
        } catch (final Exception refused) {
            // The store keeps the cell it could not take out of jail.yml, so this jail still exists. An admin told
            // "Jail cell has been removed" would stop looking and find the cell still there after a restart.
            ess.getLogger().log(Level.WARNING, "Could not remove jail '" + jail + "' from jail.yml, so it still exists: "
                    + refused.getMessage(), refused);
            throw new TranslatableException(refused, "jailDeleteFailed", StringUtil.sanitizeString(jail));
        }
        if (!removed) {
            throw new TranslatableException("jailNotExist");
        }

        sender.sendTl("deleteJail", StringUtil.sanitizeString(jail));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            try {
                return new ArrayList<>(ess.getJails().getList());
            } catch (final Exception e) {
                return Collections.emptyList();
            }
        } else {
            return Collections.emptyList();
        }
    }
}
