package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.User;
import dev.essence.core.messaging.IMessageRecipient;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandr extends EssenceCommand {
    public Commandr() {
        super("r");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        String message = getFinalArg(args, 0);
        final IMessageRecipient messageSender;
        if (sender.isPlayer()) {
            final User user = ess.getUser(sender.getPlayer());
            // Muted players are handled in SimpleMessageRecipient#sendMessage so that the message can still
            // be shown to social spies before being dropped instead of being delivered to the recipient.
            message = FormatUtil.formatMessage(user, "essence.msg", message);
            messageSender = user;
        } else {
            message = FormatUtil.replaceFormat(message);
            messageSender = Console.getInstance();
        }

        final IMessageRecipient target = messageSender.getReplyRecipient();
        // Check to make sure the sender does have a quick-reply recipient
        if (target == null || (!ess.getSettings().isReplyToVanished() && sender.isPlayer() && target.isHiddenFrom(sender.getPlayer()))) {
            messageSender.setReplyRecipient(null);
            throw new TranslatableException("foreverAlone");
        }
        if (!messageSender.sendMessage(target, message).isSuccess()) {
            // Nothing was delivered, so the command's own price is not owed: SimpleMessageRecipient answered the
            // sender with the reason in the same call.
            throw new NoChargeException();
        }
    }
}
