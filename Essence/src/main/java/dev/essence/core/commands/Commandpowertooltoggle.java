package dev.essence.core.commands;

import dev.essence.core.User;
import org.bukkit.Server;

import java.util.logging.Level;

public class Commandpowertooltoggle extends EssenceCommand {
    public Commandpowertooltoggle() {
        super("powertooltoggle");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (!user.hasPowerTools()) {
            user.sendTl("noPowerTools");
            return;
        }
        final boolean enabled;
        try {
            enabled = user.togglePowerToolsEnabled();
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            user.sendTl("errorWithMessage", refused.getMessage());
            return;
        }
        user.sendTl(enabled ? "powerToolsEnabled" : "powerToolsDisabled");
    }
}
