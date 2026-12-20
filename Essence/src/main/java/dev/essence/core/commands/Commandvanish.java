package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.CommonPlaceholders;
import dev.essence.legacy.api.events.VanishStatusChangeEvent;
import org.bukkit.Server;

public class Commandvanish extends EssenceToggleCommand {
    public Commandvanish() {
        super("vanish", "essence.vanish.others");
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
            enabled = !user.isVanished();
        }

        // Essence fixes upstream #2604: affected is the player whose vanish
        // status changes; controller is the command sender (null for console).
        final VanishStatusChangeEvent vanishEvent = new VanishStatusChangeEvent(user,
                sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null, enabled);
        ess.getServer().getPluginManager().callEvent(vanishEvent);
        if (vanishEvent.isCancelled()) {
            // A moderator who reads "Toggled" for a vanish another plugin refused believes a player is hidden while
            // the player is visible, so the refusal answers with the state that actually holds.
            user.sendTl("vanish", user.getDisplayName(),
                    CommonPlaceholders.enableDisable(user.getSource(), user.isVanished()));
            if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
                sender.sendTl("vanish", user.getDisplayName(),
                        CommonPlaceholders.enableDisable(user.getSource(), user.isVanished()));
            }
            return false;
        }

        user.setVanished(enabled);
        user.sendTl("vanish", user.getDisplayName(), CommonPlaceholders.enableDisable(user.getSource(), enabled));

        if (enabled) {
            user.sendTl("vanished");
        }
        if (!sender.isPlayer() || !sender.getPlayer().equals(user.getBase())) {
            sender.sendTl("vanish", user.getDisplayName(), CommonPlaceholders.enableDisable(user.getSource(), enabled));
        }
        return true;
    }
}
