package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.utils.LocationUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.HomeModifyEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class Commandsethome extends EssenceCommand {
    public Commandsethome() {
        super("sethome");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, String[] args) throws Exception {
        User usersHome = user;
        String name = "home";

        if (args.length > 0) {
            //Allowing both formats /sethome khobbits house | /sethome khobbits:house
            final String[] nameParts = args[0].split(":");
            if (nameParts[0].length() != args[0].length()) {
                args = nameParts;
            }

            if (args.length < 2) {
                name = args[0].toLowerCase(Locale.ENGLISH);
            } else {
                name = args[1].toLowerCase(Locale.ENGLISH);
                if (!user.isAuthorized("essence.sethome.others")) {
                    // The player:home form used to keep the sender as the owner, so the sender's own
                    // home was created and the named player never saw it.
                    throw new TranslatableException("noPerm", "essence.sethome.others");
                }
                usersHome = getPlayer(server, args[0], true, true);
                if (usersHome == null) {
                    throw new PlayerNotFoundException();
                }
            }
        }
        if (checkHomeLimit(user, usersHome, name)) {
            name = "home";
        }
        if ("bed".equals(name) || NumberUtil.isInt(name)) {
            throw new TranslatableException("invalidHomeName");
        }

        final Location location = user.getLocation();
        if ((!ess.getSettings().isTeleportSafetyEnabled() || !ess.getSettings().isForceDisableTeleportSafety()) && LocationUtil.isBlockUnsafeForUser(ess, usersHome, location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ())) {
            throw new TranslatableException("unsafeTeleportDestination", location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        }

        if (ess.getSettings().isConfirmHomeOverwrite() && usersHome.hasHome(name) && (!name.equals(usersHome.getLastHomeConfirmation()) || name.equals(usersHome.getLastHomeConfirmation()) && System.currentTimeMillis() - usersHome.getLastHomeConfirmationTimestamp() > TimeUnit.MINUTES.toMillis(2))) {
            usersHome.setLastHomeConfirmation(name);
            usersHome.setLastHomeConfirmationTimestamp();
            user.sendTl("homeConfirmation", name);
            // The confirmation records a question, not a home: nothing is delivered, so this invocation ends before
            // the charge EssenceCommand applies after the body returns. The set the player answers is the one that pays.
            throw new NoChargeException();
        }

        final Location prevHomeLoc = usersHome.getHome(name);

        final HomeModifyEvent event;
        if (prevHomeLoc == null) {
            event = new HomeModifyEvent(user, usersHome, name, location, true);
        } else {
            event = new HomeModifyEvent(user, usersHome, name, prevHomeLoc, location);
        }

        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().info("HomeModifyEvent canceled for /sethome execution by " + user.getDisplayName());
            }
            // A refusal has to answer the player and cost nothing: the sentence says what happened, and the throw
            // keeps the dispatcher's tail from charging for a home that was never written.
            user.sendTl("cancelledByAPlugin");
            throw new NoChargeException();
        }

        usersHome.setHome(name, location);
        MetricsAccess.increment(ess, MetricsCatalog.KEY_HOMES_SET);
        user.sendTl("homeSet", location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ(), name);
        usersHome.setLastHomeConfirmation(null);

    }

    private boolean checkHomeLimit(final User user, final User usersHome, final String name) throws Exception {
        if (!user.isAuthorized("essence.sethome.multiple.unlimited")) {
            final int limit = ess.getSettings().getHomeLimit(user);
            if (usersHome.getHomes().size() >= limit) {
                if (usersHome.getHomes().contains(name)) {
                    return false;
                }
                throw new TranslatableException("maxHomes", ess.getSettings().getHomeLimit(user));
            }
            return limit == 1;
        }
        return false;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        return Collections.emptyList();
    }
}
