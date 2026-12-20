package dev.essence.discord.commands;

import dev.essence.core.User;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.discordlink.AccountLinkManager;
import org.bukkit.Server;

import java.io.UncheckedIOException;

public class Commandunlink extends EssenceCommand {
    public Commandunlink() {
        super("unlink");
    }

    @Override
    protected void run(Server server, User user, String commandLabel, String[] args) {
        final AccountLinkManager manager = (AccountLinkManager) module;
        final boolean removed;
        try {
            removed = manager.removeAccount(user, DiscordLinkStatusChangeEvent.Cause.UNSYNC_PLAYER);
        } catch (final UncheckedIOException refused) {
            // AccountStorage#remove restores the row and throws when accounts.json refuses the write, so this is not a
            // player with no link: answering discordLinkNoAccount would send them to /link over a link that is still
            // there, and letting the throw out answered them with the command framework's internal error instead.
            user.sendTl("errorWithMessage", refused.getMessage());
            return;
        }
        if (!removed) {
            user.sendTl("discordLinkNoAccount");
            return;
        }

        user.sendTl("discordLinkUnlinked");
    }
}
