package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.CommonPlaceholders;
import dev.essence.legacy.api.events.GodStatusChangeEvent;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandgod extends EssenceToggleCommand {
    public Commandgod() {
        super("god", "essence.god.others");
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
            enabled = !user.isGodModeEnabled();
        }

        final GodStatusChangeEvent godEvent = new GodStatusChangeEvent(user, sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null, enabled);
        ess.getServer().getPluginManager().callEvent(godEvent);
        if (godEvent.isCancelled()) {
            // Another plugin refused the change. Say the state that holds rather than the one that was asked for: the
            // sender used to read "Toggled" for a player whose god mode was never touched.
            user.sendTl("godMode", CommonPlaceholders.enableDisable(user.getSource(), user.isGodModeEnabled()));
            if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
                sender.sendTl("godMode", CommonPlaceholders.enableDisable(user.getSource(), user.isGodModeEnabled()));
            }
            return false;
        }

        try {
            user.setGodModeEnabled(enabled);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
                sender.sendTl("errorWithMessage", refused.getMessage());
            }
            return false;
        }

        if (enabled && user.getBase().getHealth() != 0) {
            user.getBase().setHealth(user.getBase().getMaxHealth());
            user.getBase().setFoodLevel(20);
        }

        user.sendTl("godMode", CommonPlaceholders.enableDisable(user.getSource(), enabled));
        if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
            sender.sendTl("godMode", CommonPlaceholders.enableDisable(user.getSource(), enabled));
        }
        return true;
    }
}
