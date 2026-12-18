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
package dev.essence.core.monitoring;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

/**
 * The random name one install reports itself under.
 *
 * <p>It stands where a hostname usually would, so the dashboard can tell two servers apart without learning which
 * server it is looking at. It is a random UUID written to the plugin's own data folder on first use, and it is never
 * derived from the hostname, the address or anything belonging to a player.</p>
 */
final class InstallIdentity {

    static final String FILE_NAME = "install-id.txt";

    private InstallIdentity() {
    }

    /**
     * The id this install reports under, creating it on first use.
     *
     * @param dataFolder the plugin's data folder
     * @return a UUID string
     */
    static String resolve(final File dataFolder) {
        final File file = new File(dataFolder, FILE_NAME);
        if (file.isFile()) {
            try {
                final String stored = asUuid(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                if (stored != null) {
                    return stored;
                }
            } catch (final IOException unreadable) {
                // Falls through to a new id, which is written below like a first one.
            }
        }
        final String generated = UUID.randomUUID().toString();
        try {
            //noinspection ResultOfMethodCallIgnored
            dataFolder.mkdirs();
            Files.write(file.toPath(), generated.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException unwritable) {
            // A server that will not take the file still reports under an id for this run; it changes on the next
            // start, which costs a second group in the dashboard and nothing else.
        }
        return generated;
    }

    private static String asUuid(final String candidate) {
        if (candidate == null) {
            return null;
        }
        final String value = candidate.trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            UUID.fromString(value);
        } catch (final IllegalArgumentException notAnId) {
            return null;
        }
        return value;
    }
}
