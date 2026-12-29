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
import dev.essence.core.Essence;
import dev.essence.core.cmdstats.CmdStats;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Shows how often each Essence command has been run. */
public class Commandcmdstats extends EssenceCommand {

    private static final String NODE = "essence.cmdstats";
    private static final int DEFAULT_TOP = 10;
    private static final int MAX_TOP = 25;

    public Commandcmdstats() {
        super("cmdstats");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized(NODE)) {
            throw new TranslatableException("noPerm", NODE);
        }
        final CmdStats stats = ((Essence) this.ess).getCmdStats();
        if (args.length == 0) {
            showSummary(sender, stats);
            return;
        }
        if ("top".equalsIgnoreCase(args[0])) {
            showTop(sender, stats, args.length >= 2 ? parseLimit(args[1]) : DEFAULT_TOP);
            return;
        }
        if (args.length > 1) {
            throw new NotEnoughArgumentsException();
        }
        showCommand(sender, stats, args[0]);
    }

    private static int parseLimit(final String raw) throws TranslatableException {
        final int limit;
        try {
            limit = Integer.parseInt(raw);
        } catch (final NumberFormatException refused) {
            throw new TranslatableException("cmdstatsUnknownLimit", raw);
        }
        return Math.max(1, Math.min(MAX_TOP, limit));
    }

    private static void showSummary(final CommandSource sender, final CmdStats stats) {
        long runs = 0L;
        int commands = 0;
        for (final Map.Entry<String, Long> entry : stats.ranked()) {
            if (!visible(sender, entry.getKey())) {
                continue;
            }
            runs += entry.getValue().longValue();
            commands++;
        }
        sender.sendTl("cmdstatsSummary", String.valueOf(commands), String.valueOf(runs));
    }

    private static void showTop(final CommandSource sender, final CmdStats stats, final int limit) {
        final List<Map.Entry<String, Long>> top = new ArrayList<>();
        for (final Map.Entry<String, Long> entry : stats.ranked()) {
            if (!visible(sender, entry.getKey())) {
                continue;
            }
            top.add(entry);
            if (top.size() >= limit) {
                break;
            }
        }
        if (top.isEmpty()) {
            sender.sendTl("cmdstatsTopEmpty");
            return;
        }
        sender.sendTl("cmdstatsTopHeader", String.valueOf(top.size()));
        int position = 1;
        for (final Map.Entry<String, Long> entry : top) {
            sender.sendTl("cmdstatsTopEntry", String.valueOf(position), entry.getKey(), String.valueOf(entry.getValue()));
            position++;
        }
    }

    private static void showCommand(final CommandSource sender, final CmdStats stats, final String command) throws TranslatableException {
        final String name = command.toLowerCase(Locale.ENGLISH);
        if (!visible(sender, name)) {
            throw new TranslatableException("noPerm", node(name));
        }
        sender.sendTl("cmdstatsCommand", name, String.valueOf(stats.commandUses(name)));
    }

    private static boolean visible(final CommandSource sender, final String command) {
        return sender.isAuthorized(node(command));
    }

    private static String node(final String command) {
        return "essence." + ("r".equals(command) ? "msg" : command);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (!sender.isAuthorized(NODE)) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            options.add("top");
            for (final Map.Entry<String, Long> entry : ((Essence) this.ess).getCmdStats().ranked()) {
                if (visible(sender, entry.getKey())) {
                    options.add(entry.getKey());
                }
            }
            return options;
        }
        return Collections.emptyList();
    }
}
