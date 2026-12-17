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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads a configuration file as text, so a failure about a key or a row can name the line the operator sees in their
 * own editor rather than a position only a parser could find.
 */
final class YamlText {

    private YamlText() {
    }

    /**
     * @param file the file to read
     * @return its lines, or an empty list when it cannot be read
     */
    static List<String> read(final File file) {
        try {
            return Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            return Collections.emptyList();
        }
    }

    /**
     * Finds the line that declares a key, at any indentation and inside a sequence entry.
     *
     * @param file the file to search
     * @param key the key as it is spelled in the file
     * @return the 1-based line, or 0 when the key is not spelled out anywhere
     */
    static int lineOf(final File file, final String key) {
        if (key == null || key.isEmpty()) {
            return 0;
        }
        final Pattern declaration = Pattern.compile("^\\s*(?:-\\s*)?" + Pattern.quote(key) + "\\s*:");
        final List<String> lines = read(file);
        for (int line = 0; line < lines.size(); line++) {
            if (declaration.matcher(lines.get(line)).find()) {
                return line + 1;
            }
        }
        return 0;
    }
}
