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
package dev.essence.core.utils;

import org.bukkit.ChatColor;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Locale;

/**
 * Encodes an item stack for a mail attachment and produces its display label.
 */
public final class MailItemCodec {

    private MailItemCodec() {
    }

    /**
     * Encodes an item stack as a Base64 string.
     *
     * @param item the item stack to encode
     * @return the encoded item
     * @throws IOException when the item cannot be serialized
     */
    public static String encode(final ItemStack item) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (BukkitObjectOutputStream out = new BukkitObjectOutputStream(bytes)) {
            out.writeObject(item);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    /**
     * Decodes an item stack previously written by {@link #encode(ItemStack)}.
     *
     * @param encoded the encoded item
     * @return the decoded item stack
     * @throws IOException when the data cannot be read
     */
    public static ItemStack decode(final String encoded) throws IOException {
        final byte[] raw = Base64.getDecoder().decode(encoded);
        try (BukkitObjectInputStream in = new BukkitObjectInputStream(new ByteArrayInputStream(raw))) {
            return (ItemStack) in.readObject();
        } catch (final ClassNotFoundException | ClassCastException refused) {
            throw new IOException("the stored mail item could not be read", refused);
        }
    }

    /**
     * Builds the label shown for an attached item.
     *
     * @param item the attached item
     * @return the item's display label
     */
    public static String label(final ItemStack item) {
        final ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.getDisplayName() != null && !meta.getDisplayName().isEmpty()) {
            return ChatColor.stripColor(meta.getDisplayName());
        }
        final String name = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        if (name.isEmpty()) {
            return "Item";
        }
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
