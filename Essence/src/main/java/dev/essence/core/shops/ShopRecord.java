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
package dev.essence.core.shops;

import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One chest shop: the chest it sits on, its owner, the item it sells and the price of one.
 *
 * <p>The definition is immutable; an edit replaces the snapshot the store serves with a new instance.</p>
 */
public final class ShopRecord {

    private final String id;
    private final UUID owner;
    private final String ownerName;
    private final ItemStack item;
    private final BigDecimal price;

    /**
     * Builds one chest shop.
     *
     * @param id        the location key the shop is stored under
     * @param owner     the owner's uuid
     * @param ownerName the owner's name at creation time
     * @param item      the item one purchase delivers
     * @param price     the asking price for one item
     */
    public ShopRecord(final String id, final UUID owner, final String ownerName, final ItemStack item,
                      final BigDecimal price) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName == null ? "" : ownerName;
        this.item = item;
        this.price = price;
    }

    public String getId() {
        return this.id;
    }

    public UUID getOwner() {
        return this.owner;
    }

    public String getOwnerName() {
        return this.ownerName;
    }

    public ItemStack getItem() {
        return this.item;
    }

    public BigDecimal getPrice() {
        return this.price;
    }
}
