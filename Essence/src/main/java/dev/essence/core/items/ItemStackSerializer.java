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
package dev.essence.core.items;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/**
 * Public helper that round-trips an {@link ItemStack} to and from a YAML document.
 *
 * <p>Shared by the item factory, mail attachments and any other module that persists an item without losing its
 * meta: the item is written under a single {@code item} key using Bukkit's own configuration serialization.</p>
 */
public final class ItemStackSerializer {

    private ItemStackSerializer() {
    }

    /**
     * Serializes an item stack to YAML text.
     *
     * @param item the item to serialize
     * @return the YAML document
     */
    public static String toYaml(final ItemStack item) {
        final YamlConfiguration config = new YamlConfiguration();
        config.set("item", item);
        return config.saveToString();
    }

    /**
     * Reads an item stack written by {@link #toYaml(ItemStack)}.
     *
     * @param yaml the YAML document
     * @return the item, or null when the document carries no item
     * @throws IllegalArgumentException when the YAML cannot be parsed
     */
    public static ItemStack fromYaml(final String yaml) {
        final YamlConfiguration config = new YamlConfiguration();
        try {
            config.loadFromString(yaml);
        } catch (final InvalidConfigurationException refused) {
            throw new IllegalArgumentException("the stored item is not valid YAML: " + refused.getMessage(), refused);
        }
        return config.getItemStack("item");
    }
}
