package dev.essence.discordlink.commands.discord;

import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.InteractionCommand;
import dev.essence.api.v2.services.discord.InteractionCommandArgument;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.discordlink.AccountLinkManager;

import java.io.UncheckedIOException;
import java.util.List;

import static dev.essence.core.I18n.tlLiteral;

public class UnlinkInteractionCommand implements InteractionCommand {
    private final AccountLinkManager accounts;

    public UnlinkInteractionCommand(final AccountLinkManager accounts) {
        this.accounts = accounts;
    }

    @Override
    public void onCommand(InteractionEvent event) {
        final boolean removed;
        try {
            removed = accounts.removeAccount(event.getMember(), DiscordLinkStatusChangeEvent.Cause.UNSYNC_PLAYER);
        } catch (final UncheckedIOException refused) {
            // AccountStorage#remove restores the row and throws when the accounts file refuses the write, so this is not
            // a member with no link: answering discordCommandUnlinkInvalidCode would tell them nothing is linked while
            // the link is still there, and letting the throw out left the interaction unanswered altogether.
            event.replyTl("errorWithMessage", refused.getMessage());
            return;
        }
        if (!removed) {
            event.replyTl("discordCommandUnlinkInvalidCode");
            return;
        }
        event.replyTl("discordCommandUnlinkUnlinked");
    }

    @Override
    public boolean isDisabled() {
        return false;
    }

    @Override
    public boolean isEphemeral() {
        return true;
    }

    @Override
    public String getName() {
        return "unlink";
    }

    @Override
    public String getDescription() {
        return tlLiteral("discordCommandUnlinkDescription");
    }

    @Override
    public List<InteractionCommandArgument> getArguments() {
        return null;
    }
}
