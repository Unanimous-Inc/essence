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
package dev.essence.core;

import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.math.BigDecimal;
import java.util.logging.Level;

/** Pays the pool on a player to whoever killed them. */
public final class BountyListener implements Listener {

    private final Essence ess;

    public BountyListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(final PlayerDeathEvent event) {
        final Player dead = event.getEntity();
        final Player killer = dead.getKiller();
        if (killer == null || killer.getUniqueId().equals(dead.getUniqueId())) {
            return;
        }

        final BigDecimal reward = ess.getBounties().claim(dead.getName());
        if (reward == null) {
            return;
        }

        final User killerUser = ess.getUser(killer);
        final BigDecimal before = killerUser.getMoney();
        try {
            killerUser.setMoney(before.add(reward), UserBalanceUpdateEvent.Cause.SPECIAL);
        } catch (final MaxMoneyException e) {
            // The killer is already at the balance cap. Give them what fits and say so in the log.
            try {
                killerUser.setMoney(ess.getSettings().getMaxMoney(), UserBalanceUpdateEvent.Cause.SPECIAL);
            } catch (final MaxMoneyException ignored) {
                // Nothing more can be added.
            }
            ess.getLogger().log(Level.WARNING, "Bounty of " + reward + " for " + killer.getName()
                    + " exceeded the maximum balance; part of it was not paid.");
        }
        final BigDecimal credited = killerUser.getMoney().subtract(before);

        if (credited.compareTo(reward) < 0) {
            // Gated by the balance cap: name both the posted bounty and what actually reached the balance, so the
            // number in the reply is one the killer can check against their own balance.
            killerUser.sendTl("bountyClaimedCapped", AdventureUtil.parsed(NumberUtil.displayCurrency(reward, ess)),
                    dead.getName(), AdventureUtil.parsed(NumberUtil.displayCurrency(credited, ess)));
        } else {
            killerUser.sendTl("bountyClaimed", AdventureUtil.parsed(NumberUtil.displayCurrency(reward, ess)), dead.getName());
        }
        ess.broadcastTl(null, "essence.bounty.notify", "bountyClaimedBroadcast", new Object[] {killerUser.getDisplayName(),
            AdventureUtil.parsed(NumberUtil.displayCurrency(reward, ess)), dead.getName()});
    }
}
