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
 * {@code /sudo} aimed at yourself: sends chat, or runs commands, as the sender.
 *
 * <p>Plain text is chat: {@code /x hii} says "hii". A part starting with {@code /} is dispatched
 * as a command on the next tick: {@code /x /gamemode creative}. Parts separated by {@code |} run
 * in order, and a part starting with {@code c:} or {@code chat:} is always sent as chat, which is
 * the escape hatch for messages whose first word happens to be a command name. {@code /sudo}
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

        final String input = getFinalArg(args, 0).trim();
        if (input.isEmpty()) {
            throw new NotEnoughArgumentsException();
        }

        final CommandSource source = user.getSource();
        for (final String part : input.split("\\|")) {
            final String text = part.trim();
            if (text.isEmpty()) {
                continue;
            }
            final String forcedChat = explicitChatMessage(text);
            if (forcedChat != null) {
                if (!forcedChat.isEmpty()) {
                    user.getBase().chat(forcedChat);
                }
                continue;
            }
            final String command = commandBody(text);
            if (command != null) {
                // A bare "/" is neither a command nor a message worth sending.
                if (!command.isEmpty()) {
                    ess.scheduleSyncDelayedTask(new SelfCommandTask(source, user, command));
                }
                continue;
            }
            user.getBase().chat(text);
        }
    }

    /**
     * The message behind an explicit {@code c:} / {@code chat:} prefix, or null when the part
     * carries no such prefix. Kept as an escape hatch so a message whose first word is a command
     * name can still be sent as chat.
     */
    static String explicitChatMessage(final String part) {
        final String lower = part.toLowerCase(Locale.ENGLISH);
        if (lower.startsWith("c:")) {
            return part.substring(2).trim();
        }
        if (lower.startsWith("chat:")) {
            return part.substring(5).trim();
        }
        return null;
    }

    /**
     * The command behind a leading slash, or null when the part is not a command. An empty string
     * means the part was nothing but a slash.
     */
    static String commandBody(final String part) {
        if (!part.startsWith("/")) {
            return null;
        }
        return part.substring(1).trim();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            for (final String command : getCommands(server)) {
                options.add("/" + command);
            }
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
