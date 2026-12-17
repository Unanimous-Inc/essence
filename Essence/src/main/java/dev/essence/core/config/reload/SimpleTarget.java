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
 * A target built from the two calls a store already offers, so a registration reads as the file it covers.
 *
 * @param <C> the candidate the target reads
 */
final class SimpleTarget<C> implements ReloadTarget<C> {
    private final String id;
    private final ReloadTarget.Reader<C> reader;
    private final ReloadTarget.Applier<C> applier;

    SimpleTarget(final String id, final ReloadTarget.Reader<C> reader, final ReloadTarget.Applier<C> applier) {
        this.id = id;
        this.reader = reader;
        this.applier = applier;
    }

    @Override
    public String id() {
        return this.id;
    }

    @Override
    public C read() throws ConfigCandidateException {
        return this.reader.read();
    }

    @Override
    public ChangeCounts apply(final C candidate) {
        return this.applier.apply(candidate);
    }
}
