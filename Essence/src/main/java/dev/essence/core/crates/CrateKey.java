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

import dev.essence.core.Essence;
import dev.essence.legacy.provider.PersistentDataProvider;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Builds and identifies crate key items.
 *
 * <p>A key carries its crate's id in the item's persistent data under the {@code crate_key} key, so it survives a
 * rename, a lore edit or an inventory hop and two crates never accept each other's keys. The name is set from the
 * crate's configured {@code key.name} with its {@code &} colour codes applied.</p>
 */
public final class CrateKey {

    private static final String KEY = "crate_key";

    private CrateKey() {
    }

    /**
     * Builds one key item for a crate.
     *
     * @param ess   the plugin, for the persistent data key
     * @param crate the crate the key opens
     * @return the key stack
     */
    public static ItemStack create(final Essence ess, final CrateDefinition crate) {
        final ItemStack stack = new ItemStack(crate.getKeyMaterial());
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', crate.getKeyName()));
            stack.setItemMeta(meta);
        }
        final PersistentDataProvider data = ess.provider(PersistentDataProvider.class);
        if (data != null) {
            data.set(stack, KEY, crate.getId());
        } else {
            final ItemMeta direct = stack.getItemMeta();
            if (direct != null) {
                direct.getPersistentDataContainer().set(new NamespacedKey(ess, KEY), PersistentDataType.STRING, crate.getId());
                stack.setItemMeta(direct);
            }
        }
        return stack;
    }

    /**
     * Reads the crate id a key belongs to.
     *
     * @param ess  the plugin, for the persistent data key
     * @param item the item in hand, possibly null
     * @return the crate id, or null when the item is not a crate key
     */
    public static String crateIdOf(final Essence ess, final ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return null;
        }
        final PersistentDataProvider data = ess.provider(PersistentDataProvider.class);
        if (data != null) {
            return data.getString(item, KEY);
        }
        if (!item.hasItemMeta()) {
            return null;
        }
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }
        return meta.getPersistentDataContainer().get(new NamespacedKey(ess, KEY), PersistentDataType.STRING);
    }
}
