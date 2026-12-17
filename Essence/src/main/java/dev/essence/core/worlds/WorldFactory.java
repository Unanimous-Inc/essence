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
package dev.essence.core.worlds;

import org.bukkit.World;
import org.bukkit.WorldCreator;

/**
 * How a world comes into being for {@link WorldLifecycle}.
 *
 * <p>It exists so the one path that makes a world can be exercised without a server making one: the production
 * implementation is a {@link WorldCreator}, and a test substitutes something that records what it was asked for. A
 * command whose success path is never run is a command nobody knows works.</p>
 */
@FunctionalInterface
public interface WorldFactory {

    /**
     * Creates a loaded world.
     *
     * @param name the world's name
     * @param environment the kind of world
     * @param seed the seed to create it with, or null to let the server choose
     * @return the world, or null when the server would not create one
     */
    World create(String name, World.Environment environment, Long seed);

    /**
     * The production factory: a world creator with the requested environment, generated structures and the seed when
     * one was named.
     *
     * @param name the world's name
     * @param environment the kind of world
     * @param seed the seed to create it with, or null to let the server choose
     * @return the world, or null when the server would not create one
     */
    static World withWorldCreator(final String name, final World.Environment environment, final Long seed) {
        final WorldCreator creator = new WorldCreator(name).environment(environment).generateStructures(true);
        if (seed != null) {
            creator.seed(seed);
        }
        return creator.createWorld();
    }
}
