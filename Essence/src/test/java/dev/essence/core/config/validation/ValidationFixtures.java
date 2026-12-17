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
package dev.essence.core.config.validation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Shared test helpers for the config validators: the text of a shipped resource, read through the classpath so a test
 * travels into CI with the file it checks instead of depending on a workspace path.
 */
final class ValidationFixtures {

    private ValidationFixtures() {
    }

    /**
     * The contents of a resource next to the shipped configs.
     *
     * @param name the classpath name, with a leading slash
     * @return the file's text
     * @throws IOException when the resource is not on the classpath or cannot be read
     */
    static String shipped(final String name) throws IOException {
        try (InputStream stream = ValidationFixtures.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IOException(name + " is not on the test classpath");
            }
            return readAll(stream);
        }
    }

    /**
     * Reads a stream to its end.
     *
     * @param stream the stream to read
     * @return its bytes as UTF-8 text
     * @throws IOException when the stream cannot be read
     */
    static String readAll(final InputStream stream) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[4096];
        int read = stream.read(buffer);
        while (read != -1) {
            out.write(buffer, 0, read);
            read = stream.read(buffer);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
