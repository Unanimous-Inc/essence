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
import dev.essence.core.trade.TradeManager;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Sends, accepts, declines and withdraws trade requests. */
public class Commandtrade extends EssenceCommand {

    public Commandtrade() {
        super("trade");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final TradeManager trades = ((Essence) ess).getTrades();
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        final String other = args.length > 1 ? args[1] : null;

        if ("accept".equals(action)) {
            trades.accept(sender.getPlayer(), other);
            return;
        }
        if ("deny".equals(action)) {
            trades.deny(sender.getPlayer(), other);
            return;
        }
        if ("cancel".equals(action)) {
            trades.cancel(sender.getPlayer());
            return;
        }

        final User target = getPlayer(server, sender, args, 0);
        trades.request(sender.getPlayer(), target.getBase());
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(getPlayers(sender));
            options.add("accept");
            options.add("deny");
            options.add("cancel");
            return options;
        }
        if (args.length == 2 && ("accept".equalsIgnoreCase(args[0]) || "deny".equalsIgnoreCase(args[0]))) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
