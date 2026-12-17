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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Feeds {@link BossBarsValidator} bar files an operator could write and pins the message each one produces.
 *
 * <p>The known colour and style names belong to the server, so they are supplied here as a small set: the point of the
 * test is that an unknown name is reported with the names a working file could use, not which names this server has.</p>
 */
public class BossBarsValidatorTest {

    private static final Set<String> COLOURS = new HashSet<>(Arrays.asList("pink", "blue", "red"));
    private static final Set<String> STYLES = new HashSet<>(Arrays.asList("solid", "segmented_6"));

    @TempDir
    Path dataFolder;

    @Test
    public void testABarWithNoTextIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("bars:\n  welcome:\n    colour: pink\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("bossbars.yml 'bars.welcome.text': expected the bar's text, found no value,"
                + " so the bar is never shown", problems.get(0).toString());
    }

    @Test
    public void testABarWithEmptyTextIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("bars:\n  welcome:\n    text: \"\"\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("bossbars.yml 'bars.welcome.text': expected the bar's text, found an empty string,"
                + " so the bar is never shown", problems.get(0).toString());
    }

    @Test
    public void testAnUnknownColourIsNamedWithTheNamesItCouldUse() throws IOException {
        final List<ConfigProblem> problems = validate("bars:\n  welcome:\n    text: hello\n    colour: green\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("bossbars.yml 'bars.welcome.colour': expected one of the bar colours"
                + " (pink, blue, red), found an unknown name (\"green\")", problems.get(0).toString());
    }

    @Test
    public void testAKnownColourAndStyleAreAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("bars:\n  welcome:\n    text: hello\n    gradient: \"\"\n"
                + "    colour: pink\n    style: solid\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("bossbars.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new BossBarsValidator("bossbars.yml", COLOURS::contains, "pink, blue, red",
                STYLES::contains, "solid, segmented_6").validate(file);
    }
}
