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
package dev.essence.api.v2.services;

import org.bukkit.Location;
import org.bukkit.World;

/**
 * A spawn point recorded for a world, as five numbers that outlive the world being loaded.
 *
 * <p>It is deliberately not a {@link Location}: the file may name a spawn point for a world that is not loaded right
 * now, and a location bound to a world object cannot say that. {@link #toLocation(World)} binds it to the world a
 * caller is about to use it in.</p>
 */
public final class WorldSpawn {

    private final double x;
    private final double y;
    private final double z;
    private final double yaw;
    private final double pitch;

    /**
     * Records a spawn point.
     *
     * @param x the x coordinate
     * @param y the y coordinate
     * @param z the z coordinate
     * @param yaw the facing yaw in degrees, 0 when the file does not name one
     * @param pitch the facing pitch in degrees, 0 when the file does not name one
     */
    public WorldSpawn(final double x, final double y, final double z, final double yaw, final double pitch) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    /**
     * Gets the x coordinate.
     *
     * @return the x coordinate
     */
    public double x() {
        return this.x;
    }

    /**
     * Gets the y coordinate.
     *
     * @return the y coordinate
     */
    public double y() {
        return this.y;
    }

    /**
     * Gets the z coordinate.
     *
     * @return the z coordinate
     */
    public double z() {
        return this.z;
    }

    /**
     * Gets the facing yaw.
     *
     * @return the yaw in degrees
     */
    public double yaw() {
        return this.yaw;
    }

    /**
     * Gets the facing pitch.
     *
     * @return the pitch in degrees
     */
    public double pitch() {
        return this.pitch;
    }

    /**
     * Binds this spawn point to a world.
     *
     * @param world the world to place the spawn point in
     * @return the location
     */
    public Location toLocation(final World world) {
        return new Location(world, this.x, this.y, this.z, (float) this.yaw, (float) this.pitch);
    }

    @Override
    public String toString() {
        return "WorldSpawn{" + this.x + ", " + this.y + ", " + this.z + ", yaw=" + this.yaw + ", pitch=" + this.pitch + '}';
    }
}
