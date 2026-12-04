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
package dev.essence.core.spawn;

import dev.essence.core.api.IWarps;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.legacy.api.IEssence;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.Locale;

/**
 * Resolves the spawn location used by respawning, spawn-on-join and first-join teleports.
 *
 * <p>Spawn points are ordinary warps: a group name from the configuration is looked up as a
 * warp of that name, falling back to the warp named {@code spawn} and finally to the spawn
 * point of the first normal world. The old {@code spawn.yml} group storage is gone, so a
 * server that used {@code /setspawn <group>} should create a warp with the same name.
 */
public class SpawnLocations {
    public static final String DEFAULT_WARP = "spawn";

    private final transient IEssence ess;

    public SpawnLocations(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * @param group the group name from the configuration, or null for the default spawn
     * @return the spawn location for the group, never null
     */
    public Location getSpawn(final String group) {
        final Location groupWarp = findWarp(group);
        if (groupWarp != null) {
            return groupWarp;
        }

        final Location defaultWarp = findWarp(DEFAULT_WARP);
        if (defaultWarp != null) {
            return defaultWarp;
        }

        return getWorldSpawn();
    }

    private Location findWarp(final String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }

        final String key = name.toLowerCase(Locale.ENGLISH);
        final IWarps warps = ess.getWarps();
        if (!warps.isWarp(key)) {
            return null;
        }

        try {
            return warps.getWarp(key);
        } catch (final WarpNotFoundException ignored) {
            // The warp disappeared between the existence check and the read.
            return null;
        }
    }

    private Location getWorldSpawn() {
        for (final World world : ess.getServer().getWorlds()) {
            if (world.getEnvironment() != World.Environment.NORMAL) {
                continue;
            }
            return world.getSpawnLocation();
        }
        return ess.getServer().getWorlds().get(0).getSpawnLocation();
    }
}
