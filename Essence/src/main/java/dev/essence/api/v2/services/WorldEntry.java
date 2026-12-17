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

import org.bukkit.World;

/**
 * What {@code worlds.yml} records about one world: what kind of world it is, how it would be generated, and the
 * settings it is held to.
 *
 * <p>This is the operator's record, not the server's state. A world listed here that the server has not loaded is
 * still listed - nothing in this type says the world exists right now - and a world the server has loaded that is not
 * listed here is a world Essence changes nothing about.</p>
 */
public final class WorldEntry {

    private final String name;
    private final World.Environment type;
    private final String generator;
    private final Long seed;
    private final Boolean keepSpawnLoaded;
    private final WorldSettings settings;

    /**
     * Records one world.
     *
     * @param name the world name as it is spelled in the file
     * @param type the kind of world this is, which is {@link World.Environment#NORMAL} when the file does not say
     * @param generator the generator the world would be created with, or null for the server's own generation
     * @param seed the seed the world would be created with, or null when the file does not name one
     * @param keepSpawnLoaded whether the world's spawn chunk is held loaded
     * @param settings the settings this world is held to
     */
    public WorldEntry(final String name, final World.Environment type, final String generator, final Long seed,
                      final boolean keepSpawnLoaded, final WorldSettings settings) {
        this(name, type, generator, seed, Boolean.valueOf(keepSpawnLoaded), settings);
    }

    /**
     * Records one world, with the spawn-chunk setting left out when the file does not name it.
     *
     * @param name the world name as it is spelled in the file
     * @param type the kind of world this is, which is {@link World.Environment#NORMAL} when the file does not say
     * @param generator the generator the world would be created with, or null for the server's own generation
     * @param seed the seed the world would be created with, or null when the file does not name one
     * @param keepSpawnLoaded whether the world's spawn chunk is held loaded, or null to leave it alone
     * @param settings the settings this world is held to
     */
    public WorldEntry(final String name, final World.Environment type, final String generator, final Long seed,
                      final Boolean keepSpawnLoaded, final WorldSettings settings) {
        this.name = name;
        this.type = type;
        this.generator = generator;
        this.seed = seed;
        this.keepSpawnLoaded = keepSpawnLoaded;
        this.settings = settings;
    }

    /**
     * Gets the world's name.
     *
     * @return the name as it is spelled in the file
     */
    public String name() {
        return this.name;
    }

    /**
     * Gets the kind of world this is.
     *
     * @return the environment the file names, or {@link World.Environment#NORMAL} when it names none
     */
    public World.Environment type() {
        return this.type;
    }

    /**
     * Gets the generator the world is recorded with.
     *
     * @return the generator name, or null when the world uses the server's own generation
     */
    public String generator() {
        return this.generator;
    }

    /**
     * Gets the seed the world is recorded with.
     *
     * @return the seed, or null when the file does not name one
     */
    public Long seed() {
        return this.seed;
    }

    /**
     * Gets the spawn-chunk setting as the file holds it.
     *
     * @return true or false as the file says, or null when it does not say
     */
    public Boolean keepSpawnLoadedSetting() {
        return this.keepSpawnLoaded;
    }

    /**
     * Returns whether this world's spawn chunk is held loaded.
     *
     * @return true when the file asks for it
     */
    public boolean keepSpawnLoaded() {
        return Boolean.TRUE.equals(this.keepSpawnLoaded);
    }

    /**
     * Gets the settings this world is held to.
     *
     * @return the settings, {@link WorldSettings#UNCHANGED} when the entry names none
     */
    public WorldSettings settings() {
        return this.settings;
    }

    @Override
    public String toString() {
        return "WorldEntry{name=" + this.name + ", type=" + this.type + ", generator=" + this.generator + ", seed="
                + this.seed + ", keep-spawn-loaded=" + this.keepSpawnLoaded + ", settings=" + this.settings + '}';
    }
}
