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
import dev.essence.core.User;
import dev.essence.core.stats.Stats;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** Shows a player's statistics, or the leaderboard for one of them. */
public class Commandstats extends EssenceCommand {

    public Commandstats() {
        super("stats");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Stats stats = ((Essence) this.ess).getStats();
        if (args.length >= 1 && "top".equalsIgnoreCase(args[0])) {
            final Stats.Metric metric = args.length >= 2 ? Stats.Metric.parse(args[1]) : null;
            if (metric == null) {
                throw new TranslatableException("statsUnknownMetric", metrics());
            }
            showTop(sender, stats, metric);
            return;
        }
        if (args.length > 1) {
            throw new NotEnoughArgumentsException();
        }
        final User target;
        if (args.length == 1) {
            if (!sender.isAuthorized("essence.stats.others")) {
                throw new TranslatableException("noPerm", "essence.stats.others");
            }
            target = getPlayer(server, sender, args, 0);
        } else {
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            target = this.ess.getUser(sender.getPlayer());
        }
        show(sender, stats.get(target.getBase().getUniqueId()), target.getName());
    }

    private static void show(final CommandSource sender, final Stats.Entry entry, final String name) {
        sender.sendTl("statsHeader", name);
        sender.sendTl("statsKills", entry.getKills());
        sender.sendTl("statsDeaths", entry.getDeaths());
        sender.sendTl("statsPlaytime", playtime(entry.getPlaytimeSeconds()));
        sender.sendTl("statsBlocksMined", entry.getBlocksMined());
    }

    private static void showTop(final CommandSource sender, final Stats stats, final Stats.Metric metric) {
        final List<Stats.Entry> ranked = stats.top(metric, stats.getLeaderboardSize());
        if (ranked.isEmpty()) {
            sender.sendTl("statsTopEmpty", metric.key());
            return;
        }
        sender.sendTl("statsTopHeader", metric.key());
        int position = 1;
        for (final Stats.Entry entry : ranked) {
            sender.sendTl("statsTopEntry", String.valueOf(position), entry.getName(), value(metric, entry));
            position++;
        }
    }

    private static String value(final Stats.Metric metric, final Stats.Entry entry) {
        if (metric == Stats.Metric.PLAYTIME) {
            return playtime(entry.getPlaytimeSeconds());
        }
        return String.valueOf(entry.value(metric));
    }

    private static String playtime(final long seconds) {
        if (seconds <= 0L) {
            return "0";
        }
        final Calendar now = Calendar.getInstance();
        final Calendar start = Calendar.getInstance();
        start.setTimeInMillis(now.getTimeInMillis() - seconds * 1000L);
        return DateUtil.formatDateDiff(start, now);
    }

    private static String metrics() {
        final StringBuilder list = new StringBuilder();
        for (final Stats.Metric metric : Stats.Metric.values()) {
            if (list.length() > 0) {
                list.append(", ");
            }
            list.append(metric.key());
        }
        return list.toString();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            options.add("top");
            if (sender.isAuthorized("essence.stats.others")) {
                options.addAll(getPlayers(sender));
            }
            return options;
        }
        if (args.length == 2 && "top".equalsIgnoreCase(args[0])) {
            final List<String> names = new ArrayList<>();
            for (final Stats.Metric metric : Stats.Metric.values()) {
                names.add(metric.key());
            }
            return names;
        }
        return Collections.emptyList();
    }
}
