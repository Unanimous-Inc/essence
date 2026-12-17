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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Feeds {@link KitsValidator} kit files an operator could write by hand and pins the message each one produces: the
 * file, the node and what a working file has there.
 *
 * <p>Every case writes a real file and validates it through {@link ConfigValidator#validate(Path)}, because the
 * operator's problem arrives as a file on disk, not as a node tree.</p>
 */
public class KitsValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testAKitThatIsNotASectionIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("kits:\n  tools: stonesword\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("kits.yml 'kits.tools': expected a section, found a string (\"stonesword\")",
                problems.get(0).toString());
    }

    @Test
    public void testAnItemLineWithNoAmountIsNamedByIndex() throws IOException {
        final List<ConfigProblem> problems = validate("kits:\n  tools:\n    items:\n      - stonesword 1\n      - stoneshovel\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("kits.yml 'kits.tools.items[1]': expected an item line of the form '<item> <amount>',"
                + " or a '/command' line, found an item with no amount (\"stoneshovel\")", problems.get(0).toString());
    }

    @Test
    public void testAnAmountThatIsNotANumberIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("kits:\n  tools:\n    items:\n      - stonesword some\n");

        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).toString().contains("'kits.tools.items[0]': expected an item line of the form"
                + " '<item> <amount>', found an amount that is not a whole number (\"some\""), problems.get(0).toString());
    }

    @Test
    public void testADelayThatIsAWordIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("kits:\n  tools:\n    delay: soon\n    items:\n      - stonesword 1\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("kits.yml 'kits.tools.delay': expected a delay in seconds (a number, or -1 for a one-time kit),"
                + " found a string (\"soon\")", problems.get(0).toString());
    }

    @Test
    public void testTheShippedShapesAreAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("kits:\n"
                + "  dtools:\n"
                + "    delay: 600\n"
                + "    items:\n"
                + "      - daxe:780 1\n"
                + "      - /broadcast {USERNAME} just got some fancy tools!\n"
                + "  onetime:\n"
                + "    delay: -1\n"
                + "  empty:\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    @Test
    public void testAFileWithNoKitsSectionIsNotAProblem() throws IOException {
        assertEquals(Collections.emptyList(), validate("# no kits here\n"));
    }

    @Test
    public void testAFileThatDoesNotParseNamesItself() throws IOException {
        final List<ConfigProblem> problems = validate("kits:\n  tools: [stonesword 1\n");

        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).toString().startsWith("kits.yml '(root)': expected a YAML file that parses,"
                + " found an unreadable file ("), problems.get(0).toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("kits.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new KitsValidator("kits.yml").validate(file);
    }
}
