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
package dev.essence.core.stats;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.logging.Level;

/**
 * Feeds the statistics store from the events that produce a counter: a death, a kill, a broken block and a session's
 * start and end.
 *
 * <p>Every handler is checked against {@code modules.stats.enabled} as well as the registration in {@code Essence},
 * so a module switched off by a config reload stops counting at once rather than on the next restart. A refused
 * write is logged and never thrown into the event, because the kill or the block break has already happened.</p>
 */
public final class StatsListener implements Listener {

    private final Essence ess;

    /**
     * Creates the listener.
     *
     * @param ess the plugin
     */
    public StatsListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(final PlayerDeathEvent event) {
        final Stats stats = this.stats();
        if (stats == null) {
            return;
        }
        final Player victim = event.getEntity();
        try {
            stats.recordDeath(victim.getUniqueId(), victim.getName());
            final Player killer = victim.getKiller();
            if (killer != null && !killer.getUniqueId().equals(victim.getUniqueId())) {
                stats.recordKill(killer.getUniqueId(), killer.getName());
            }
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        final Stats stats = this.stats();
        if (stats == null) {
            return;
        }
        try {
            stats.recordBlockMined(event.getPlayer().getUniqueId(), event.getPlayer().getName());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        final Stats stats = this.stats();
        if (stats != null) {
            stats.beginSession(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(final PlayerQuitEvent event) {
        final Stats stats = this.stats();
        if (stats != null) {
            stats.endSession(event.getPlayer().getUniqueId(), event.getPlayer().getName());
        }
    }

    private Stats stats() {
        final Stats stats = this.ess.getStats();
        return stats != null && this.ess.getModules().isEnabled(CoreModule.STATS) ? stats : null;
    }
}
