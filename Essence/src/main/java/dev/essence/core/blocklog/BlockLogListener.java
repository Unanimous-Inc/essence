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
package dev.essence.core.blocklog;

import dev.essence.core.Essence;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.logging.Level;

/**
 * Records every completed block placement and break into the block log.
 *
 * <p>The handler runs at MONITOR after the other plugins have had their say and ignores cancelled events, so only a
 * change that actually happened is logged. The listener is registered only while the {@code blocklog} module is
 * enabled.</p>
 */
public final class BlockLogListener implements Listener {

    private final Essence ess;
    private final BlockLog blockLog;

    /**
     * Builds the listener around the running plugin and its block log.
     *
     * @param ess the plugin
     * @param blockLog the block log
     */
    public BlockLogListener(final Essence ess, final BlockLog blockLog) {
        this.ess = ess;
        this.blockLog = blockLog;
    }

    /**
     * Logs a block placement that was not cancelled.
     *
     * @param event the placement
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(final BlockPlaceEvent event) {
        log(event.getPlayer(), BlockEntry.Action.PLACE, event.getBlock().getLocation(), event.getBlock().getType().name());
    }

    /**
     * Logs a block break that was not cancelled.
     *
     * @param event the break
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        log(event.getPlayer(), BlockEntry.Action.BREAK, event.getBlock().getLocation(), event.getBlock().getType().name());
    }

    private void log(final Player player, final BlockEntry.Action action, final Location location, final String block) {
        try {
            this.blockLog.log(player.getUniqueId(), player.getName(), action, block, location);
        } catch (final RuntimeException refused) {
            this.ess.getLogger().log(Level.WARNING, "blocklog.yml refused the entry for " + player.getName()
                    + "'s " + action.name().toLowerCase(java.util.Locale.ENGLISH) + " of " + block + " at "
                    + location.getBlockX() + "," + location.getBlockY() + "," + location.getBlockZ() + ": "
                    + refused.getMessage(), refused);
        }
    }
}
