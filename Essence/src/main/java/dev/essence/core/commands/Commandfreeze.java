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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.entity.Player;

/**
 * Freezes a player in place, or releases them: {@code /freeze [player]}.
 *
 * <p>Without an argument the sender freezes themselves; naming a player freezes that player. A second run toggles
 * the freeze off. The frozen player cannot move and is shown the configured title, and a player holding
 * {@code essence.freeze.exempt} cannot be frozen.</p>
 */
public class Commandfreeze extends EssenceCommand {

    public Commandfreeze() {
        super("freeze");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args)
            throws Exception {
        final Essence plugin = (Essence) this.ess;
        final User target;
        if (args.length == 0) {
            if (!sender.isPlayer()) {
                throw new NotEnoughArgumentsException();
            }
            if (!sender.isAuthorized("essence.freeze")) {
                throw new TranslatableException("noPerm", "essence.freeze");
            }
            target = plugin.getUser(sender.getPlayer());
        } else {
            if (!sender.isAuthorized("essence.freeze.others")) {
                throw new TranslatableException("noPerm", "essence.freeze.others");
            }
            final Player player = Bukkit.getPlayerExact(args[0]);
            if (player == null) {
                throw new PlayerNotFoundException();
            }
            target = plugin.getUser(player);
        }
        if (target == null) {
            throw new PlayerNotFoundException();
        }
        final boolean now = !target.isFreeze();
        if (now && target.isAuthorized("essence.freeze.exempt")) {
            throw new TranslatableException("anticheatFreezeExempt", target.getDisplayName());
        }
        plugin.getAnticheat().setFrozen(target, now);
        final boolean self = sender.isPlayer() && sender.getPlayer().getUniqueId().equals(target.getBase().getUniqueId());
        if (self) {
            sender.sendTl(now ? "anticheatFrozenYou" : "anticheatUnfrozenYou");
        } else {
            sender.sendTl(now ? "anticheatFroze" : "anticheatUnfroze", target.getDisplayName());
            target.sendTl(now ? "anticheatFrozenYou" : "anticheatUnfrozenYou");
        }
    }
}
