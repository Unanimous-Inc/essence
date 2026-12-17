package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Commandkitreset extends EssenceCommand {
    public Commandkitreset() {
        super("kitreset");
    }

    @Override
    protected void run(Server server, User user, String commandLabel, String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final String kitName = normalizeKitName(args[0]);
        if (ess.getKits().getKit(kitName) == null) {
            throw new TranslatableException("kitNotFound");
        }

        User target = user;
        if (args.length > 1) {
            if (!user.isAuthorized("essence.kitreset.others")) {
                throw new TranslatableException("noPerm", "essence.kitreset.others");
            }
            target = getPlayer(server, user, args, 1);
        }

        target.setKitTimestamp(kitName, 0);
        if (user.equals(target)) {
            user.sendTl("kitReset", kitName);
        } else {
            user.sendTl("kitResetOther", kitName, target.getDisplayName());
        }
    }

    @Override
    protected void run(Server server, CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final String kitName = normalizeKitName(args[0]);
        if (ess.getKits().getKit(kitName) == null) {
            throw new TranslatableException("kitNotFound");
        }

        final User target = getPlayer(server, sender, args, 1);
        target.setKitTimestamp(kitName, 0);
        sender.sendTl("kitResetOther", kitName, target.getDisplayName());
    }

    /**
     * Kit keys are stored lowercased ({@code Kits.parseKit}) and {@code Kits.getKit} does not fold case, so the
     * argument has to be normalised exactly as {@code /kit} does it before the lookup. The same name is used for the
     * timestamp write, otherwise a reset would look up the right kit and clear a different key.
     */
    private static String normalizeKitName(final String argument) {
        return StringUtil.sanitizeString(argument.toLowerCase(Locale.ENGLISH)).trim();
    }

    @Override
    protected List<String> getTabCompleteOptions(Server server, CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            return new ArrayList<>(ess.getKits().getKitKeys());
        } else if (args.length == 2 && sender.isAuthorized("essence.kitreset.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
