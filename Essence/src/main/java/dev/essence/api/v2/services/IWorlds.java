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

import dev.essence.core.IConf;
import org.bukkit.World;

import java.util.Collections;
import java.util.Map;

/**
 * Provides access to the worlds Essence keeps a record of, the world it treats as this server's spawn world, and the
 * settings it reads for a world.
 *
 * <p>Worlds belong to the server: Essence does not create, load or unload one through this service. What it holds is
 * the operator's record <i>about</i> worlds, read from {@code plugins/Essence/worlds.yml}, and that record is empty on
 * every server without such a file - which is the state a server is in until its operator asks for something
 * world-specific.</p>
 *
 * <p>Every accessor is a default method that answers "nothing is configured", so an implementation compiled against an
 * older release keeps working and an absent file and an implementation that cannot answer read the same to a caller.
 * The answer a caller must never assume is a world: {@link #getDefaultWorldName()} being null means spawn resolution
 * is the server's own, not that the server has no spawn.</p>
 */
public interface IWorlds extends IConf {

    /**
     * Gets the worlds the file lists, keyed by the world name as it is spelled there.
     *
     * @return the entries, unmodifiable and empty when the file is absent or lists no world
     */
    default Map<String, WorldEntry> getEntries() {
        return Collections.emptyMap();
    }

    /**
     * Gets the entry for one world.
     *
     * @param worldName the world name as it is spelled in the file
     * @return the entry, or null when that world is not listed
     */
    default WorldEntry getEntry(final String worldName) {
        final Map<String, WorldEntry> entries = this.getEntries();
        return entries.get(worldName);
    }

    /**
     * Gets the world Essence treats as this server's spawn world.
     *
     * @return the world name, or null when the file is absent or names no default, in which case spawn resolution is
     *     exactly the server's own
     */
    default String getDefaultWorldName() {
        return null;
    }

    /**
     * Gets the settings configured for one world.
     *
     * @param worldName the world name as it is spelled in the file
     * @return the settings for that world, holding {@code UNCHANGED} for every value the file does not name; never null
     */
    default WorldSettings getSettings(final String worldName) {
        final WorldEntry entry = this.getEntry(worldName);
        return entry == null ? WorldSettings.UNCHANGED : entry.settings();
    }

    /**
     * Applies the settings this file names for a world to the world that is loaded.
     *
     * <p>Only what the file names is touched, so an unlisted world - and a listed world with no settings - keeps
     * every value its operator set. The default answers nothing so an implementation compiled against an older
     * release keeps working; a caller that cannot tell whether a setting was applied must not assume it was.</p>
     *
     * @param world the loaded world to apply to
     * @return whether anything was changed
     */
    default boolean apply(final World world) {
        return false;
    }
}
