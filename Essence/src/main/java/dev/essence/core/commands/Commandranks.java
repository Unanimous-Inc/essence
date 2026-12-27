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
import dev.essence.core.timedranks.Rank;
import dev.essence.core.timedranks.TimedRanks;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Lists the timed ranks a player holds, hands one out, and sells a rank through the economy. */
public class Commandranks extends EssenceCommand {

    private static final String GIVE_NODE = "essence.ranks.give";
    private static final String OTHERS_NODE = "essence.ranks.others";

    public Commandranks() {
        super("ranks");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        final TimedRanks ranks = ((Essence) this.ess).getTimedRanks();
        if (args.length == 0) {
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            this.list(sender, ranks, sender.getPlayer().getUniqueId());
            return;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        if ("give".equals(sub)) {
            this.give(server, sender, ranks, args);
            return;
        }
        if ("buy".equals(sub)) {
            this.buy(sender, ranks, args);
            return;
        }
        if ("list".equals(sub)) {
            this.available(sender, ranks);
            return;
        }
        if (!sender.isAuthorized(OTHERS_NODE)) {
            throw new TranslatableException("noPerm", OTHERS_NODE);
        }
        final User target = getPlayer(server, sender, args, 0);
        this.list(sender, ranks, target.getUUID());
    }

    private void list(final CommandSource sender, final TimedRanks ranks, final UUID uuid) {
        final long now = System.currentTimeMillis();
        final Map<String, Long> held = ranks.active(uuid, now);
        if (held.isEmpty()) {
            sender.sendTl("ranksNone");
            return;
        }
        final List<String> entries = new ArrayList<>();
        for (final Map.Entry<String, Long> entry : held.entrySet()) {
            entries.add(entry.getKey() + " (" + TimedRanks.formatDuration(entry.getValue() - now) + ")");
        }
        sender.sendTl("ranksList", String.join(", ", entries));
    }

    private void available(final CommandSource sender, final TimedRanks ranks) {
        if (ranks.ranks().isEmpty()) {
            sender.sendTl("ranksNone");
            return;
        }
        final List<String> entries = new ArrayList<>();
        for (final Rank rank : ranks.ranks().values()) {
            final String price = rank.isFree() ? "-" : NumberUtil.displayCurrency(rank.getPrice(), this.ess);
            entries.add(rank.getId() + " (" + price + ", " + rank.getDurationHours() + "h)");
        }
        sender.sendTl("ranksAvailable", String.join(", ", entries));
    }

    private void give(final Server server, final CommandSource sender, final TimedRanks ranks,
                      final String[] args) throws Exception {
        if (!sender.isAuthorized(GIVE_NODE)) {
            throw new TranslatableException("noPerm", GIVE_NODE);
        }
        if (args.length < 3 || args.length > 4) {
            throw new NotEnoughArgumentsException();
        }
        final User target = getPlayer(server, sender, args, 1);
        final Rank rank = ranks.get(args[2]);
        if (rank == null) {
            throw new TranslatableException("rankUnknown", args[2]);
        }
        final long duration = args.length == 4 ? duration(args[3]) : rank.getDurationMillis();
        final long expiry;
        try {
            expiry = ranks.grant(target.getUUID(), rank.getId(), duration, System.currentTimeMillis());
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("rankWriteRefused", refused.getMessage());
        }
        final String label = TimedRanks.formatDuration(expiry - System.currentTimeMillis());
        sender.sendTl("rankGiven", target.getName(), rank.getId(), label);
        target.sendTl("rankReceived", rank.getId(), label);
    }

    private void buy(final CommandSource sender, final TimedRanks ranks, final String[] args) throws Exception {
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        final Rank rank = ranks.get(args[1]);
        if (rank == null) {
            throw new TranslatableException("rankUnknown", args[1]);
        }
        final User buyer = ((Essence) this.ess).getUser(sender.getPlayer());
        if (!rank.isFree() && !buyer.canAfford(rank.getPrice())) {
            throw new TranslatableException("rankNotEnoughMoney",
                    NumberUtil.displayCurrency(rank.getPrice(), this.ess));
        }
        final long now = System.currentTimeMillis();
        final Long previous = ranks.stored(buyer.getUUID()).get(rank.getId());
        final long expiry;
        try {
            expiry = ranks.grant(buyer.getUUID(), rank.getId(), rank.getDurationMillis(), now);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("rankWriteRefused", refused.getMessage());
        }
        if (!rank.isFree()) {
            try {
                buyer.takeMoney(rank.getPrice(), null, UserBalanceUpdateEvent.Cause.SPECIAL);
            } catch (final RuntimeException chargeFailed) {
                ranks.setExpiry(buyer.getUUID(), rank.getId(), previous);
                throw new TranslatableException("rankChargeFailed");
            }
        }
        sender.sendTl("rankBought", rank.getId(), TimedRanks.formatDuration(expiry - now));
    }

    private static long duration(final String text) throws TranslatableException {
        final long millis;
        try {
            millis = DateUtil.parseDateDiff(text, true);
        } catch (final Exception notADuration) {
            throw new TranslatableException("rankDurationInvalid", text);
        }
        if (millis <= 0L) {
            throw new TranslatableException("rankDurationInvalid", text);
        }
        return millis;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel,
                                                 final String[] args) {
        final TimedRanks ranks = ((Essence) this.ess).getTimedRanks();
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            options.add("list");
            options.add("buy");
            if (user.isAuthorized(GIVE_NODE)) {
                options.add("give");
            }
            return options;
        }
        if (args.length == 2 && "buy".equalsIgnoreCase(args[0])) {
            return new ArrayList<>(ranks.ranks().keySet());
        }
        if (args.length == 3 && "give".equalsIgnoreCase(args[0])) {
            return new ArrayList<>(ranks.ranks().keySet());
        }
        return Collections.emptyList();
    }
}
