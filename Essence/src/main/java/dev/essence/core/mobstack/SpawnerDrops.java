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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Marks the mobs a spawner block spawns and rolls the loot table one of their deaths drops:
 * {@code mobstack.spawner.drops.<type>} lists {@code MATERIAL:count} or {@code MATERIAL:count:chance} entries, where
 * the chance is a percent and a missing one means always. An entry naming a material that is unknown or not an item
 * is refused with a warning and the rest of the table still rolls.
 */
public final class SpawnerDrops {

    /** The entity key marking a mob a spawner block spawned. */
    public static final NamespacedKey SPAWNED_KEY = new NamespacedKey("essence", "spawner-spawned");

    private SpawnerDrops() {
    }

    /**
     * Marks a spawned mob as a spawner block's, so its death rolls the loot table.
     *
     * @param entity the spawned mob
     */
    public static void tag(final Entity entity) {
        entity.getPersistentDataContainer().set(SPAWNED_KEY, PersistentDataType.BYTE, (byte) 1);
    }

    /**
     * Whether a mob was spawned by a spawner block.
     *
     * @param entity the mob
     * @return true when the spawner marked it
     */
    public static boolean isSpawnerMob(final Entity entity) {
        return entity.getPersistentDataContainer().has(SPAWNED_KEY, PersistentDataType.BYTE);
    }

    /**
     * Rolls the table of one spawner mob: each due entry becomes one item stack of its material and count.
     *
     * @param ess the plugin
     * @param type the mob's type
     * @param random the roll
     * @return the items the mob drops
     */
    public static List<ItemStack> roll(final Essence ess, final EntityType type, final Random random) {
        final List<ItemStack> rolled = new ArrayList<>();
        for (final String line : new SpawnerRules(ess).dropLines(type)) {
            final Drop drop = parse(ess, type, line);
            if (drop == null) {
                continue;
            }
            if (drop.chance() >= 100.0D || random.nextDouble() * 100.0D < drop.chance()) {
                rolled.add(new ItemStack(drop.material(), drop.count()));
            }
        }
        return rolled;
    }

    /**
     * Parses one table entry, refusing what is not a material with a count.
     *
     * @param ess the plugin, for the warning
     * @param type the mob the entry belongs to
     * @param line the configured entry
     * @return the parsed entry, or null when it was refused
     */
    static Drop parse(final Essence ess, final EntityType type, final String line) {
        final String[] parts = line == null ? new String[0] : line.trim().split(":");
        if (parts.length < 2 || parts.length > 3) {
            refuse(ess, type, line, "is not MATERIAL:count or MATERIAL:count:chance");
            return null;
        }
        final Material material = Material.matchMaterial(parts[0].trim().toUpperCase(Locale.ENGLISH));
        if (material == null || !material.isItem()) {
            refuse(ess, type, line, "names a material that is not an item");
            return null;
        }
        final int count = number(parts[1].trim(), -1);
        if (count < 1) {
            refuse(ess, type, line, "needs a count of one or more");
            return null;
        }
        final double chance = parts.length == 3 ? decimal(parts[2].trim(), -1.0D) : 100.0D;
        if (chance < 0.0D || chance > 100.0D) {
            refuse(ess, type, line, "needs a chance from 0 to 100");
            return null;
        }
        return new Drop(material, count, chance);
    }

    private static double decimal(final String text, final double fallback) {
        try {
            return Double.parseDouble(text);
        } catch (final NumberFormatException malformed) {
            return fallback;
        }
    }

    private static int number(final String text, final int fallback) {
        try {
            return Integer.parseInt(text);
        } catch (final NumberFormatException malformed) {
            return fallback;
        }
    }

    private static void refuse(final Essence ess, final EntityType type, final String line, final String reason) {
        ess.getLogger().warning("mobstack.spawner.drops." + type.name() + " entry '" + line + "' " + reason
                + "; it is skipped");
    }

    /** One parsed line of a spawner's loot table. */
    static final class Drop {

        private final Material material;
        private final int count;
        private final double chance;

        Drop(final Material material, final int count, final double chance) {
            this.material = material;
            this.count = count;
            this.chance = chance;
        }

        Material material() {
            return this.material;
        }

        int count() {
            return this.count;
        }

        double chance() {
            return this.chance;
        }
    }
}
