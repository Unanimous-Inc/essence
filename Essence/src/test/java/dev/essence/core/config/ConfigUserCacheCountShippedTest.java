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
package dev.essence.core.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the next of the keys the code reads from {@code config.yml} and the file never defined.
 *
 * <p>{@code Settings#getMaxUserCacheCount} caps the Guava cache {@code ModernUserMap} keeps, and the value it falls
 * back to is not a constant: it is one record per megabyte of {@code Runtime#maxMemory}, so the same file means a
 * different cache on a 2 GB host than on a 16 GB one. The packaged {@code config.yml} has never named the key, so a
 * server fighting heap pressure has no documented knob to turn.</p>
 *
 * <p>This key is shipped commented out, the way {@code currency-format} already is, because writing a literal value
 * would replace the heap-derived default on every server rather than document it. The case therefore reads the raw
 * resource for the commented line and the parsed resource for its absence, and pins both.</p>
 */
public class ConfigUserCacheCountShippedTest {

    private static final String KEY = "max-user-cache-count";

    @Test
    public void theUserCacheSizeIsDocumentedWithoutForcingADefault() throws Exception {
        final String raw = shippedText();

        assertTrue(raw.contains("\n#" + KEY + ":"),
                "the packaged config.yml never names '" + KEY + "', which Settings#getMaxUserCacheCount reads to cap "
                        + "the user cache ModernUserMap builds: a server under heap pressure has no documented knob to "
                        + "turn, and the heap-derived limit it actually runs with appears nowhere in the file");

        assertTrue(raw.contains("megabyte of the server's maximum heap"),
                "the '" + KEY + "' block does not say where its default comes from: the fallback is one record per "
                        + "megabyte of maximum heap, which no operator can infer from the key's name, and on a 16 GB "
                        + "host it is four times the limit of a 4 GB one");

        assertFalse(shippedConfig().isSet(KEY),
                "'" + KEY + "' ships as a literal value, and the code's default is derived from the server's maximum "
                        + "heap rather than fixed: a number in the file would overrule that guess on every server, "
                        + "shrinking the cache on hosts with plenty of memory and enlarging it on hosts without");
    }

    private static String shippedText() throws Exception {
        final InputStream stream = ConfigUserCacheCountShippedTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        try (InputStream in = stream) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int read = in.read(buffer);
            while (read > 0) {
                out.write(buffer, 0, read);
                read = in.read(buffer);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static YamlConfiguration shippedConfig() {
        final InputStream stream = ConfigUserCacheCountShippedTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
