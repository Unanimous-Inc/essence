/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * {@code /sudo} aimed at yourself: runs commands, or sends chat, as the sender.
 *
 * <p>Same syntax as the command half of {@code /sudo}, minus the target: parts separated by
 * {@code |} run in order, a part starting with {@code c:} or {@code chat:} is sent as a chat
 * message, and anything else is dispatched as a command on the next tick. {@code /sudo}
 * deliberately refuses to target yourself, which is what this command is for.
 *
 * <p>Nothing is bypassed: the target is the sender, so their own permissions, mutes and chat
 * plugins apply exactly as they would for typed input. There is no exempt check because a
 * player cannot be exempt from themselves.
 */
public class Commandx extends EssenceCommand {
    public Commandx() {
        super("x");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final String commands = getFinalArg(args, 0).trim();
        if (commands.isEmpty()) {
            throw new NotEnoughArgumentsException();
        }

        final CommandSource source = user.getSource();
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
            ess.scheduleSyncDelayedTask(new SelfCommandTask(source, user, command));
        }
    }

    private static boolean isChat(final String command) {
        final String lower = command.toLowerCase(Locale.ENGLISH);
        return lower.startsWith("c:") || lower.startsWith("chat:");
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(getCommands(server));
            options.add("c:");
            return options;
        }
        return Collections.emptyList();
    }

    private static final class SelfCommandTask implements Runnable {
        private final CommandSource sender;
        private final User user;
        private final String command;

        private SelfCommandTask(final CommandSource sender, final User user, final String command) {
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
