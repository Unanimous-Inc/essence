package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.User;
import dev.essence.core.Warnings;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

/** Issues, lists and clears persistent player warnings. */
public class Commandwarn extends EssenceCommand {

    public Commandwarn() {
        super("warn");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final String first = args[0].toLowerCase(Locale.ENGLISH);
        if ("list".equals(first) || "clear".equals(first)) {
            runListOrClear(server, sender, args, first);
            return;
        }

        User user;
        try {
            user = getPlayer(server, args, 0, true, true);
        } catch (final PlayerNotFoundException e) {
            user = ess.getUser(new OfflinePlayerStub(args[0], ess.getServer()));
        }
        if (sender.isPlayer() && user.isAuthorized("essence.warn.exempt")) {
            throw new TranslatableException("warnExempt");
        }

        final String reason = args.length > 1 ? getFinalArg(args, 1) : tlLiteral("defaultWarnReason");
        final String issuer = sender.isPlayer() ? sender.getPlayer().getDisplayName() : dev.essence.core.Console.NAME;
        final Warnings warnings = ((Essence) ess).getWarnings();
        try {
            warnings.add(user.getName(), issuer, reason);
        } catch (final IllegalStateException refused) {
            // warn.yml refused the record, so nothing was issued: telling the sender "warned" would leave an
            // operator believing in a warning that a restart silently drops.
            ess.getLogger().log(Level.WARNING, "Could not write the warning on " + user.getName()
                    + " to warn.yml, so it was not recorded: " + refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }

        sender.sendTl("warnedPlayer", user.getDisplayName(), reason);
        if (user.getBase().isOnline()) {
            user.sendTl("warned", issuer, reason);
        }
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(
                tlLiteral("warnNotify", issuer, user.getName(), reason)));
        ess.broadcastTl(null, "essence.warn.notify", "warnNotify", new Object[]{issuer, user.getName(), reason});
    }

    private void runListOrClear(final Server server, final CommandSource sender, final String[] args, final String action) throws Exception {
        if (!sender.isAuthorized("essence.warn." + action)) {
            sender.sendTl("warnNoPermission", "essence.warn." + action);
            return;
        }
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        User user;
        try {
            user = getPlayer(server, args, 1, true, true);
        } catch (final PlayerNotFoundException e) {
            // A name the plugin does not know is not an account: the stub answered "no warnings" about somebody the
            // server has never had, which is a different sentence from "that is not a player here". /mute and /unban
            // refuse this class the same way.
            if (!ess.getServer().getOfflinePlayer(args[1]).hasPlayedBefore()) {
                throw new TranslatableException("playerNeverOnServer", args[1]);
            }
            user = ess.getUser(new OfflinePlayerStub(args[1], ess.getServer()));
        }

        final Warnings warnings = ((Essence) ess).getWarnings();
        if ("clear".equals(action)) {
            final int removed;
            try {
                removed = warnings.clear(user.getName());
            } catch (final IllegalStateException refused) {
                // warn.yml refused the removal, so the warnings are still held: reporting them cleared would
                // have the operator stop looking for records that are still there.
                ess.getLogger().log(Level.WARNING, "Could not clear the warnings on " + user.getName()
                        + " from warn.yml, so they are still held: " + refused.getMessage(), refused);
                throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
            }
            if (removed == 0) {
                sender.sendTl("warningsNone", user.getDisplayName());
                return;
            }
            sender.sendTl("warningsCleared", user.getDisplayName(), removed);
            return;
        }

        final List<Warnings.Warning> entries = warnings.get(user.getName());
        if (entries.isEmpty()) {
            sender.sendTl("warningsNone", user.getDisplayName());
            return;
        }
        sender.sendTl("warningsList", user.getDisplayName(), entries.size());
        for (final Warnings.Warning warning : entries) {
            sender.sendTl("warningsEntry", DateUtil.formatDateDiff(warning.getTime()), warning.getReason(), warning.getIssuer());
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new java.util.ArrayList<>(getPlayers(sender));
            if (sender.isAuthorized("essence.warn.list")) {
                options.add("list");
            }
            if (sender.isAuthorized("essence.warn.clear")) {
                options.add("clear");
            }
            return options;
        }
        if (args.length == 2 && ("list".equalsIgnoreCase(args[0]) || "clear".equalsIgnoreCase(args[0]))) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
