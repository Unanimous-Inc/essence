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
package dev.essence.core.warps;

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
 * Handles clicks on the warp menu's category and warp screens.
 *
 * <p>Runs at {@code LOWEST} so the menu cancels before anti-build hears about the click; a click another listener
 * already cancelled is dropped without an action.</p>
 */
public final class WarpMenuListener implements Listener {

    private final Essence ess;

    public WarpMenuListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(final InventoryClickEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof WarpMenu) || !(event.getWhoClicked() instanceof Player)) {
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
        final WarpMenu menu = (WarpMenu) holder;
        final int slot = event.getRawSlot();
        if (slot == WarpMenu.SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        if (slot == WarpMenu.SLOT_PREVIOUS) {
            reopen(player, menu, Math.max(0, menu.getPage() - 1));
            return;
        }
        if (slot == WarpMenu.SLOT_NEXT) {
            reopen(player, menu, menu.getPage() + 1);
            return;
        }
        if (slot >= menu.getIds().size()) {
            return;
        }
        final String id = menu.getIds().get(slot);
        if (menu.getView() == WarpMenu.View.CATEGORIES) {
            player.openInventory(WarpMenu.warps(this.ess, player, id, 0).getInventory());
            return;
        }
        final User user = this.ess.getUser(player);
        try {
            WarpTeleporter.requireUsable(this.ess, user, id);
            player.closeInventory();
            WarpTeleporter.teleport(this.ess, user, id);
        } catch (final TranslatableException refused) {
            user.sendTl(refused.getTlKey(), refused.getArgs());
        }
    }

    private void reopen(final Player player, final WarpMenu menu, final int page) {
        if (menu.getView() == WarpMenu.View.CATEGORIES) {
            player.openInventory(WarpMenu.categories(this.ess, player, page).getInventory());
        } else {
            player.openInventory(WarpMenu.warps(this.ess, player, menu.getCategory(), page).getInventory());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof WarpMenu) {
            event.setCancelled(true);
        }
    }
}
