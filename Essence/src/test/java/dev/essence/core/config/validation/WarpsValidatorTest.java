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
 * Feeds {@link WarpsValidator} warp files a hand edit can produce and pins the message each one produces.
 *
 * <p>The shape checked here is the one the plugin writes when it saves a warp, so a file that fails these cases is a
 * file the loader would either drop (no {@code name} or no {@code world}) or read as a warp at the origin of a world
 * (no coordinates).</p>
 */
public class WarpsValidatorTest {

    @TempDir
    Path warpsFolder;

    @Test
    public void testAWarpWithNoNameIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("warp.yml", "world: world\nx: 1.0\ny: 64.0\nz: 1.0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("warps/warp.yml 'name': expected a string naming the warp, found no value",
                problems.get(0).toString());
    }

    @Test
    public void testAWarpWithNoCoordinatesIsNamedAtEachOne() throws IOException {
        final List<ConfigProblem> problems = validate("farm.yml", "name: farm\nworld: world\nx: 10.0\n");

        assertEquals(2, problems.size(), problems.toString());
        assertEquals("warps/farm.yml 'y': expected the warp's y coordinate (a number), found no value",
                problems.get(0).toString());
        assertEquals("warps/farm.yml 'z': expected the warp's z coordinate (a number), found no value",
                problems.get(1).toString());
    }

    @Test
    public void testAWorldThatIsNotANameIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("nether.yml",
                "name: nether\nworld: 7\nx: 1.0\ny: 64.0\nz: 1.0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("warps/nether.yml 'world': expected a string naming the world the warp is in,"
                + " found a number (7)", problems.get(0).toString());
    }

    @Test
    public void testASavedWarpIsAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("spawn.yml",
                "name: spawn\nworld: world\nworld-name: world\nx: 1.5\ny: 64.0\nz: -3.5\nyaw: 90.0\npitch: 0.0\n"
                        + "lastowner: 6f8b1b1c-0f1d-4a6e-9f5a-2f2b3c4d5e6f\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    @Test
    public void testEveryWarpFileIsReportedUnderItsOwnName() throws IOException {
        Files.write(this.warpsFolder.resolve("good.yml"),
                "name: good\nworld: world\nx: 1.0\ny: 64.0\nz: 1.0\n".getBytes(StandardCharsets.UTF_8));
        Files.write(this.warpsFolder.resolve("broken.yml"), "name: broken\n".getBytes(StandardCharsets.UTF_8));

        final List<ConfigProblem> problems = WarpsValidator.validateFolder(this.warpsFolder);

        assertEquals(4, problems.size(), problems.toString());
        assertEquals("warps/broken.yml 'world': expected a string naming the world the warp is in, found no value",
                problems.get(0).toString());
    }

    private List<ConfigProblem> validate(final String fileName, final String yaml) throws IOException {
        final Path file = this.warpsFolder.resolve(fileName);
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new WarpsValidator("warps/" + fileName).validate(file);
    }
}
