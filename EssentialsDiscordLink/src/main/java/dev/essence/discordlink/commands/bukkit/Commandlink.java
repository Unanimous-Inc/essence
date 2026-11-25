package dev.essence.discordlink.commands.bukkit;

import dev.essence.core.User;
import dev.essence.core.commands.EssentialsCommand;
import dev.essence.discordlink.AccountLinkManager;
import org.bukkit.Server;

public class Commandlink extends EssentialsCommand {
    public Commandlink() {
        super("link");
    }

    @Override
    protected void run(Server server, User user, String commandLabel, String[] args) {
        final AccountLinkManager manager = (AccountLinkManager) module;
        if (manager.isLinked(user.getUUID())) {
            user.sendTl("discordLinkLinkedAlready");
            return;
        }

        try {
            final String code = manager.createCode(user.getBase().getUniqueId());
            user.sendTl("discordLinkLinked", "/link " + code);
        } catch (final IllegalArgumentException e) {
            user.sendTl("discordLinkPending", "/link " + e.getMessage());
        }
    }
}
