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

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * One trade between two players. Both see the same window: the top two rows belong to
 * the first player, the next two to the second, and the bottom row holds the buttons.
 * Nothing changes hands until both players have confirmed the current contents.
 */
public final class TradeSession {

    public static final int SIZE = 54;
    public static final int OFFER_SLOTS = 18;
    public static final int FIRST_OFFER_START = 0;
    public static final int SECOND_OFFER_START = 18;
    public static final int FIRST_CONFIRM_SLOT = 45;
    public static final int CANCEL_SLOT = 49;
    public static final int SECOND_CONFIRM_SLOT = 53;

    private final Player first;
    private final Player second;
    private final Inventory inventory;
    private boolean firstConfirmed;
    private boolean secondConfirmed;
    private boolean finished;

    TradeSession(final Player first, final Player second) {
        this.first = first;
        this.second = second;
        this.inventory = Bukkit.createInventory(null, SIZE, "Trade");
    }

    public Player getFirst() {
        return first;
    }

    public Player getSecond() {
        return second;
    }

    public Inventory getInventory() {
        return inventory;
    }

    public boolean isFinished() {
        return finished;
    }

    void finish() {
        finished = true;
    }

    public boolean isFirst(final Player player) {
        return first.getUniqueId().equals(player.getUniqueId());
    }

    public Player other(final Player player) {
        return isFirst(player) ? second : first;
    }

    /** Whether this player may put items into, or take items out of, the given window slot. */
    public boolean ownsSlot(final Player player, final int rawSlot) {
        final int start = isFirst(player) ? FIRST_OFFER_START : SECOND_OFFER_START;
        return rawSlot >= start && rawSlot < start + OFFER_SLOTS;
    }

    public int confirmSlot(final Player player) {
        return isFirst(player) ? FIRST_CONFIRM_SLOT : SECOND_CONFIRM_SLOT;
    }

    public boolean isConfirmed(final Player player) {
        return isFirst(player) ? firstConfirmed : secondConfirmed;
    }

    void setConfirmed(final Player player, final boolean confirmed) {
        if (isFirst(player)) {
            firstConfirmed = confirmed;
        } else {
            secondConfirmed = confirmed;
        }
    }

    boolean bothConfirmed() {
        return firstConfirmed && secondConfirmed;
    }

    /** Clears both confirmations. Returns true when something actually changed. */
    boolean resetConfirmations() {
        if (!firstConfirmed && !secondConfirmed) {
            return false;
        }
        firstConfirmed = false;
        secondConfirmed = false;
        return true;
    }

    /** Empties one side's offer rows and hands the items to the caller. */
    List<ItemStack> takeOffer(final boolean ofFirst) {
        final List<ItemStack> items = new ArrayList<>();
        final int start = ofFirst ? FIRST_OFFER_START : SECOND_OFFER_START;
        for (int slot = start; slot < start + OFFER_SLOTS; slot++) {
            final ItemStack item = inventory.getItem(slot);
            if (item != null && item.getType() != Material.AIR) {
                items.add(item);
                inventory.setItem(slot, null);
            }
        }
        return items;
    }

    void refreshButtons() {
        inventory.setItem(FIRST_CONFIRM_SLOT, confirmItem(firstConfirmed));
        inventory.setItem(SECOND_CONFIRM_SLOT, confirmItem(secondConfirmed));
        inventory.setItem(CANCEL_SLOT, named(Material.BARRIER, ChatColor.RED + "Cancel trade"));
    }

    void open() {
        refreshButtons();
        first.openInventory(inventory);
        second.openInventory(inventory);
    }

    void close() {
        first.closeInventory();
        second.closeInventory();
    }

    private static ItemStack confirmItem(final boolean confirmed) {
        if (confirmed) {
            return named(Material.EMERALD_BLOCK, ChatColor.GREEN + "Confirmed");
        }
        return named(Material.EMERALD, ChatColor.YELLOW + "Click to confirm");
    }

    private static ItemStack named(final Material material, final String name) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            item.setItemMeta(meta);
        }
        return item;
    }
}
