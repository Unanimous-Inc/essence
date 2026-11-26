package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Makes another player perform commands or send chat messages. */
public class Commandsudo extends EssenceLoopCommand {

    public Commandsudo() {
        super("sudo");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final String target = args[index];
        final String command = getFinalArg(args, index + 1);
        final boolean multiple = !sender.isPlayer() || ess.getUser(sender.getPlayer()).isAuthorized("essence.sudo.multiple");

        sender.sendTl("sudoRun", args[0], command, "");
        loopOnlinePlayers(server, sender, false, multiple, args[0], new String[] {command});
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) {
        if (user.getName().equals(sender.getSender().getName())) {
            return; // Silently don't do anything.
        }

        if (user.isAuthorized("essence.sudo.exempt") && sender.isPlayer()) {
            sender.sendTl("sudoExempt", user.getName());
            return;
        }

        if (args[0].toLowerCase(Locale.ENGLISH).startsWith("c:")) {
            user.getBase().chat(getFinalArg(args, 0).substring(2));
            return;
        }

        final String command = getFinalArg(args, 0);
        if (command.length() > 0) {
            class SudoCommandTask implements Runnable {
                @Override
                public void run() {
                    try {
                        user.getBase().chat("/" + command);
                    } catch (final Exception e) {
                        sender.sendTl("errorCallingCommand", command);
                    }
                }
                continue;
            }

            ess.scheduleSyncDelayedTask(new SudoCommandTask());
        }
    }
}
