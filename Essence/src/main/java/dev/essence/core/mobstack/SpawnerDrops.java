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

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;


/**
 * Marks the mobs a spawner block spawns so their deaths roll the spawner's loot table.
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
}
