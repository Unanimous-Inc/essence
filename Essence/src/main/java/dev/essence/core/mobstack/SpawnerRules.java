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
import dev.essence.core.Settings;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Location;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;

/**
 * The {@code mobstack.spawner} rules one spawner cycle reads: how many mobs it spawns, how far out they land, the
 * most alive around it, whether they are held inside that radius, and the per-world and per-region switches.
 */
public final class SpawnerRules {

    /** Mobs one cycle spawns when {@code spawn-count} is unset. */
    public static final int DEFAULT_COUNT = 1;
    /** Blocks a spawned mob may land from the block when {@code radius} is unset; zero puts it on the block. */
    public static final double DEFAULT_RADIUS = 0.0D;
    /** Most mobs alive around one spawner when {@code max-mobs} is unset. */
    public static final int DEFAULT_MAX_MOBS = 16;

    private final Essence ess;

    /**
     * Reads the rules off the live config.
     *
     * @param ess the plugin
     */
    public SpawnerRules(final Essence ess) {
        this.ess = ess;
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** The mobs one cycle spawns, at least one. */
    public int count() {
        return Math.max(1, this.config().getInt("mobstack.spawner.spawn-count", DEFAULT_COUNT));
    }

    /** How far from the block a spawned mob may land, in blocks. */
    public double radius() {
        return Math.max(0.0D, this.config().getDouble("mobstack.spawner.radius", DEFAULT_RADIUS));
    }

    /** The most mobs of the spawner's type alive around it before it stops, or 0 for no limit. */
    public int maxMobs() {
        return Math.max(0, this.config().getInt("mobstack.spawner.max-mobs", DEFAULT_MAX_MOBS));
    }

    /** Whether a spawned mob is held inside the radius. */
    public boolean contained() {
        return this.config().getBoolean("mobstack.spawner.contained", false);
    }

    /**
     * Whether a spawner at a location may run: its world is not switched to false and the first region box holding
     * the block does not refuse it.
     *
     * @param at the spawner's block
     * @return true when the switches allow the spawner
     */
    public boolean allows(final Location at) {
        final World world = at.getWorld();
        if (world == null) {
            return false;
        }
        final EssenceConfiguration config = this.config();
        if (!config.getBoolean("mobstack.spawner.worlds." + world.getName(), true)) {
            return false;
        }
        final CommentedConfigurationNode regions = config.getSection("mobstack.spawner.regions");
        if (regions == null) {
            return true;
        }
        for (final Object key : regions.childrenMap().keySet()) {
            final String path = "mobstack.spawner.regions." + key;
            if (!world.getName().equals(config.getString(path + ".world", ""))) {
                continue;
            }
            if (at.getBlockX() < config.getInt(path + ".min-x", 0)
                    || at.getBlockY() < config.getInt(path + ".min-y", 0)
                    || at.getBlockZ() < config.getInt(path + ".min-z", 0)
                    || at.getBlockX() > config.getInt(path + ".max-x", 0)
                    || at.getBlockY() > config.getInt(path + ".max-y", 0)
                    || at.getBlockZ() > config.getInt(path + ".max-z", 0)) {
                continue;
            }
            return config.getBoolean(path + ".allow", true);
        }
        return true;
    }
}
