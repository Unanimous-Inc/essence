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
package dev.essence.core.enchants;

import dev.essence.core.Essence;
import dev.essence.legacy.provider.PersistentDataProvider;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores custom enchantments on an item and shows them in its lore.
 *
 * <p>The enchantments travel in the item's persistent data as {@code id:level;id:level}, so they survive a rename, a
 * lore edit or an inventory hop. Every apply rewrites the enchantment lore lines from the stored map, after dropping
 * any line that belongs to a known enchantment, so applying a second level or another enchantment never duplicates a
 * line.</p>
 */
public final class EnchantItem {

    private static final String KEY = "essence_enchants";
    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

    private EnchantItem() {
    }

    /**
     * Builds an enchanted book carrying a custom enchantment at a level.
     *
     * @param ess      the plugin, for the persistent data key
     * @param enchants the store, for the lore names
     * @param enchant  the enchantment
     * @param level    the level
     * @return the book
     */
    public static ItemStack book(final Essence ess, final Enchants enchants, final CustomEnchantment enchant,
            final int level) {
        final ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        apply(ess, enchants, book, enchant, level);
        return book;
    }

    /**
     * Reads the custom enchantments stored on an item.
     *
     * @param ess  the plugin, for the persistent data key
     * @param item the item, possibly null
     * @return the enchantment ids mapped to their levels, in stored order
     */
    public static Map<String, Integer> read(final Essence ess, final ItemStack item) {
        final Map<String, Integer> result = new LinkedHashMap<>();
        final String raw = readRaw(ess, item);
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        for (final String part : raw.split(";")) {
            final int separator = part.indexOf(':');
            if (separator <= 0 || separator == part.length() - 1) {
                continue;
            }
            try {
                result.put(part.substring(0, separator), Integer.valueOf(Integer.parseInt(part.substring(separator + 1))));
            } catch (final NumberFormatException ignored) {
                // A malformed pair from an older edit is dropped rather than failing the whole item.
            }
        }
        return result;
    }

    /**
     * Reads one enchantment's stored level on an item.
     *
     * @param ess  the plugin, for the persistent data key
     * @param item the item
     * @param id   the enchantment id
     * @return the stored level, or 0 when the item does not carry it
     */
    public static int levelOf(final Essence ess, final ItemStack item, final String id) {
        final Integer level = read(ess, item).get(id);
        return level == null ? 0 : level.intValue();
    }

    /**
     * Stamps an enchantment onto an item and rewrites its enchantment lore lines.
     *
     * @param ess      the plugin, for the persistent data key
     * @param enchants the store, for the lore names
     * @param item     the item to change
     * @param enchant  the enchantment
     * @param level    the level to store
     */
    public static void apply(final Essence ess, final Enchants enchants, final ItemStack item,
            final CustomEnchantment enchant, final int level) {
        final Map<String, Integer> applied = read(ess, item);
        applied.put(enchant.getId(), Integer.valueOf(level));
        writeRaw(ess, item, serialize(applied));
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        final List<String> lore = meta.getLore() == null ? new ArrayList<String>() : new ArrayList<>(meta.getLore());
        lore.removeIf(line -> isEnchantLine(enchants, line));
        lore.addAll(render(enchants, applied));
        meta.setLore(lore);
        item.setItemMeta(meta);
    }

    /**
     * The roman numeral shown after an enchantment name.
     *
     * @param level the level
     * @return the numeral, or the plain number above ten
     */
    public static String roman(final int level) {
        if (level >= 1 && level <= ROMAN.length) {
            return ROMAN[level - 1];
        }
        return String.valueOf(level);
    }

    private static List<String> render(final Enchants enchants, final Map<String, Integer> applied) {
        final List<String> lines = new ArrayList<>();
        for (final Map.Entry<String, Integer> entry : applied.entrySet()) {
            final CustomEnchantment definition = enchants.get(entry.getKey());
            if (definition == null) {
                continue;
            }
            lines.add(definition.display() + " " + ChatColor.GRAY + roman(entry.getValue().intValue()));
        }
        return lines;
    }

    private static boolean isEnchantLine(final Enchants enchants, final String line) {
        final String plainLine = ChatColor.stripColor(line);
        for (final CustomEnchantment definition : enchants.all().values()) {
            final String prefix = ChatColor.stripColor(definition.display()) + " ";
            if (plainLine.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String serialize(final Map<String, Integer> applied) {
        final StringBuilder builder = new StringBuilder();
        for (final Map.Entry<String, Integer> entry : applied.entrySet()) {
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(entry.getKey()).append(':').append(entry.getValue());
        }
        return builder.toString();
    }

    private static String readRaw(final Essence ess, final ItemStack item) {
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

    private static void writeRaw(final Essence ess, final ItemStack item, final String value) {
        final PersistentDataProvider data = ess.provider(PersistentDataProvider.class);
        if (data != null) {
            data.set(item, KEY, value);
            return;
        }
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        meta.getPersistentDataContainer().set(new NamespacedKey(ess, KEY), PersistentDataType.STRING, value);
        item.setItemMeta(meta);
    }
}
