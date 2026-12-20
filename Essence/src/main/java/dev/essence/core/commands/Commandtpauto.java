package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandtpauto extends EssenceToggleCommand {
    public Commandtpauto() {
        super("tpauto", "essence.tpauto.others");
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
            enabled = !user.isAutoTeleportEnabled();
        }

        try {
            user.setAutoTeleportEnabled(enabled);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
                sender.sendTl("errorWithMessage", refused.getMessage());
            }
            return false;
        }

        user.sendTl(enabled ? "autoTeleportEnabled" : "autoTeleportDisabled");
        if (enabled && !user.isTeleportEnabled()) {
            user.sendTl("teleportationDisabledWarning");
        }
        if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
            sender.sendTl(enabled ? "autoTeleportEnabledFor" : "autoTeleportDisabledFor", user.getDisplayName());
        }
        return true;
    }
}
