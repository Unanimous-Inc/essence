package dev.essence.discordlink.commands.discord;

import com.google.common.collect.ImmutableList;
import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.InteractionCommand;
import dev.essence.api.v2.services.discord.InteractionCommandArgument;
import dev.essence.api.v2.services.discord.InteractionCommandArgumentType;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.discordlink.AccountLinkManager;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

import static dev.essence.core.I18n.tlLiteral;

public class LinkInteractionCommand implements InteractionCommand {
    private final List<InteractionCommandArgument> arguments;
    private final AccountLinkManager accounts;

    public LinkInteractionCommand(final AccountLinkManager accounts) {
        this.arguments = ImmutableList.of(new InteractionCommandArgument("code", tlLiteral("discordCommandLinkArgumentCode"), InteractionCommandArgumentType.STRING, true));
        this.accounts = accounts;
    }

    @Override
    public void onCommand(InteractionEvent event) {
        if (accounts.isLinked(event.getMember().getId())) {
            event.replyTl("discordCommandLinkHasAccount");
            return;
        }

        final UUID uuid = accounts.getPendingUUID(event.getStringArgument("code"));
        if (uuid == null) {
            event.replyTl("discordCommandLinkInvalidCode");
            return;
        }

        // The member side is checked above; a player already linked to somebody else is a different answer,
        // because rebinding them would drop the old link without unsyncing the roles it was granted.
        if (accounts.isLinked(uuid)) {
            event.replyTl("discordCommandLinkUuidLinked");
            return;
        }

        final boolean linked;
        try {
            linked = accounts.tryRegisterAccount(uuid, event.getMember(), DiscordLinkStatusChangeEvent.Cause.SYNC_PLAYER);
        } catch (final UncheckedIOException refused) {
            // The store restores the row and throws when the accounts file refuses the write, so the link did not
            // happen: answering discordCommandLinkLinked would tell the member they are linked while the file holds
            // nothing, and letting the throw out left the interaction unanswered altogether.
            event.replyTl("errorWithMessage", refused.getMessage());
            return;
        }
        if (!linked) {
            // The pair was linked between this command asking and its write: the answer has to say so, or the loser
            // is told it linked an account that belongs to somebody else.
            event.replyTl("discordCommandLinkUuidLinked");
            return;
        }
        event.replyTl("discordCommandLinkLinked");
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
        return "link";
    }

    @Override
    public String getDescription() {
        return tlLiteral("discordCommandLinkDescription");
    }

    @Override
    public List<InteractionCommandArgument> getArguments() {
        return arguments;
    }
}

