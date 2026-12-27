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
package dev.essence.core.crates;

import org.bukkit.ChatColor;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One crate definition from {@code crates.yml}: its name, the key that opens it and its weighted loot table.
 */
public final class CrateDefinition {

    private final String id;
    private final String displayName;
    private final Material keyMaterial;
    private final String keyName;
    private final List<LootEntry> loot;

    /**
     * Creates a crate definition.
     *
     * @param id          the crate id, lowercase
     * @param displayName the crate's name with {@code &} colour codes
     * @param keyMaterial the item a key is made of
     * @param keyName     the key's name with {@code &} colour codes, or null to derive it from the crate name
     * @param loot        the weighted drops, at least one with a positive weight
     */
    public CrateDefinition(final String id, final String displayName, final Material keyMaterial, final String keyName,
            final List<LootEntry> loot) {
        this.id = id;
        this.displayName = displayName;
        this.keyMaterial = keyMaterial;
        this.keyName = keyName;
        this.loot = Collections.unmodifiableList(new ArrayList<>(loot));
    }

    /**
     * The crate id used in commands and stored on crate keys.
     *
     * @return the id
     */
    public String getId() {
        return this.id;
    }

    /**
     * The configured display name, still carrying its {@code &} colour codes.
     *
     * @return the raw display name
     */
    public String getDisplayName() {
        return this.displayName;
    }

    /**
     * The display name with its colour codes applied, for messages and inventory titles.
     *
     * @return the coloured display name
     */
    public String display() {
        return ChatColor.translateAlternateColorCodes('&', this.displayName);
    }

    /**
     * The item a key for this crate is made of.
     *
     * @return the key material
     */
    public Material getKeyMaterial() {
        return this.keyMaterial;
    }

    /**
     * The key's configured name, still carrying its {@code &} colour codes.
     *
     * @return the raw key name
     */
    public String getKeyName() {
        return this.keyName;
    }

    /**
     * The weighted drops in file order.
     *
     * @return the loot table
     */
    public List<LootEntry> getLoot() {
        return this.loot;
    }

    /**
     * The sum of every drop's weight.
     *
     * @return the total weight, at least one for a parsed crate
     */
    public int totalWeight() {
        int total = 0;
        for (final LootEntry entry : this.loot) {
            total += entry.getWeight();
        }
        return total;
    }

    /**
     * The chance a drop is rolled, as a percentage of the total weight.
     *
     * @param entry the drop
     * @return the chance in percent
     */
    public double chanceOf(final LootEntry entry) {
        final int total = this.totalWeight();
        return total <= 0 ? 0D : entry.getWeight() * 100D / total;
    }
}
