package dev.essence.discordlink.commands.discord;

import com.google.common.collect.ImmutableList;
import dev.essence.legacy.api.IUser;
import dev.essence.api.v2.services.discord.InteractionCommand;
import dev.essence.api.v2.services.discord.InteractionCommandArgument;
import dev.essence.api.v2.services.discord.InteractionCommandArgumentType;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.discordlink.AccountLinkManager;

import java.util.List;

import static dev.essence.core.I18n.tlLiteral;

public class AccountInteractionCommand implements InteractionCommand {
    private final List<InteractionCommandArgument> arguments;
    private final AccountLinkManager accounts;

    public AccountInteractionCommand(AccountLinkManager accounts) {
        this.arguments = ImmutableList.of(new InteractionCommandArgument("user", tlLiteral("discordCommandAccountArgumentUser"), InteractionCommandArgumentType.USER, false));
        this.accounts = accounts;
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
        return "account";
    }

    @Override
    public String getDescription() {
        return tlLiteral("discordCommandAccountDescription");
    }

    @Override
    public List<InteractionCommandArgument> getArguments() {
        return arguments;
    }

    @Override
    public void onCommand(InteractionEvent event) {
        final InteractionMember userArg = event.getUserArgument("user");
        final InteractionMember effectiveUser = userArg == null ? event.getMember() : userArg;
        final IUser user = accounts.getUser(effectiveUser.getId());
        if (user == null) {
            event.replyTl(event.getMember().getId().equals(effectiveUser.getId()) ? "discordCommandAccountResponseNotLinked" : "discordCommandAccountResponseNotLinkedOther", effectiveUser.getAsMention());
            return;
        }

        if (event.getMember().getId().equals(effectiveUser.getId())) {
            event.replyTl("discordCommandAccountResponseLinked", user.getName());
            return;
        }
        event.replyTl("discordCommandAccountResponseLinkedOther", effectiveUser.getAsMention(), user.getName());
    }
}
