package dev.essence.discordlink.commands.bukkit;

import dev.essence.core.User;
import dev.essence.core.commands.EssentialsCommand;
import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.discordlink.AccountLinkManager;
import org.bukkit.Server;

public class Commandunlink extends EssentialsCommand {
    public Commandunlink() {
        super("unlink");
    }

    @Override
    protected void run(Server server, User user, String commandLabel, String[] args) {
        final AccountLinkManager manager = (AccountLinkManager) module;
        if (!manager.removeAccount(user, DiscordLinkStatusChangeEvent.Cause.UNSYNC_PLAYER)) {
            user.sendTl("discordLinkNoAccount");
            return;
        }

        user.sendTl("discordLinkUnlinked");
    }
}
