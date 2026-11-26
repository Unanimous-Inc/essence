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
package dev.essence.core.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/** Handles clicks, drags and closes for the synthetic menu inventories. */
public final class MenuListener implements Listener {

    private final MenuManager menus;

    public MenuListener(final MenuManager menus) {
        this.menus = menus;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(final InventoryClickEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof MenuHolder) || !(event.getWhoClicked() instanceof Player)) {
            return;
        }
        // MONITOR runs after other plugins, so this is the final word. A
        // desynced client still cannot move items because the server owns the
        // inventory and the click never reaches Bukkit's normal slot handling.
        final boolean alreadyCancelled = event.isCancelled();
        event.setCancelled(true);
        if (alreadyCancelled) {
            return;
        }
        final ClickType click = event.getClick();
        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT
                || click == ClickType.NUMBER_KEY || click == ClickType.DROP
                || click == ClickType.CONTROL_DROP || click == ClickType.MIDDLE) {
            return;
        }
        // Bottom inventory slots must never trigger a menu action.
        if (event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        menus.handleClick((Player) event.getWhoClicked(), (MenuHolder) holder, event.getRawSlot(), click);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder) {
            event.setCancelled(true);
        }
    }

    /** Return anything on the cursor to the player so closing a menu cannot lose items. */
    @EventHandler
    public void onInventoryClose(final InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder)
                || !(event.getPlayer() instanceof Player)) {
            return;
        }
        final Player player = (Player) event.getPlayer();
        final ItemStack cursor = player.getItemOnCursor();
        if (cursor == null || cursor.getType() == Material.AIR) {
            return;
        }
        player.setItemOnCursor(null);
        final Map<Integer, ItemStack> leftover = player.getInventory().addItem(cursor);
        for (final ItemStack stack : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), stack);
        }
    }
}
