package dev.essence.core.commands;

import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.utils.LocationUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

// This method contains an undocumented sub command #EasterEgg
public class Commandjump extends EssenceCommand {
    public Commandjump() {
        super("jump");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length > 0) {
            final String word = args[0].toLowerCase(Locale.ENGLISH);
            if ("lock".equals(word) || "unlock".equals(word)) {
                if (!user.isAuthorized("essence.jump.lock")) {
                    // Falling through jumped the player instead of naming the node the word needs.
                    throw new TranslatableException("noPerm", "essence.jump.lock");
                }
                // Tab completion offers lock and unlock as the two states, so each word sets its own state:
                // both of them toggling left "unlock" turning right-click jump on for a player who had it off.
                final boolean enable = "lock".equals(word);
                user.setRightClickJump(enable);
                user.sendTl(enable ? "jumpEasterEnable" : "jumpEasterDisable");
                return;
            }
            // Any word containing "lock" flipped the setting, so /jump block changed it instead of being refused.
            throw new NotEnoughArgumentsException();
        }

        final Location loc;
        final Location cloc = user.getLocation();

        try {
            loc = LocationUtil.getTarget(user.getBase());
            loc.setYaw(cloc.getYaw());
            loc.setPitch(cloc.getPitch());
            loc.setY(loc.getY() + 1);
        } catch (final NullPointerException ex) {
            throw new TranslatableException(ex, "jumpError");
        }

        final Trade charge = new Trade(this.getName(), ess);
        charge.isAffordableFor(user);
        user.getAsyncTeleport().teleport(loc, charge, TeleportCause.COMMAND, getNewTeleportFuture(user, user.getSource(), commandLabel));

        throw new NoChargeException();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1 && user.isAuthorized("essence.jump.lock")) {
            // XXX these actually do the same thing
            return Lists.newArrayList("lock", "unlock");
        } else {
            return Collections.emptyList();
        }
    }
}
