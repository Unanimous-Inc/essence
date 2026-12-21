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
 * Pins the second of the keys the code reads from {@code config.yml} and the file never defined.
 *
 * <p>{@code Settings#_getEconomyLagWarning} reads {@code economy-lag-warning} — a threshold in milliseconds — and
 * {@code User#getMoney} logs a "Lag Notice - Slow Economy Response" line past it. The key has never been in the
 * packaged file, so an operator chasing those notices on a big server cannot find the threshold they are measured
 * against, and the {@code 25.0} the code picked is invisible in the file they are told to edit.</p>
 *
 * <p>The case reads the shipped resource itself, as the other config-key cases do, so it answers about the file the
 * jar carries.</p>
 */
public class ConfigEconomyLagWarningShippedTest {

    private static final String KEY = "economy-lag-warning";

    @Test
    public void theEconomyLagThresholdIsInTheShippedConfig() {
        final YamlConfiguration shipped = shippedConfig();

        assertTrue(shipped.isSet(KEY),
                "the packaged config.yml never defines '" + KEY + "', which Settings#_getEconomyLagWarning reads and "
                        + "User#getMoney measures every balance read against: an operator chasing 'Slow Economy "
                        + "Response' notices cannot find the threshold, and the 25 ms the code picked is invisible in "
                        + "the file they are told to edit");

        assertEquals(25.0, shipped.getDouble(KEY), 0.0001,
                "'" + KEY + "' ships as " + shipped.getDouble(KEY) + " and the code's own default is 25.0 ms: shipping "
                        + "any other value would change when the notice fires rather than document the setting");
    }

    private static YamlConfiguration shippedConfig() {
        final InputStream stream = ConfigEconomyLagWarningShippedTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
