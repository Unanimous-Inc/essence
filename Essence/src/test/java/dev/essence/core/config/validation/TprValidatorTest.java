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
 * Feeds {@link TprValidator} {@code tpr.yml} files an operator could write and pins the message each one produces.
 */
public class TprValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testARangeThatIsAWordIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("locations:\n  farm:\n    min-range: close\n    max-range: 100\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("tpr.yml 'locations.farm.min-range': expected a distance in blocks of zero or more,"
                + " found a string (\"close\")", problems.get(0).toString());
    }

    @Test
    public void testACentreWithNoWorldIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("locations:\n  farm:\n    center:\n      x: 0\n      y: 64\n      z: 0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("tpr.yml 'locations.farm.center.world': expected a string naming the world's id,"
                + " found no value", problems.get(0).toString());
    }

    @Test
    public void testAFindAttemptsOfZeroIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("find-attempts: 0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("tpr.yml 'find-attempts': expected a number of attempts of at least one, which is how often"
                + " /tpr tries to find a safe spot, found a number (0), which is below one", problems.get(0).toString());
    }

    @Test
    public void testARangeThatIsInvertedIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("locations:\n  farm:\n    min-range: 500\n    max-range: 100\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("tpr.yml 'locations.farm.max-range': expected a distance at least as large as min-range,"
                + " found a number (100), which is smaller than min-range's 500", problems.get(0).toString());
    }

    @Test
    public void testTheShippedFileIsAccepted() throws IOException {
        final String shipped = ValidationFixtures.shipped("/tpr.yml");

        assertEquals(Collections.emptyList(), validate(shipped), shipped);
    }

    @Test
    public void testALocationWithNoCentreIsNotAProblem() throws IOException {
        final List<ConfigProblem> problems = validate("locations:\n  farm:\n    min-range: 10\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("tpr.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new TprValidator().validate(file);
    }
}
