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

import dev.essence.core.config.ConfigProblem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Feeds {@link JailsValidator} jail files an operator could write and pins the message each one produces.
 */
public class JailsValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testAJailWithNoWorldIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("jails:\n  cell:\n    x: 1.0\n    y: 64.0\n    z: 1.0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("jail.yml 'jails.cell.world': expected a string naming the world the jail is in,"
                + " found no value", problems.get(0).toString());
    }

    @Test
    public void testAJailWithACoordinateThatIsAWordIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("jails:\n  cell:\n    world: world\n    x: 1.0\n    y: high\n    z: 1.0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("jail.yml 'jails.cell.y': expected the jail's y coordinate (a number),"
                + " found a string (\"high\")", problems.get(0).toString());
    }

    @Test
    public void testASavedJailIsAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("jails:\n  cell:\n    world: world\n    world-name: world\n"
                + "    x: 1.5\n    y: 64.0\n    z: -3.5\n    yaw: 0.0\n    pitch: 0.0\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("jail.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new JailsValidator().validate(file);
    }
}
