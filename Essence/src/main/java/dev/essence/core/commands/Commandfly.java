package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.CommonPlaceholders;
import dev.essence.legacy.api.events.FlyStatusChangeEvent;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandfly extends EssenceToggleCommand {
    public Commandfly() {
        super("fly", "essence.fly.others");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        toggleOtherPlayers(server, sender, args);
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        handleToggleWithArgs(server, user, args);
    }

    @Override
    protected boolean togglePlayer(final CommandSource sender, final User user, Boolean enabled) {
        if (enabled == null) {
            enabled = !user.getBase().getAllowFlight();
        }

        final FlyStatusChangeEvent event = new FlyStatusChangeEvent(user, sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null, enabled);
        ess.getServer().getPluginManager().callEvent(event);

        if (event.isCancelled()) {
            // The change was refused, so the sender is told the state that holds instead of a toggle that did not
            // happen.
            final boolean flying = user.getBase().getAllowFlight();
            user.sendTl("flyMode", CommonPlaceholders.enableDisable(user.getSource(), flying), user.getDisplayName());
            if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
                sender.sendTl("flyMode", CommonPlaceholders.enableDisable(user.getSource(), flying), user.getDisplayName());
            }
            return false;
        }

        try {
            user.setFlyModeEnabled(enabled);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
                sender.sendTl("errorWithMessage", refused.getMessage());
            }
            return false;
        }

        user.getBase().setFallDistance(0f);
        user.getBase().setAllowFlight(enabled);

        if (!user.getBase().getAllowFlight()) {
            user.getBase().setFlying(false);
        }

        user.sendTl("flyMode", CommonPlaceholders.enableDisable(user.getSource(), enabled), user.getDisplayName());
        if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
            sender.sendTl("flyMode", CommonPlaceholders.enableDisable(user.getSource(), enabled), user.getDisplayName());
        }
        return true;
    }
}
