package dev.essence.core.xmpp;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.commands.NotEnoughArgumentsException;
import org.bukkit.ChatColor;
import org.bukkit.Server;

public class Commandxmpp extends EssenceCommand {
    public Commandxmpp() {
        super("xmpp");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws NotEnoughArgumentsException {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final String address = EssenceXMPP.getInstance().getAddress(args[0]);
        if (address == null) {
            sender.sendMessage(ChatColor.RED + "There are no players matching that name.");
            return;
        }

        final String message = getFinalArg(args, 1);
        final String senderName = sender.isPlayer() ? ess.getUser(sender.getPlayer()).getDisplayName() : Console.displayName();
        // The echo names the message as sent, so it comes after the send answers: a failed send leaves the sender the
        // error alone rather than a transcript line that reads like a delivered message.
        if (!EssenceXMPP.getInstance().sendMessage(address, "[" + senderName + "] " + message)) {
            sender.sendMessage(ChatColor.RED + "Error sending message.");
            return;
        }
        sender.sendMessage("[" + senderName + ">" + address + "] " + message);
    }
}
