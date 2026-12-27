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
import dev.essence.core.rewards.Rewards;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/** Shows a player's vote count, and credits a vote reward for a voting plugin to call. */
public class Commandvotes extends EssenceCommand {

    public Commandvotes() {
        super("votes");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Rewards rewards = ((Essence) this.ess).getRewards();
        if (args.length >= 1 && "top".equalsIgnoreCase(args[0])) {
            final int limit = args.length >= 2 ? parseLimit(args[1], rewards.voteLeaderboardSize()) : rewards.voteLeaderboardSize();
            showTop(sender, rewards, limit);
            return;
        }
        if (args.length >= 1 && "give".equalsIgnoreCase(args[0])) {
            if (!sender.isAuthorized("essence.votes.give")) {
                throw new TranslatableException("noPerm", "essence.votes.give");
            }
            if (args.length != 2) {
                throw new NotEnoughArgumentsException();
            }
            final User target = getPlayer(server, sender, args, 1);
            final UUID targetId = target.getBase().getUniqueId();
            final Rewards.VoteReward vote = rewards.recordVote(targetId, target.getName(), rewards.multiplierFor(target));
            try {
                target.giveMoney(vote.getAmount());
            } catch (final MaxMoneyException refused) {
                revert(rewards, targetId, vote.getPrevious(), target.getName());
                throw new TranslatableException("rewardsVoteNoRoom", target.getName());
            } catch (final RuntimeException failed) {
                Essence.getWrappedLogger().log(Level.WARNING, "the vote reward for " + target.getName()
                        + " could not be paid, so the vote was put back: " + failed.getMessage(), failed);
                revert(rewards, targetId, vote.getPrevious(), target.getName());
                throw new TranslatableException("rewardsVoteFailed", target.getName());
            }
            sender.sendTl("rewardsVoteRewarded", target.getName(), vote.getAmount().toPlainString());
            return;
        }
        if (args.length > 1) {
            throw new NotEnoughArgumentsException();
        }
        final User target;
        if (args.length == 1) {
            if (!sender.isAuthorized("essence.votes.others")) {
                throw new TranslatableException("noPerm", "essence.votes.others");
            }
            target = getPlayer(server, sender, args, 0);
        } else {
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            target = this.ess.getUser(sender.getPlayer());
        }
        sender.sendTl("votesCount", target.getName(), rewards.get(target.getBase().getUniqueId()).getVotes());
    }

    private static void showTop(final CommandSource sender, final Rewards rewards, final int limit) {
        final List<Rewards.Entry> ranked = rewards.topVotes(limit);
        if (ranked.isEmpty()) {
            sender.sendTl("votesTopEmpty");
            return;
        }
        sender.sendTl("votesTopHeader", ranked.size());
        int position = 1;
        for (final Rewards.Entry entry : ranked) {
            sender.sendTl("votesTopEntry", String.valueOf(position), entry.getName(), entry.getVotes());
            position++;
        }
    }

    private static int parseLimit(final String raw, final int fallback) {
        try {
            final int parsed = Integer.parseInt(raw);
            return Math.max(1, Math.min(100, parsed));
        } catch (final NumberFormatException notANumber) {
            return fallback;
        }
    }

    private static void revert(final Rewards rewards, final UUID id, final Rewards.Entry previous, final String name) {
        try {
            rewards.revert(id, previous);
        } catch (final RuntimeException refused) {
            Essence.getWrappedLogger().log(Level.SEVERE, "rewards.yml refused to put back " + name
                    + "'s record after an unpaid vote: " + refused.getMessage(), refused);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            options.add("top");
            if (sender.isAuthorized("essence.votes.give")) {
                options.add("give");
            }
            if (sender.isAuthorized("essence.votes.others")) {
                options.addAll(getPlayers(sender));
            }
            return options;
        }
        if (args.length == 2 && "give".equalsIgnoreCase(args[0]) && sender.isAuthorized("essence.votes.give")) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
