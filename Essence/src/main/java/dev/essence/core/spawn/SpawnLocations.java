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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Resolves the spawn location used by respawning, spawn-on-join and first-join teleports.
 *
 * <p>Spawn points are ordinary warps: a group name from the configuration is looked up as a
 * warp of that name, falling back to the warp named {@code spawn} and finally to the spawn
 * point of the first normal world. The old {@code spawn.yml} group storage is gone, so a
 * server that used {@code /setspawn <group>} should create a warp with the same name.</p>
 *
 * <p>A spawn warp set up for a world this server does not have is a refusal, not a miss. The warp
 * store cannot tell the two apart on its own - {@code getWarp} resolves the world and reads an
 * unloadable warp as absent - so such a warp used to fall through the chain and answer with
 * another world's spawn point, moving a player into a world nobody configured for them with no
 * message and no log line. Here it stops the chain instead: the world is named in the log, and the
 * caller is told to leave the player where the server itself would put them.</p>
 */
public class SpawnLocations {
    public static final String DEFAULT_WARP = "spawn";

    private final transient IEssence ess;
    /** Warps already reported as set up for a world that is not loaded, so one broken spawn logs once per load. */
    private final transient Set<String> reportedUnloadedWorlds = ConcurrentHashMap.newKeySet();

    public SpawnLocations(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * Resolves the spawn location of a group.
     *
     * @param group the group name from the configuration, or null for the default spawn
     * @return the spawn location for the group, or {@code null} when the warp it resolves to is set up for a world
     *     that is not loaded; the caller must then leave the player where the server itself would put them rather
     *     than answer with a spawn point from another world
     */
    public Location getSpawn(final String group) {
        for (final String warpName : new String[] {group, DEFAULT_WARP}) {
            final Location warp = this.readWarp(warpName);
            if (warp != null) {
                return warp;
            }

            if (this.isSetUpForAnUnloadedWorld(warpName)) {
                this.reportUnloadedWorld(group, warpName);
                return null;
            }
        }

        return this.getWorldSpawn();
    }

    private Location readWarp(final String name) {
        if (!this.isWarp(name)) {
            return null;
        }

        try {
            return this.ess.getWarps().getWarp(name.toLowerCase(Locale.ENGLISH));
        } catch (final WarpNotFoundException notResolvable) {
            // Either the warp was removed between the two reads or its world is not loaded; the caller asks
            // isSetUpForAnUnloadedWorld which of the two it was, and only the second one is a refusal.
            return null;
        }
    }

    private boolean isWarp(final String name) {
        return name != null && !name.isEmpty() && this.ess.getWarps().isWarp(name.toLowerCase(Locale.ENGLISH));
    }

    /**
     * @param name the warp name
     * @return true when the warp is stored but the world it is set up for is not loaded, which is a refusal rather
     *     than a warp that does not exist
     */
    private boolean isSetUpForAnUnloadedWorld(final String name) {
        if (!this.isWarp(name)) {
            return false;
        }

        try {
            this.ess.getWarps().getWarp(name.toLowerCase(Locale.ENGLISH));
            return false;
        } catch (final WarpNotFoundException notLoaded) {
            return true;
        }
    }

    /**
     * Names the warp, the group it was resolved for and the world in the log once per load, so an operator can see
     * which spawn is broken and why. The player-facing message is the asking command's to write, because the fix it
     * suggests differs per command.
     *
     * @param group the group the spawn was being resolved for, or null for the default spawn
     * @param warpName the warp whose world is not loaded
     */
    private void reportUnloadedWorld(final String group, final String warpName) {
        if (!this.reportedUnloadedWorlds.add(warpName.toLowerCase(Locale.ENGLISH))) {
            return;
        }

        final String origin = group == null || group.isEmpty() || group.equalsIgnoreCase(warpName)
                ? "the default spawn"
                : "group '" + group + "'";
        this.ess.getLogger().log(Level.WARNING, "The warp '" + warpName + "' behind " + origin
                + " is set up for world '" + this.getWarpWorld(warpName) + "', which is not loaded: players will not "
                + "be sent to spawn until that world is available.");
    }

    /** The world a warp is recorded in, with a fallback for a store that cannot name it. */
    private String getWarpWorld(final String warpName) {
        final IWarps warps = this.ess.getWarps();
        final String world = warps.getWarpWorld(warpName.toLowerCase(Locale.ENGLISH));
        return world == null || world.isEmpty() ? "unknown" : world;
    }

    private Location getWorldSpawn() {
        for (final World world : this.ess.getServer().getWorlds()) {
            if (world.getEnvironment() != World.Environment.NORMAL) {
                continue;
            }
            return world.getSpawnLocation();
        }
        return this.ess.getServer().getWorlds().get(0).getSpawnLocation();
    }
}
