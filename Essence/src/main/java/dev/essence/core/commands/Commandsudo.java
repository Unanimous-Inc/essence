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

    /** Set by a target this sender may not sudo, so the run throws no charge once the loop is done. */
    private boolean refusedTarget;

    /** Whether this run was told to keep quiet about the targets it reaches. */
    private boolean silent;

    public Commandsudo() {
        super("sudo");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        boolean silent = false;
        int index = 0;
        while (index < args.length && args[index].startsWith("-")) {
            final String flag = args[index].toLowerCase(Locale.ENGLISH);
            if ("-s".equals(flag) || "--silent".equals(flag)) {
                silent = true;
            } else {
                throw new dev.essence.legacy.api.TranslatableException("sudoUnknownFlag", flag);
            }
            index++;
        }
        if (args.length - index < 2) {
            throw new NotEnoughArgumentsException();
        }

        final String target = args[index];
        final String command = getFinalArg(args, index + 1);
        final boolean multiple = !sender.isPlayer() || ess.getUser(sender.getPlayer()).isAuthorized("essence.sudo.multiple");

        this.refusedTarget = false;
        this.silent = silent;
        loopOnlinePlayers(server, sender, false, multiple, target, new String[]{command});
        if (this.refusedTarget) {
            // A refused target makes the whole run worth nothing: a staffer who paid for a /sudo that asked them
            // not to sudo themselves was charged for a command that was never sent.
            throw new NoChargeException();
        }
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) {
        if (user.getName().equalsIgnoreCase(sender.getSender().getName())) {
            sender.sendTl("sudoSelf", user.getName());
            this.refusedTarget = true;
            return;
        }

        // Exempt players are skipped unless the sender can explicitly bypass it.
        // Console and other non-player senders always pass isAuthorized().
        if (user.isAuthorized("essence.sudo.exempt") && !sender.isAuthorized("essence.sudo.bypass")) {
            sender.sendTl("sudoExempt", user.getName());
            this.refusedTarget = true;
            return;
        }

        final String commands = getFinalArg(args, 0);
        if (!this.silent) {
            // The claim names a target this command is about to reach: sending it before the loop told the sender
            // "Forcing X to run" for a player the refusals above skip.
            sender.sendTl("sudoRun", user.getName(), commands, "");
        }
        for (final String part : commands.split("\\|")) {
            final String command = part.trim();
            if (command.isEmpty()) {
                continue;
            }
            if (isChat(command)) {
                final String message = command.substring(command.indexOf(':') + 1).trim();
                if (!message.isEmpty()) {
                    user.getBase().chat(message);
                }
                continue;
            }
            ess.scheduleSyncDelayedTask(new SudoCommandTask(sender, user, command));
        }
    }

    private static boolean isChat(final String command) {
        final String lower = command.toLowerCase(Locale.ENGLISH);
        return lower.startsWith("c:") || lower.startsWith("chat:");
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(getPlayers(sender));
            options.add("-s");
            options.add("c:");
            return options;
        }
        if (args.length == 2 && args[0].startsWith("-")) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }

    private static final class SudoCommandTask implements Runnable {
        private final CommandSource sender;
        private final User user;
        private final String command;

        private SudoCommandTask(final CommandSource sender, final User user, final String command) {
            this.sender = sender;
            this.user = user;
            this.command = command;
        }

        @Override
        public void run() {
            try {
                user.getBase().chat("/" + command);
            } catch (final Exception e) {
                sender.sendTl("errorCallingCommand", command);
            }
        }
    }
}
