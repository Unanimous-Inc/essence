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
package dev.essence.core.modules;

import java.util.List;

/**
 * One toggleable feature module: a stable config id and the {@code plugin.yml} commands it owns.
 *
 * <p>The config id is the key under {@code modules:} in {@code config.yml}, and the command names are the labels the
 * module answers to. A module registers its listeners, schedules its tasks and initialises its stores only while
 * {@link ModuleRegistry#isEnabled(String)} answers true for its id; a module that later ships as a new feature adds
 * its descriptor to the registry the same way the core modules do.</p>
 */
public interface FeatureModule {

    /**
     * The config id of the module, as the {@code modules:} section of {@code config.yml} spells it.
     *
     * @return the module id
     */
    String id();

    /**
     * The {@code plugin.yml} command names this module owns.
     *
     * @return the command names, empty when the module declares no commands
     */
    List<String> commands();
}
