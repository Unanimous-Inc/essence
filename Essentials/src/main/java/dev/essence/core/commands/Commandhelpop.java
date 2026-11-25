package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.User;
import dev.essence.core.messaging.IMessageRecipient;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.IUser;
import dev.essence.api.v2.events.HelpopMessageSendEvent;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandhelpop extends EssentialsCommand {
    public Commandhelpop() {
        super("helpop");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        user.setDisplayNick();
        sendMessage(user, args);
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        sendMessage(Console.getInstance(), args);
    }

    private void sendMessage(final IMessageRecipient from, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final String message = FormatUtil.stripFormat(getFinalArg(args, 0));
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("helpOp", from.getDisplayName(), message)));

        final List<IUser> recipients = new ArrayList<>();
        for (IUser user : ess.getOnlineUsers()) {
            if (user.isAuthorized("essentials.helpop.receive")) {
                recipients.add(user);
            }
        }

        final HelpopMessageSendEvent sendEvent = new HelpopMessageSendEvent(from, recipients, message);
        ess.getServer().getPluginManager().callEvent(sendEvent);

        if (from instanceof IUser) {
            final IUser sender = (IUser) from;
            if (!recipients.contains(sender)) {
                from.sendTl("helpOp", from.getDisplayName(), message);
            }
        }

        for (IUser recipient : sendEvent.getRecipients()) {
            recipient.sendTl("helpOp", from.getDisplayName(), message);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        return Collections.emptyList();
    }
}
