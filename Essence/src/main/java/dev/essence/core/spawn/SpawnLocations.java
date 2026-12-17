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

import dev.essence.api.v2.services.IWorlds;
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
 *
 * <p>{@code default-world} in {@code worlds.yml} is consulted first, and it settles which world
 * spawn is in rather than adding another fallback to the chain. Once an operator names a default
 * world, the default spawn warp may only answer while it points into that world; a warp pointing
 * out of it means two settings disagree, so the default world's own spawn point is used and the
 * disagreement is named once in the log. A default world that is not loaded is a refusal like any
 * other - the world is named and the caller leaves the player alone. With no {@code default-world}
 * set, which is the state of every server without the file and of every file that does not name
 * one, resolution below is exactly what it was.</p>
 */
public class SpawnLocations {
    public static final String DEFAULT_WARP = "spawn";

    private final transient IEssence ess;
    /** Warps already reported as set up for a world that is not loaded, so one broken spawn logs once per load. */
    private final transient Set<String> reportedUnloadedWorlds = ConcurrentHashMap.newKeySet();
    /** Default-world problems already reported, so one broken default world logs once per load rather than per player. */
    private final transient Set<String> reportedDefaultWorld = ConcurrentHashMap.newKeySet();

    public SpawnLocations(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * Resolves the spawn location of a group.
     *
     * @param group the group name from the configuration, or null for the default spawn
     * @return the spawn location for the group, or {@code null} when the world the spawn belongs to is not loaded -
     *     the warp's world, or the {@code default-world} in {@code worlds.yml}; the caller must then leave the player
     *     where the server itself would put them rather than answer with a spawn point from another world
     */
    public Location getSpawn(final String group) {
        for (final String warpName : new String[] {group, DEFAULT_WARP}) {
            final Location warp = this.readWarp(warpName);
            if (warp != null) {
                if (!DEFAULT_WARP.equalsIgnoreCase(warpName) || this.isInTheDefaultWorld(warp)) {
                    return warp;
                }

                this.reportSpawnWarpOutsideTheDefaultWorld(warp.getWorld().getName());
                return this.getDefaultWorldSpawn();
            }

            if (this.isSetUpForAnUnloadedWorld(warpName)) {
                this.reportUnloadedWorld(group, warpName);
                return null;
            }
        }

        if (this.getDefaultWorldName() != null) {
            return this.getDefaultWorldSpawn();
        }

        return this.getWorldSpawn();
    }

    /**
     * @param location a warp's resolved location
     * @return true when no default world is set, or when the location is in it
     */
    private boolean isInTheDefaultWorld(final Location location) {
        final String defaultWorld = this.getDefaultWorldName();
        return defaultWorld == null || location.getWorld() == null
                || defaultWorld.equals(location.getWorld().getName());
    }

    /**
     * @return the world {@code worlds.yml} names as this server's default, or null when it names none
     */
    private String getDefaultWorldName() {
        final IWorlds worlds = this.ess.getWorlds();
        return worlds == null ? null : worlds.getDefaultWorldName();
    }

    /**
     * Resolves the spawn point of the configured default world.
     *
     * @return that world's spawn location, or null when the world is not loaded; the caller must then leave the player
     *     where the server itself would put them rather than answer with another world's spawn point
     */
    private Location getDefaultWorldSpawn() {
        final String worldName = this.getDefaultWorldName();
        if (worldName == null) {
            return null;
        }
        final World world = this.ess.getServer().getWorld(worldName);
        if (world == null) {
            this.reportDefaultWorldNotLoaded(worldName);
            return null;
        }

        return world.getSpawnLocation();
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

    /**
     * Names the spawn warp and the default world it disagrees with once per load, so an operator can see which of the
     * two settings to change.
     *
     * @param warpWorld the world the spawn warp is set up for
     */
    private void reportSpawnWarpOutsideTheDefaultWorld(final String warpWorld) {
        final String defaultWorld = this.getDefaultWorldName();
        if (!this.reportedDefaultWorld.add("disagreement:" + defaultWorld + ':' + warpWorld)) {
            return;
        }

        this.ess.getLogger().log(Level.WARNING, "The warp '" + DEFAULT_WARP + "' is set up for world '" + warpWorld
                + "', but worlds.yml names '" + defaultWorld + "' as the default world: spawn uses " + defaultWorld
                + "'s spawn point until the warp and the default world agree.");
    }

    /**
     * Names a default world that is not loaded once per load, so an operator can see why nobody is being sent to spawn.
     *
     * @param worldName the world {@code worlds.yml} names as the default, or null when it names one that cannot be read
     */
    private void reportDefaultWorldNotLoaded(final String worldName) {
        if (!this.reportedDefaultWorld.add("unloaded:" + worldName)) {
            return;
        }

        this.ess.getLogger().log(Level.WARNING, "worlds.yml names '" + worldName + "' as the default world, which is not "
                + "loaded: players will not be sent to spawn until that world is available.");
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
