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
 * Feeds {@link CustomItemsValidator} alias tables an operator could write and pins the message each one produces.
 */
public class CustomItemsValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testAnAliasThatPointsAtItselfIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("aliases:\n  blue: blue\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("custom_items.yml 'aliases.blue': expected the item name this alias stands for,"
                + " not the alias itself, found the alias's own name (\"blue\")", problems.get(0).toString());
    }

    @Test
    public void testAnAliasThatPointsAtAnotherAliasIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("aliases:\n  bluepaint: blue_dye\n  paint: bluepaint\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("custom_items.yml 'aliases.paint': expected an item name, never another alias in this file,"
                + " found another alias in this file (\"bluepaint\")", problems.get(0).toString());
    }

    @Test
    public void testATargetThatIsNotATextIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("aliases:\n  snad: 5\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("custom_items.yml 'aliases.snad': expected the item name this alias stands for,"
                + " found a number (5)", problems.get(0).toString());
    }

    @Test
    public void testTheShippedFileIsAccepted() throws IOException {
        final List<ConfigProblem> problems = validate(ValidationFixtures.shipped("/custom_items.yml"));

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("custom_items.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new CustomItemsValidator().validate(file);
    }
}
