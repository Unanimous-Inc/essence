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
package dev.essence.core.market;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;

/**
 * Handles clicks on the market's browse and confirmation screens.
 *
 * <p>Runs at {@code LOWEST} so the screens cancel before anti-build hears about the click; a cancelled click is
 * dropped without an action.</p>
 */
public final class MarketListener implements Listener {

    private final Essence ess;

    public MarketListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(final InventoryClickEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof MarketMenu) || !(event.getWhoClicked() instanceof Player)) {
            return;
        }
        final boolean alreadyCancelled = event.isCancelled();
        event.setCancelled(true);
        if (alreadyCancelled) {
            return;
        }
        if (event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        final Player player = (Player) event.getWhoClicked();
        final MarketMenu menu = (MarketMenu) holder;
        final int slot = event.getRawSlot();
        if (menu.getView() == MarketMenu.View.BROWSE) {
            handleBrowse(player, menu, slot);
        } else {
            handleConfirm(player, menu, slot);
        }
    }

    private void handleBrowse(final Player player, final MarketMenu menu, final int slot) {
        if (slot == MarketMenu.SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        if (slot == MarketMenu.SLOT_PREVIOUS) {
            player.openInventory(MarketMenu.browse(this.ess, player, Math.max(0, menu.getPage() - 1)).getInventory());
            return;
        }
        if (slot == MarketMenu.SLOT_NEXT) {
            player.openInventory(MarketMenu.browse(this.ess, player, menu.getPage() + 1).getInventory());
            return;
        }
        if (slot >= menu.getIds().size()) {
            return;
        }
        final String id = menu.getIds().get(slot);
        final MarketEntry entry = this.ess.getMarket().get(id);
        if (entry == null) {
            player.openInventory(MarketMenu.browse(this.ess, player, menu.getPage()).getInventory());
            return;
        }
        if (!entry.isVisibleTo(player)) {
            return;
        }
        player.openInventory(MarketMenu.confirm(this.ess, player, entry).getInventory());
    }

    private void handleConfirm(final Player player, final MarketMenu menu, final int slot) {
        if (slot == MarketMenu.SLOT_CANCEL) {
            player.openInventory(MarketMenu.browse(this.ess, player, 0).getInventory());
            return;
        }
        if (slot != MarketMenu.SLOT_CONFIRM) {
            return;
        }
        final Market market = this.ess.getMarket();
        final MarketEntry entry = market.get(menu.getSelectedId());
        final User user = this.ess.getUser(player);
        if (entry == null) {
            user.sendTl("marketMissing", menu.getSelectedId());
            player.openInventory(MarketMenu.browse(this.ess, player, 0).getInventory());
            return;
        }
        try {
            market.buy(player, entry);
        } catch (final TranslatableException refused) {
            user.sendTl(refused.getTlKey(), refused.getArgs());
        }
        player.openInventory(MarketMenu.browse(this.ess, player, 0).getInventory());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MarketMenu) {
            event.setCancelled(true);
        }
    }
}
