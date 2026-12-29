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
package dev.essence.core.npcs;

/**
 * Turns a player name into the skin texture the NPC wears.
 *
 * <p>The shipped lookup asks Mojang's profile API off the main thread. A test installs its own answer, and a lookup
 * that cannot reach the API answers null so the NPC falls back to its entity type rather than failing to spawn.</p>
 */
@FunctionalInterface
public interface SkinLookup {

    /**
     * Resolves a player name to its skin texture.
     *
     * @param name the player name
     * @return the skin with its texture, or null when the name has none this server can read
     */
    NpcSkin lookup(String name);
}
