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
package dev.essence.core.blocklog;

import org.bukkit.Location;

import java.util.UUID;

/** One block change: who placed or broke which block, where and when. */
public final class BlockEntry {

    /** What happened to the block. */
    public enum Action {
        PLACE,
        BREAK
    }

    private final long time;
    private final UUID player;
    private final String playerName;
    private final Action action;
    private final String block;
    private final String world;
    private final int x;
    private final int y;
    private final int z;

    public BlockEntry(final long time, final UUID player, final String playerName, final Action action,
            final String block, final String world, final int x, final int y, final int z) {
        this.time = time;
        this.player = player;
        this.playerName = playerName == null ? "" : playerName;
        this.action = action;
        this.block = block;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public long getTime() {
        return this.time;
    }

    public UUID getPlayer() {
        return this.player;
    }

    public String getPlayerName() {
        return this.playerName;
    }

    public Action getAction() {
        return this.action;
    }

    public String getBlock() {
        return this.block;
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

    public boolean isPlace() {
        return this.action == Action.PLACE;
    }

    public boolean isBreak() {
        return this.action == Action.BREAK;
    }

    /** The coordinates as a location in the entry's world, or null when that world is not loaded. */
    public Location toLocation() {
        final org.bukkit.World bukkitWorld = org.bukkit.Bukkit.getWorld(this.world);
        return bukkitWorld == null ? null : new Location(bukkitWorld, this.x, this.y, this.z);
    }
}
