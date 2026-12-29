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

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;

/** One custom spawner: the block it marks, the mob it spawns, the ticks between two spawns, its owner and its stack. */
public final class SpawnerEntry {

    private final String key;
    private final String world;
    private final int x;
    private final int y;
    private final int z;
    private final EntityType type;
    private final int interval;
    private final String owner;
    private final int stack;
    private final int tier;

    /**
     * Builds one entry.
     *
     * @param key the block's key, as {@link #keyOf(Location)} builds it
     * @param world the world name
     * @param x the block's x
     * @param y the block's y
     * @param z the block's z
     * @param type the mob spawned
     * @param interval the ticks between two spawns
     * @param owner the uuid of the player who placed the spawner, or an empty string when unknown
     * @param stack how many spawners the block holds, at least one
     */
    public SpawnerEntry(final String key, final String world, final int x, final int y, final int z,
                        final EntityType type, final int interval, final String owner, final int stack) {
        this(key, world, x, y, z, type, interval, owner, stack, 0);
    }

    /**
     * Builds one entry with its upgrade tier.
     *
     * @param key the block's key, as {@link #keyOf(Location)} builds it
     * @param world the world name
     * @param x the block's x
     * @param y the block's y
     * @param z the block's z
     * @param type the mob spawned
     * @param interval the ticks between two spawns
     * @param owner the uuid of the player who placed the spawner, or an empty string when unknown
     * @param stack how many spawners the block holds, at least one
     * @param tier the upgrade tier bought for the block, zero for none
     */
    public SpawnerEntry(final String key, final String world, final int x, final int y, final int z,
                        final EntityType type, final int interval, final String owner, final int stack,
                        final int tier) {
        this.key = key;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.type = type;
        this.interval = Math.max(1, interval);
        this.owner = owner == null ? "" : owner;
        this.stack = Math.max(1, stack);
        this.tier = Math.max(0, tier);
    }

    /**
     * Builds one entry holding a single spawner.
     *
     * @param key the block's key, as {@link #keyOf(Location)} builds it
     * @param world the world name
     * @param x the block's x
     * @param y the block's y
     * @param z the block's z
     * @param type the mob spawned
     * @param interval the ticks between two spawns
     * @param owner the uuid of the player who placed the spawner, or an empty string when unknown
     */
    public SpawnerEntry(final String key, final String world, final int x, final int y, final int z,
                        final EntityType type, final int interval, final String owner) {
        this(key, world, x, y, z, type, interval, owner, 1);
    }

    /**
     * The store key of the block a location names.
     *
     * @param location any location inside the block
     * @return the key, {@code world;x;y;z}
     */
    public static String keyOf(final Location location) {
        return location.getWorld().getName() + ';' + location.getBlockX() + ';' + location.getBlockY()
                + ';' + location.getBlockZ();
    }

    public String getKey() {
        return this.key;
    }

    public String getWorld() {
        return this.world;
    }

    public int getX() {
        return this.x;
    }

    public int getY() {
        return this.y;
    }

    public int getZ() {
        return this.z;
    }

    public EntityType getType() {
        return this.type;
    }

    public int getInterval() {
        return this.interval;
    }

    /** The uuid of the player who placed the spawner, or an empty string when unknown. */
    public String getOwner() {
        return this.owner;
    }

    /** How many spawners the block holds, at least one. */
    public int getStack() {
        return this.stack;
    }

    /** The upgrade tier bought for the block, zero for none. */
    public int getTier() {
        return this.tier;
    }

    /**
     * Where a spawn lands: just above the registered block, or null when the world is not loaded.
     *
     * @return the spawn point
     */
    public Location center() {
        final World bukkitWorld = Bukkit.getWorld(this.world);
        if (bukkitWorld == null) {
            return null;
        }
        return new Location(bukkitWorld, this.x + 0.5D, this.y + 1.0D, this.z + 0.5D);
    }
}
