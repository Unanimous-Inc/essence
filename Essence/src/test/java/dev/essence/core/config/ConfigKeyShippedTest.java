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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the file a server owner is told to edit against the keys the code reads from it.
 *
 * <p>{@code Settings#isForcePassengerTeleport} reads {@code force-passenger-teleportation}, and
 * {@code AsyncTeleport#nowAsync} uses it to decide whether a teleport carries the player's passengers or dismounts
 * them first. The key has never been in the packaged {@code config.yml}, so an owner reading the file cannot see it:
 * the section documents {@code teleport-passenger-dismount} — the branch that only matters while this one is false —
 * and the switch that overrides it lives nowhere but a {@code false} literal in the source.</p>
 *
 * <p>The case reads the shipped resource itself rather than a loaded plugin, so it fails on the file the jar carries
 * and needs no server to answer.</p>
 */
public class ConfigKeyShippedTest {

    private static final String KEY = "force-passenger-teleportation";

    @Test
    public void thePassengerTeleportOverrideIsInTheShippedConfig() {
        final YamlConfiguration shipped = shippedConfig();

        assertTrue(shipped.isSet(KEY),
                "the packaged config.yml never defines '" + KEY + "', which Settings#isForcePassengerTeleport reads and "
                        + "AsyncTeleport uses to decide whether a teleport carries the player's passengers: an owner "
                        + "cannot find the switch, cannot change it without knowing the key from the source, and the "
                        + "file they are told to edit documents only the 'teleport-passenger-dismount' branch it "
                        + "overrides");

        assertFalse(shipped.getBoolean(KEY),
                "'" + KEY + "' ships as " + shipped.getBoolean(KEY) + ", and the code's own default is false: shipping "
                        + "it true would change every teleport on every server rather than document the setting");
    }

    private static YamlConfiguration shippedConfig() {
        final InputStream stream = ConfigKeyShippedTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
