package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandpaytoggle extends EssenceToggleCommand {

    public Commandpaytoggle() {
        super("paytoggle", "essence.paytoggle.others");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        toggleOtherPlayers(server, sender, args);
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (commandLabel.contains("payon")) {
            togglePlayer(user.getSource(), user, true);
        } else if (commandLabel.contains("payoff")) {
            togglePlayer(user.getSource(), user, false);
        } else {
            handleToggleWithArgs(server, user, args);
        }
    }

    @Override
    protected boolean togglePlayer(final CommandSource sender, final User user, Boolean enabled) {
        if (enabled == null) {
            enabled = !user.isAcceptingPay();
        }

        try {
            user.setAcceptingPay(enabled);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
                sender.sendTl("errorWithMessage", refused.getMessage());
            }
            return false;
        }

        user.sendTl(enabled ? "payToggleOn" : "payToggleOff");
        if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
            sender.sendTl(enabled ? "payEnabledFor" : "payDisabledFor", user.getDisplayName());
        }
        return true;
    }
}

