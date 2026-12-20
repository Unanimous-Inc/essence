package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandtoggleshout extends EssenceToggleCommand {
    public Commandtoggleshout() {
        super("toggleshout", "essence.toggleshout.others");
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
            enabled = !user.isToggleShout();
        }

        // Shout mode is served by essence.chat.shout, which the chat gate reads on every line, so a mode enabled
        // without it is announced here and then refused there - the player is told the mode is on and answered
        // "You don't have permission to shout" for everything they type. Turning it off is never gated.
        if (enabled && !user.isAuthorized("essence.chat.shout")) {
            user.sendTl("notAllowedToShout");
            if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
                sender.sendTl("notAllowedToShout");
            }
            return false;
        }

        try {
            user.setToggleShout(enabled);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
                sender.sendTl("errorWithMessage", refused.getMessage());
            }
            return false;
        }

        user.sendTl(enabled ? "shoutEnabled" : "shoutDisabled");
        if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
            sender.sendTl(enabled ? "shoutEnabledFor" : "shoutDisabledFor", user.getDisplayName());
        }
        return true;
    }
}
