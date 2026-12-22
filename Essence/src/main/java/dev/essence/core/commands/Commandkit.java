package dev.essence.core.commands;

import dev.essence.core.ChargeException;
import dev.essence.core.CommandSource;
import dev.essence.core.Kit;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public class Commandkit extends EssenceCommand {
    public Commandkit() {
        super("kit");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            final String kitList = ess.getKits().listKits(ess, user);
            user.sendTl(kitList.length() > 0 ? "kits" : "noKits", AdventureUtil.parsed(kitList));
            throw new NoChargeException();
        } else if (args.length > 1) {
            if (!user.isAuthorized("essence.kit.others")) {
                throw new TranslatableException("noPerm", "essence.kit.others");
            }
            giveKits(getPlayer(server, user, args, 1), user, StringUtil.sanitizeString(args[0].toLowerCase(Locale.ENGLISH)).trim());
        } else {
            giveKits(user, user, StringUtil.sanitizeString(args[0].toLowerCase(Locale.ENGLISH)).trim());
        }
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            final String kitList = ess.getKits().listKits(ess, null);
            sender.sendTl(kitList.length() > 0 ? "kits" : "noKits", AdventureUtil.parsed(kitList));
            throw new NoChargeException();
        } else {
            final User userTo = getPlayer(server, args, 1, true, false);

            for (final String kitName : args[0].toLowerCase(Locale.ENGLISH).split(",")) {
                // The player path stays quiet when the claim event cancels a kit, so the console path
                // must not tell either side that a kit arrived that never did; the console itself has no other
                // signal, so it is told that nothing was given.
                if (!new Kit(kitName, ess).expandItems(userTo)) {
                    sender.sendTl("kitGiveCancelled", kitName, userTo.getDisplayName());
                    continue;
                }

                sender.sendTl("kitGiveTo", kitName, userTo.getDisplayName());
                userTo.sendTl("kitReceive", kitName);
            }
        }
    }

    private void giveKits(final User userTo, final User userFrom, final String kitNames) throws Exception {
        if (kitNames.isEmpty()) {
            throw new TranslatableException("kitNotFound");
        }

        final List<Kit> kits = new ArrayList<>();

        for (final String kitName : kitNames.split(",")) {
            if (kitName.isEmpty()) {
                throw new TranslatableException("kitNotFound");
            }

            final Kit kit = new Kit(kitName, ess);
            kit.checkPerms(userFrom);
            try {
                kit.checkDelay(userTo);
                kit.checkAffordable(userTo);
            } catch (final ChargeException refused) {
                // The charge is the receiver's, so the receiver is the party this refusal is a fact about; the player
                // who typed the command only needs to know that nothing was given and whose balance refused it. Left
                // to escape, the ChargeException answered the sender with a bare "not enough money" about their own
                // balance, and the player who actually could not pay heard nothing at all.
                userTo.sendTl("kitReceiveUnaffordable", kit.getName());
                if (!userFrom.equals(userTo)) {
                    userFrom.sendTl("kitGiveUnaffordable", kit.getName(), userTo.getDisplayName());
                }
                throw new NoChargeException();
            } catch (final NoChargeException refused) {
                // The receiver reads their own cooldown line; the giver who typed the command read nothing at all,
                // because NoChargeException is the command's "nothing to say" signal.
                if (!userFrom.equals(userTo)) {
                    userFrom.sendTl("kitGiveRefused", kit.getName(), userTo.getDisplayName());
                }
                throw refused;
            }
            kits.add(kit);
        }

        for (final Kit kit : kits) {
            try {

                kit.checkDelay(userTo);
                kit.checkAffordable(userTo);
                if (!kit.expandItems(userTo))
                    continue;
                try {
                    // The charge comes last on purpose. Items cannot be taken back out of an inventory once they are
                    // in it, so delivering first means a refused charge can still follow a delivered kit; the stamp
                    // between the two is what keeps that window from being repeatable, because the next claim by this
                    // player has to wait out the delay. Charging first would take the money and then have nothing to
                    // give back when the delivery fails.
                    kit.setTime(userTo);
                } catch (final IllegalStateException refused) {
                    // The items are already in the player's inventory, so the claim cannot be undone: say the use
                    // could not be recorded and charge anyway, because a kit that is free whenever the file refuses
                    // would turn a disk fault into money.
                    ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
                    userFrom.sendTl("errorWithMessage", refused.getMessage());
                }
                kit.chargeUser(userTo);
                MetricsAccess.increment(ess, MetricsCatalog.KEY_KITS_CLAIMED);

                if (!userFrom.equals(userTo)) {
                    userFrom.sendTl("kitGiveTo", kit.getName(), userTo.getDisplayName());
                }

                userTo.sendTl("kitReceive", kit.getName());

            } catch (final NoChargeException ex) {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().log(Level.INFO, "Soft kit error, abort spawning " + kit.getName(), ex);
                }
            } catch (final Exception ex) {
                ess.showError(userFrom.getSource(), ex, "\\ kit: " + kit.getName());
            }
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            // TODO: Move all of this to its own method
            for (final String kitName : ess.getKits().getKitKeys()) {
                if (!user.isAuthorized("essence.kits." + kitName)) { // Only check perm, not time or money
                    continue;
                }
                options.add(kitName);
            }
            return options;
        } else if (args.length == 2 && user.isAuthorized("essence.kit.others")) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return new ArrayList<>(ess.getKits().getKitKeys()); // TODO: Move this to its own method
        } else if (args.length == 2) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
