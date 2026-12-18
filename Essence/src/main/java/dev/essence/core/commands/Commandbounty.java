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

import dev.essence.core.Bounties;
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Server;

import java.math.BigDecimal;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

/** Places money on a player's head, or lists the pools that are already there. */
public class Commandbounty extends EssenceCommand {

    public Commandbounty() {
        super("bounty");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        if ("list".equalsIgnoreCase(args[0])) {
            list(sender);
            return;
        }
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }

        final User user = ess.getUser(sender.getPlayer());
        final User target = getPlayer(server, args, 0, true, true);
        if (target.getName().equalsIgnoreCase(user.getName())) {
            throw new TranslatableException("bountySelf");
        }
        if (target.isAuthorized("essence.bounty.exempt")) {
            throw new TranslatableException("bountyExempt");
        }

        final BigDecimal amount = parseAmount(args[1]);
        if (user.getMoney().compareTo(amount) < 0) {
            throw new TranslatableException("bountyInsufficient");
        }

        // The pool is written before the money leaves: a bounties.yml the disk refuses used to leave the sender
        // short the amount, a pool the store served until the next reload and nothing on file to pay a killer from.
        final BigDecimal total;
        try {
            total = ((Essence) ess).getBounties().add(target.getName(), amount);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, "Could not write the bounty on " + target.getName()
                    + " to bounties.yml, so it was not placed: " + refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }

        user.setMoney(user.getMoney().subtract(amount), UserBalanceUpdateEvent.Cause.SPECIAL);
        dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.KEY_BOUNTIES_POSTED);

        sender.sendTl("bountyPlaced", AdventureUtil.parsed(NumberUtil.displayCurrency(amount, ess)),
                target.getDisplayName(), AdventureUtil.parsed(NumberUtil.displayCurrency(total, ess)));
        if (target.getBase().isOnline()) {
            target.sendTl("bountyOnYou", AdventureUtil.parsed(NumberUtil.displayCurrency(total, ess)), user.getDisplayName());
        }
        ess.broadcastTl(null, "essence.bounty.notify", "bountyNotify", new Object[] {user.getDisplayName(),
            AdventureUtil.parsed(NumberUtil.displayCurrency(amount, ess)), target.getDisplayName()});
    }

    private void list(final CommandSource sender) {
        final List<Bounties.Entry> entries = ((Essence) ess).getBounties().top();
        if (entries.isEmpty()) {
            sender.sendTl("bountyListEmpty");
            return;
        }
        sender.sendTl("bountyList", entries.size());
        for (final Bounties.Entry entry : entries) {
            sender.sendTl("bountyListEntry", entry.getTarget(),
                    AdventureUtil.parsed(NumberUtil.displayCurrency(entry.getTotal(), ess)));
        }
    }

    private static BigDecimal parseAmount(final String raw) throws TranslatableException, NotEnoughArgumentsException {
        if (raw.contains("-")) {
            throw new TranslatableException("bountyInvalidAmount");
        }
        final BigDecimal amount;
        try {
            // The lenient parse paid the prefix of '1.2.3', putting a bounty on an amount nobody typed.
            amount = NumberUtil.parseStringToBDecimalStrict(raw);
        } catch (final ParseException | InvalidModifierException e) {
            throw new NotEnoughArgumentsException(e);
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new TranslatableException("bountyInvalidAmount");
        }
        return amount;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(getPlayers(sender));
            options.add("list");
            return options;
        }
        return Collections.emptyList();
    }
}
