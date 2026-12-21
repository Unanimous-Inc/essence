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
 * <p>{@code Settings#_getItemDbType} reads {@code item-db-type}, which {@code Essence#getItemDbFromConfig} turns into
 * the item database the whole server resolves item names through: {@code json} for the flat file, {@code csv} for the
 * legacy one, anything else for the version-appropriate default. The key has never been in the packaged file, so an
 * owner moving a server between the two databases cannot find the switch, and the {@code auto} the code picks is
 * invisible in the file they are told to edit.</p>
 *
 * <p>The case reads the shipped resource itself, as the other config-key cases do, so it answers about the file the
 * jar carries.</p>
 */
public class ConfigItemDbTypeShippedTest {

    private static final String KEY = "item-db-type";

    /** The item database switch is present in the packaged file, and ships as the code's own default. */
    @Test
    public void theItemDbSwitchIsInTheShippedConfig() {
        final YamlConfiguration shipped = shippedConfig();

        assertTrue(shipped.isSet(KEY),
                "the packaged config.yml never defines '" + KEY + "', which Settings#_getItemDbType reads and "
                        + "Essence#getItemDbFromConfig turns into the item database every item name is resolved "
                        + "through: an owner moving a server between the flat and the legacy database cannot find the "
                        + "switch, and the 'auto' the code picks is invisible in the file they are told to edit");

        assertEquals("auto", shipped.getString(KEY),
                "'" + KEY + "' ships as " + shipped.getString(KEY) + " and the code's own default is 'auto': shipping "
                        + "'json' or 'csv' would pin every server to one database rather than document the setting");
    }

    private static YamlConfiguration shippedConfig() {
        final InputStream stream = ConfigItemDbTypeShippedTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
