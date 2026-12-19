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
package dev.essence.core.trade;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Keeps a trade window honest: a player may only touch their own rows and the buttons. */
public final class TradeListener implements Listener {

    private final TradeManager trades;

    public TradeListener(final TradeManager trades) {
        this.trades = trades;
    }

    // HIGHEST, and not ignoring cancellations: the handler has to run in order to see a refusal and end the trade,
    // where a lower priority would have reached the confirmation before another plugin's cancel was recorded.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(final InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        final Player player = (Player) event.getWhoClicked();
        final TradeSession session = trades.sessionOf(player);
        if (session == null || session.isFinished()) {
            return;
        }

        final boolean inWindow = event.getClickedInventory() != null
                && event.getClickedInventory().equals(event.getView().getTopInventory());
        if (event.isCancelled()) {
            // Another plugin refused this click. A confirmation the trade cannot trust ends it, with both offers back
            // and both players told; anything else in the window is that plugin refusing one action, and the trade
            // stands where it was.
            if (inWindow && event.getRawSlot() == session.confirmSlot(player)) {
                trades.abortNeutral(session);
            }
            return;
        }
        if (!inWindow) {
            // A shift-click from the player's own inventory would drop items into the
            // window, and the other side's rows are not theirs to fill.
            if (event.isShiftClick() || event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
            }
            return;
        }

        final int slot = event.getRawSlot();
        if (slot == TradeSession.CANCEL_SLOT) {
            event.setCancelled(true);
            trades.abort(session, player);
            return;
        }
        if (slot == session.confirmSlot(player)) {
            event.setCancelled(true);
            trades.confirm(session, player);
            return;
        }
        // Collecting to the cursor sweeps up matching items from both sides of the window.
        if (!session.ownsSlot(player, slot) || event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }
        trades.touch(session);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(final InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        final Player player = (Player) event.getWhoClicked();
        final TradeSession session = trades.sessionOf(player);
        if (session == null || session.isFinished() || event.isCancelled()) {
            // A refused drag never happened, so the offer it would have changed is still the offer the players
            // confirmed.
            return;
        }
        for (final int slot : event.getRawSlots()) {
            if (slot < TradeSession.SIZE && !session.ownsSlot(player, slot)) {
                event.setCancelled(true);
                return;
            }
        }
        trades.touch(session);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(final InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player)) {
            return;
        }
        final Player player = (Player) event.getPlayer();
        final TradeSession session = trades.sessionOf(player);
        if (session == null || session.isFinished()) {
            return;
        }
        // Closing the window ends the trade; everything goes back to its owner.
        trades.abort(session, player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(final PlayerQuitEvent event) {
        final TradeSession session = trades.sessionOf(event.getPlayer());
        if (session != null) {
            trades.abort(session, event.getPlayer());
        }
        trades.forget(event.getPlayer().getUniqueId());
    }
}
