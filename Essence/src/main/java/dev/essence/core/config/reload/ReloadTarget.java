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
package dev.essence.core.config.reload;

import dev.essence.core.config.ConfigCandidateException;

/**
 * One configuration file, or one small folder of them, that a reload can read and swap on its own.
 *
 * <p>{@link #read()} parses and validates the file into a candidate and must not touch what the plugin is running on:
 * a candidate that is refused leaves the running configuration exactly as it was. {@link #apply(Object)} is called
 * with that candidate on the server thread, one tick after the read, and returns how many entries moved.</p>
 *
 * @param <C> the candidate this target reads
 */
public interface ReloadTarget<C> {

    /**
     * Reads and validates one file into a candidate without touching the running configuration.
     *
     * @param <C> the candidate the target reads
     */
    @FunctionalInterface
    interface Reader<C> {
        C read() throws ConfigCandidateException;
    }

    /**
     * Makes a validated candidate the running configuration and reports what moved.
     *
     * @param <C> the candidate the target reads
     */
    @FunctionalInterface
    interface Applier<C> {
        ChangeCounts apply(C candidate);
    }

    /**
     * The name an admin types after {@code /essence reload}, which is the file's own name.
     *
     * @return the target's id
     */
    String id();

    /**
     * Parses and validates the file into a candidate, leaving the running configuration untouched.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file must not be swapped in, naming file, line and expectation
     */
    C read() throws ConfigCandidateException;

    /**
     * Makes a validated candidate the running configuration and reports what moved.
     *
     * @param candidate what {@link #read()} returned
     * @return how many entries the swap added, changed and removed
     */
    ChangeCounts apply(C candidate);
}
