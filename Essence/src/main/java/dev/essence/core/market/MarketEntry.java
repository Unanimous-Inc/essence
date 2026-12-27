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

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One market listing: the item for sale, its price, its seller, when it expires and who may see it.
 *
 * <p>The definition is immutable; an edit replaces the snapshot the store serves with a new instance.</p>
 */
public final class MarketEntry {

    private final String id;
    private final UUID seller;
    private final String sellerName;
    private final ItemStack item;
    private final BigDecimal price;
    private final long listedAt;
    private final long expiresAt;
    private final String permission;

    /**
     * Builds one market listing.
     *
     * @param id         the id the listing is stored under
     * @param seller     the seller's uuid
     * @param sellerName the seller's name at listing time
     * @param item       the item being sold
     * @param price      the asking price
     * @param listedAt   when the listing was created, in milliseconds
     * @param expiresAt  when the listing expires, in milliseconds
     * @param permission the node a viewer needs, or an empty string when everyone may see it
     */
    public MarketEntry(final String id, final UUID seller, final String sellerName, final ItemStack item,
                       final BigDecimal price, final long listedAt, final long expiresAt, final String permission) {
        this.id = id;
        this.seller = seller;
        this.sellerName = sellerName == null ? "" : sellerName;
        this.item = item;
        this.price = price;
        this.listedAt = listedAt;
        this.expiresAt = expiresAt;
        this.permission = permission == null ? "" : permission.trim();
    }

    public String getId() {
        return this.id;
    }

    public UUID getSeller() {
        return this.seller;
    }

    public String getSellerName() {
        return this.sellerName;
    }

    public ItemStack getItem() {
        return this.item;
    }

    public BigDecimal getPrice() {
        return this.price;
    }

    public long getListedAt() {
        return this.listedAt;
    }

    public long getExpiresAt() {
        return this.expiresAt;
    }

    public String getPermission() {
        return this.permission;
    }

    /**
     * Whether the listing has run out of time at a given moment.
     *
     * @param now the current time, in milliseconds
     * @return true when the expiry instant has passed
     */
    public boolean isExpired(final long now) {
        return now >= this.expiresAt;
    }

    /**
     * Whether a player may see this listing.
     *
     * @param player the viewer
     * @return true when the listing states no permission, or the player holds it
     */
    public boolean isVisibleTo(final Player player) {
        return this.permission.isEmpty() || player.hasPermission(this.permission);
    }
}
