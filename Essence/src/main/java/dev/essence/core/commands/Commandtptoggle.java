package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandtptoggle extends EssenceToggleCommand {
    public Commandtptoggle() {
        super("tptoggle", "essence.tptoggle.others");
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
            enabled = !user.isTeleportEnabled();
        }

        try {
            user.setTeleportEnabled(enabled);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
                sender.sendTl("errorWithMessage", refused.getMessage());
            }
            return false;
        }

        user.sendTl(enabled ? "teleportationEnabled" : "teleportationDisabled");
        if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
            sender.sendTl(enabled ? "teleportationEnabledFor" : "teleportationDisabledFor", user.getDisplayName());
        }
        return true;
    }
}
