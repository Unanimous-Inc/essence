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
package dev.essence.core.pvp;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.claims.Claim;
import dev.essence.core.claims.Claims;
import dev.essence.core.modules.CoreModule;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/**
 * Cancels player-versus-player damage where PvP is off: a claim's own flag decides inside a claim, the world's toggle
 * decides anywhere else, and a holder of {@code essence.pvp.bypass} always hits.
 */
public final class PvpListener implements Listener {

    private static final String BYPASS = "essence.pvp.bypass";

    private final Essence ess;

    public PvpListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(final EntityDamageByEntityEvent event) {
        if (event.isCancelled() || !this.ess.getModules().isEnabled(CoreModule.PVP)) {
            return;
        }
        final Entity victimEntity = event.getEntity();
        if (!(victimEntity instanceof Player)) {
            return;
        }
        final Player victim = (Player) victimEntity;
        final Player attacker = attackerOf(event.getDamager());
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        if (attacker.hasPermission(BYPASS)) {
            return;
        }
        if (this.allowedAt(victim)) {
            return;
        }
        event.setCancelled(true);
        final User user = this.ess.getUser(attacker);
        user.sendTl("pvpDisabled");
    }

    private boolean allowedAt(final Player victim) {
        if (this.ess.getModules().isEnabled(CoreModule.CLAIMS)) {
            final Claims claims = this.ess.getClaims();
            if (claims != null) {
                final Claim claim = claims.at(victim.getLocation());
                if (claim != null) {
                    return claim.isPvpAllowed();
                }
            }
        }
        return this.ess.getPvp().isAllowed(victim.getWorld().getName());
    }

    private static Player attackerOf(final Entity damager) {
        if (damager instanceof Player) {
            return (Player) damager;
        }
        if (damager instanceof Projectile) {
            final Object shooter = ((Projectile) damager).getShooter();
            if (shooter instanceof Player) {
                return (Player) shooter;
            }
        }
        return null;
    }
}
