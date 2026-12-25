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
package dev.essence.core.holograms;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One floating-text hologram: where it is anchored and the lines it shows, top line first.
 *
 * <p>The definition is immutable; an edit replaces the snapshot the store serves with a new instance, so a reader
 * that took the previous definition never sees it half-changed.</p>
 */
public final class Hologram {

    private final String id;
    private final String world;
    private final double x;
    private final double y;
    private final double z;
    private final String permission;
    private final List<String> lines;

    /**
     * Builds one hologram definition.
     *
     * @param id         the lowercased id the hologram is stored under
     * @param world      the world name it is anchored in
     * @param x          the x coordinate of the top line
     * @param y          the y coordinate of the top line
     * @param z          the z coordinate of the top line
     * @param permission the node a viewer needs, or an empty string when everyone may see it
     * @param lines      the lines, top first
     */
    public Hologram(final String id, final String world, final double x, final double y, final double z,
                    final String permission, final List<String> lines) {
        this.id = id;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.permission = permission == null ? "" : permission.trim();
        this.lines = Collections.unmodifiableList(new ArrayList<>(lines));
    }

    public String getId() {
        return this.id;
    }

    public String getWorld() {
        return this.world;
    }

    public double getX() {
        return this.x;
    }

    public double getY() {
        return this.y;
    }

    public double getZ() {
        return this.z;
    }

    public String getPermission() {
        return this.permission;
    }

    public List<String> getLines() {
        return this.lines;
    }

    /**
     * Whether a player is allowed to see this hologram.
     *
     * @param player the viewer
     * @return true when the hologram states no permission, or the player holds it
     */
    public boolean isVisibleTo(final Player player) {
        return this.permission.isEmpty() || player.hasPermission(this.permission);
    }
}
