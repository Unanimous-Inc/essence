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
package dev.essence.core.quests;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.logging.Level;

/**
 * Feeds the quest store from the events that count toward an objective: a broken block, a killed mob and a move that
 * lands inside a configured place.
 *
 * <p>Every handler is checked against {@code modules.quests.enabled} as well as the registration in {@code Essence},
 * so a module switched off by a config reload stops counting at once rather than on the next restart. A refused write
 * is logged and never thrown into the event, because the block break or the kill has already happened.</p>
 */
public final class QuestsListener implements Listener {

    private final Essence ess;

    /**
     * Creates the listener.
     *
     * @param ess the plugin
     */
    public QuestsListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        final Quests quests = this.quests();
        if (quests == null) {
            return;
        }
        try {
            quests.handleBreak(event.getPlayer(), event.getBlock().getType());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(final EntityDeathEvent event) {
        final Quests quests = this.quests();
        if (quests == null) {
            return;
        }
        final Player killer = event.getEntity().getKiller();
        if (killer == null || killer.getUniqueId().equals(event.getEntity().getUniqueId())) {
            return;
        }
        try {
            quests.handleKill(killer, event.getEntity().getType());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(final PlayerMoveEvent event) {
        final Quests quests = this.quests();
        if (quests == null) {
            return;
        }
        final Location from = event.getFrom();
        final Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        if (from.getWorld() != null && from.getWorld().equals(to.getWorld())
                && from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        try {
            quests.handleMove(event.getPlayer(), to);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    private Quests quests() {
        final Quests quests = this.ess.getQuests();
        return quests != null && this.ess.getModules().isEnabled(CoreModule.QUESTS) ? quests : null;
    }
}
