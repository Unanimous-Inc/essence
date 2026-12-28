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
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.voting.Voting;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.List;
import java.util.Map;

/** Lists the voting sites and reward lines, shows the top voters, and resets a player's vote record. */
public class Commandvote extends EssenceCommand {

    public Commandvote() {
        super("vote");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        final Voting voting = ((Essence) this.ess).getVoting();
        if (args.length >= 1 && "top".equalsIgnoreCase(args[0])) {
            showTop(sender, voting);
            return;
        }
        if (args.length >= 1 && "reset".equalsIgnoreCase(args[0])) {
            if (!sender.isAuthorized("essence.vote.admin")) {
                throw new TranslatableException("noPerm", "essence.vote.admin");
            }
            if (args.length != 2) {
                throw new NotEnoughArgumentsException();
            }
            final User target = getPlayer(server, sender, args, 1);
            try {
                voting.reset(target.getBase().getUniqueId());
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("voteResetRefused", target.getName());
            }
            sender.sendTl("voteResetDone", target.getName());
            return;
        }
        if (args.length > 0) {
            throw new NotEnoughArgumentsException();
        }
        sender.sendTl("voteHeader");
        final Map<String, Voting.Site> sites = voting.sites();
        for (final Voting.Site site : sites.values()) {
            sender.sendTl("voteSiteEntry", site.getId(), site.getUrl().isEmpty() ? "-" : site.getUrl());
        }
        for (final String line : voting.rewardLines()) {
            sender.sendMessage(FormatUtil.replaceFormat(line));
        }
    }

    private static void showTop(final CommandSource sender, final Voting voting) {
        final List<Voting.Record> ranked = voting.top(10);
        if (ranked.isEmpty()) {
            sender.sendTl("voteTopEmpty");
            return;
        }
        sender.sendTl("voteTopHeader", ranked.size());
        int position = 1;
        for (final Voting.Record record : ranked) {
            sender.sendTl("voteTopEntry", String.valueOf(position), record.getName(), record.getTotal());
            position++;
        }
    }
}
