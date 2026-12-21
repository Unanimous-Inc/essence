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

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the other half of the user cache's shape: how long a record may sit unused.
 *
 * <p>{@code ModernUserMap} builds its cache with {@code expireAfterAccess(Settings#getMaxUserCacheValueExpiry(),
 * TimeUnit.SECONDS)}, so the value is a timeout in seconds and the code falls back to 600. The packaged
 * {@code config.yml} has never carried the key, so a server whose heap is dominated by idle user records — the
 * reason to shorten it — has nothing in the file to consult.</p>
 */
public class ConfigUserCacheExpiryShippedTest {

    private static final String KEY = "max-user-cache-value-expiry";

    @Test
    public void theUserCacheExpiryIsInTheShippedConfig() {
        final YamlConfiguration shipped = shippedConfig();

        assertTrue(shipped.isSet(KEY),
                "the packaged config.yml never defines '" + KEY + "', which Settings#getMaxUserCacheValueExpiry reads "
                        + "and ModernUserMap uses as expireAfterAccess on the user cache: an operator whose heap fills "
                        + "with idle records cannot find the timeout, and the 600 s the code picked appears nowhere in "
                        + "the file they are told to edit");

        assertEquals(600L, shipped.getLong(KEY),
                "'" + KEY + "' ships as " + shipped.getLong(KEY) + " and the code's own default is 600 seconds: "
                        + "shipping any other value would change how long a record is kept rather than document the "
                        + "setting");
    }

    private static YamlConfiguration shippedConfig() {
        final InputStream stream = ConfigUserCacheExpiryShippedTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
