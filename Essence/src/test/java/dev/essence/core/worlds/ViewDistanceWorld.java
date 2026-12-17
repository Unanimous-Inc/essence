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

import org.bukkit.WorldCreator;
import org.mockbukkit.mockbukkit.world.WorldMock;

/**
 * A mock world that remembers its view distance.
 *
 * <p>mockbukkit 4.76.1 leaves {@code getViewDistance} and {@code setViewDistance} unimplemented, and an unimplemented
 * operation is a {@code TestAbortedException}: the case is reported SKIPPED and a build that runs none of it is still
 * green. A per-world settings test needs exactly those two methods, so this world stores the value the server would.
 * Every other setting is implemented by {@link WorldMock} itself.</p>
 */
public final class ViewDistanceWorld extends WorldMock {

    /** The value the world reports until a setting changes it. */
    public static final int DEFAULT_VIEW_DISTANCE = 10;

    private int viewDistance = DEFAULT_VIEW_DISTANCE;

    /**
     * Creates a world with a name the server can resolve it by.
     *
     * @param name the world's name
     */
    public ViewDistanceWorld(final String name) {
        super(new WorldCreator(name));
    }

    @Override
    public int getViewDistance() {
        return this.viewDistance;
    }

    @Override
    public void setViewDistance(final int distance) {
        this.viewDistance = distance;
    }
}
