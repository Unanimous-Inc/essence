package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.HomeModifyEvent;
import org.bukkit.Bukkit;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public class Commanddelhome extends EssenceCommand {
    public Commanddelhome() {
        super("delhome");
    }

    private void deleteHome(CommandSource sender, User user, String home) throws Exception {
        final HomeModifyEvent event = new HomeModifyEvent(sender.getUser(), user, home, user.getHome(home), false);
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().info("HomeModifyEvent canceled for /delhome execution by " + sender.getDisplayName());
            }
            // Another plugin refused the deletion. deleteHome is a success claim, and the store's own refusals on this
            // path both answer, so silence here left the player believing a home was gone that is still claimable.
            sender.sendTl("cancelledByAPlugin");
            return;
        }

        try {
            user.delHome(home);
        } catch (final TranslatableException absent) {
            // A name that matches no home is the store's own refusal and already carries the answer.
            sender.sendTl(absent.getTlKey(), absent.getArgs());
            return;
        } catch (final IllegalStateException refused) {
            // The file refused the removal and UserData#delHome put the home back, so the home is still in the
            // player's data and still claimable: answering invalidHome told them a home was gone that is still there.
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            sender.sendTl("errorWithMessage", refused.getMessage());
            return;
        }
        sender.sendTl("deleteHome", home);
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        User user = ess.getUser(sender.getPlayer());
        final String name;
        final String[] expandedArg;

        //Allowing both formats /sethome khobbits house | /sethome khobbits:house
        final String[] nameParts = args[0].split(":");
        if (nameParts[0].length() != args[0].length()) {
            expandedArg = nameParts;
        } else {
            expandedArg = args;
        }

        boolean namedPlayer = false;
        if (expandedArg.length > 1 && (user == null || user.isAuthorized("essence.delhome.others"))) {
            user = getPlayer(server, expandedArg, 0, true, true);
            name = expandedArg[1].toLowerCase(Locale.ENGLISH);
            namedPlayer = true;
        } else if (user == null) {
            throw new NotEnoughArgumentsException();
        } else {
            name = expandedArg[0].toLowerCase(Locale.ENGLISH);
        }

        switch (name) {
            case "bed":
                throw new TranslatableException("invalidHomeName");
            case "*":
                final List<String> homes = user.getHomes();
                if (namedPlayer && !confirmed(args)) {
                    // /delhome <player> * is one typo away from /delhome <player> <home> and one tab
                    // completion away from every home that player has, so it asks first and names the count.
                    throw new TranslatableException("delHomeWildcardConfirm", homes.size(), user.getName());
                }
                for (String home : homes) {
                    deleteHome(sender, user, home);
                }
                break;
            default:
                deleteHome(sender, user, name);
                break;
        }
    }

    /** Whether the invocation ended in {@code confirm}, the word the wildcard form asks for. */
    private static boolean confirmed(final String[] args) {
        return args.length > 1 && "confirm".equalsIgnoreCase(args[args.length - 1]);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final IUser user = sender.getUser();
        final boolean canDelOthers = sender.isAuthorized("essence.delhome.others");
        if (args.length == 1) {
            final List<String> homes = user == null ? new ArrayList<>() : user.getHomes();
            if (canDelOthers) {
                final int sepIndex = args[0].indexOf(':');
                if (sepIndex < 0) {
                    getPlayers(sender).forEach(player -> homes.add(player + ":"));
                } else {
                    final String namePart = args[0].substring(0, sepIndex);
                    final User otherUser;
                    try {
                        otherUser = getPlayer(server, new String[] {namePart}, 0, true, true);
                    } catch (final Exception ex) {
                        return homes;
                    }
                    otherUser.getHomes().forEach(home -> homes.add(namePart + ":" + home));
                    homes.add(namePart + ":" + "*");
                }
            }
            return homes;
        } else {
            return Collections.emptyList();
        }
    }
}
