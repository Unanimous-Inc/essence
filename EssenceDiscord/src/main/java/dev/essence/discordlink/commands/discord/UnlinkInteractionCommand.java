package dev.essence.discordlink.commands.discord;

import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.InteractionCommand;
import dev.essence.api.v2.services.discord.InteractionCommandArgument;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.discordlink.AccountLinkManager;

import java.util.List;

import static dev.essence.core.I18n.tlLiteral;

public class UnlinkInteractionCommand implements InteractionCommand {
    private final AccountLinkManager accounts;

    public UnlinkInteractionCommand(final AccountLinkManager accounts) {
        this.accounts = accounts;
    }

    @Override
    public void onCommand(InteractionEvent event) {
        if (!accounts.removeAccount(event.getMember(), DiscordLinkStatusChangeEvent.Cause.UNSYNC_PLAYER)) {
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
