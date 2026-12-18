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

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

/**
 * The name one install reports itself under.
 *
 * <p>The plugin already has one install identity: the bStats server UUID, which the metrics layer reads out of
 * {@code plugins/bStats/config.yml} and which the shipped config calls "the only install identity sent to bStats". That
 * value is reused rather than a second one invented, so a crash report and the analytics line for the same server carry
 * the same name. When there is none to reuse — bStats never ran, or the admin deleted its file — a random UUID is
 * written to the plugin's own data folder instead. It is never derived from the hostname, the address or anything
 * belonging to a player.</p>
 */
final class InstallIdentity {

    private static final String BSTATS_UUID_KEY = "serverUuid";
    private static final String FILE_NAME = "install-id.txt";
    private static final String UNASSIGNED_UUID = "00000000-0000-0000-0000-000000000000";

    private InstallIdentity() {
    }

    /**
     * The id this install reports under, creating one on first use when bStats left none.
     *
     * @param dataFolder the plugin's data folder
     * @return a UUID string
     */
    static String resolve(final File dataFolder) {
        final String shared = fromBStats(dataFolder);
        if (shared != null) {
            return shared;
        }
        return fromOwnFile(dataFolder);
    }

    private static String fromBStats(final File dataFolder) {
        final File parent = dataFolder.getParentFile();
        if (parent == null) {
            return null;
        }
        final File config = new File(new File(parent, "bStats"), "config.yml");
        if (!config.isFile()) {
            return null;
        }
        String found = null;
        try (BufferedReader reader = new BufferedReader(new FileReader(config))) {
            String line = reader.readLine();
            while (line != null) {
                final String trimmed = line.trim();
                // The last line wins: bStats writes its own value under the commented-out template it ships with.
                if (trimmed.startsWith(BSTATS_UUID_KEY + ":")) {
                    found = trimmed.substring(BSTATS_UUID_KEY.length() + 1).trim();
                }
                line = reader.readLine();
            }
        } catch (final IOException unreadable) {
            return null;
        }
        return asUuid(found);
    }

    private static String fromOwnFile(final File dataFolder) {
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
        if (value.isEmpty() || UNASSIGNED_UUID.equalsIgnoreCase(value)) {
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
