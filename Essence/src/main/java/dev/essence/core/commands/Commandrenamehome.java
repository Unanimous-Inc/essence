package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.HomeModifyEvent;
import org.bukkit.Bukkit;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Commandrenamehome extends EssenceCommand {
    public Commandrenamehome() {
        super("renamehome");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        User usersHome = user;
        final String oldName;
        final String newName;

        // Allowing both formats /renamehome jroy home1 home | /sethome jroy:home1 home
        if (args.length == 2) {
            final String[] nameParts = args[0].split(":", 2);
            newName = args[1].toLowerCase(Locale.ENGLISH);

            if (nameParts.length == 2) {
                oldName = nameParts[1].toLowerCase(Locale.ENGLISH);
                if (!user.isAuthorized("essence.renamehome.others")) {
                    // The player:home form used to keep the sender as the owner, so the sender's own
                    // home of that name was renamed and the named player was never touched.
                    throw new NotEnoughArgumentsException();
                }
                usersHome = getPlayer(server, nameParts[0], true, true);
                if (usersHome == null) {
                    throw new PlayerNotFoundException();
                }
            } else {
                oldName = args[0].toLowerCase(Locale.ENGLISH);
            }
        } else if (args.length == 3) {
            if (!user.isAuthorized("essence.renamehome.others")) {
                throw new NotEnoughArgumentsException();
            }

            usersHome = getPlayer(server, args[0], true, true);
            if (usersHome == null) {
                throw new PlayerNotFoundException();
            }

            oldName = args[1].toLowerCase(Locale.ENGLISH);
            newName = args[2].toLowerCase(Locale.ENGLISH);
        } else {
            throw new NotEnoughArgumentsException();
        }

        if ("bed".equals(newName) || NumberUtil.isInt(newName) || "bed".equals(oldName) || NumberUtil.isInt(oldName)) {
            throw new TranslatableException("invalidHomeName");
        }

        final HomeModifyEvent event = new HomeModifyEvent(user, usersHome, oldName, newName, usersHome.getHome(oldName));
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().info("HomeModifyEvent canceled for /renamehome execution by " + user.getDisplayName());
            }
            user.sendTl("cancelledByAPlugin");
            return;
        }

        usersHome.renameHome(oldName, newName);
        user.sendTl("homeRenamed", oldName, newName);
        usersHome.setLastHomeConfirmation(null);

    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final IUser user = sender.getUser();
        if (args.length != 1) {
            return Collections.emptyList();
        }

        final List<String> homes = user == null ? new ArrayList<>() : user.getHomes();
        final boolean canRenameOthers = sender.isAuthorized("essence.renamehome.others");

        if (canRenameOthers) {
            final int sepIndex = args[0].indexOf(':');
            if (sepIndex < 0) {
                getPlayers(sender).forEach(player -> homes.add(player + ":"));
            } else {
                final String namePart = args[0].substring(0, sepIndex);
                final User otherUser;
                try {
                    otherUser = getPlayer(server, new String[]{namePart}, 0, true, true);
                } catch (final Exception ex) {
                    return homes;
                }
                otherUser.getHomes().forEach(home -> homes.add(namePart + ":" + home));
            }
        }
        return homes;
    }
}
