package dev.essence.core.commands;

import dev.essence.core.User;
import org.bukkit.Server;

public class Commandpowertooltoggle extends EssentialsCommand {
    public Commandpowertooltoggle() {
        super("powertooltoggle");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (!user.hasPowerTools()) {
            user.sendTl("noPowerTools");
            return;
        }
        user.sendTl(user.togglePowerToolsEnabled() ? "powerToolsEnabled" : "powerToolsDisabled");
    }
}
