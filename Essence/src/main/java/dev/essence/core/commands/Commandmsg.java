package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.User;
import dev.essence.core.messaging.IMessageRecipient;
import dev.essence.core.messaging.IMessageRecipient.MessageResponse;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Commandmsg extends EssenceLoopCommand {
    public Commandmsg() {
        super("msg");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        String message = getFinalArg(args, 1);
        final boolean canWildcard = sender.isAuthorized("essence.msg.multiple");
        if (sender.isPlayer()) {
            final User user = ess.getUser(sender.getPlayer());
            // Muted players are handled in SimpleMessageRecipient#sendMessage so that the message can still
            // be shown to social spies before being dropped instead of being delivered to the recipient.
            message = FormatUtil.formatMessage(user, "essence.msg", message);
        } else {
            message = FormatUtil.replaceFormat(message);
        }

        // Sending messages to console
        if (args[0].equalsIgnoreCase(Console.NAME) || args[0].equalsIgnoreCase(Console.displayName())) {
            if (!send(sender, Console.getInstance(), message).isSuccess()) {
                // Nothing reached the console, so the command's own price is not owed: SimpleMessageRecipient
                // answered the sender with the reason in the same call.
                throw new NoChargeException();
            }
            return;
        }

        final String delivered = message;
        final List<MessageResponse> responses = new ArrayList<>();
        loopOnlinePlayersConsumer(server, sender, false, canWildcard, args[0],
            user -> responses.add(send(sender, user, delivered)));

        // The charge is taken by the gate after this method returns, so a whisper that reached nobody says so here
        // rather than billing the sender for a message the recipient's ignore dropped.
        for (final MessageResponse response : responses) {
            if (response.isSuccess()) {
                return;
            }
        }
        throw new NoChargeException();
    }

    private MessageResponse send(final CommandSource sender, final IMessageRecipient recipient, final String message) {
        final IMessageRecipient messageSender = sender.isPlayer() ? ess.getUser(sender.getPlayer()) : Console.getInstance();
        return messageSender.sendMessage(recipient, message);
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User messageReceiver, final String[] args) {
        send(sender, messageReceiver, args[0]); // args[0] is the message.
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList(); // It's a chat message, send an empty list.
        }
    }
}
