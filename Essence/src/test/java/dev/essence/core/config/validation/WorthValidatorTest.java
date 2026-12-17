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
 * Feeds {@link WorthValidator} {@code worth.yml} files an operator could write and pins the message each one produces.
 *
 * <p>The zero price case is here on purpose: zero is a real price in this file (the item sells for nothing) and only a
 * negative one is the "unset" value, so a validator that refused zero would be wrong.</p>
 */
public class WorthValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testAPriceThatIsAWordIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("worth:\n  stone: cheap\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("worth.yml 'worth.stone': expected a price of zero or more, found a string (\"cheap\")",
                problems.get(0).toString());
    }

    @Test
    public void testANegativePriceIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("worth:\n  stone: -1\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("worth.yml 'worth.stone': expected a price of zero or more, found a number (-1),"
                + " which is below zero", problems.get(0).toString());
    }

    @Test
    public void testOneBadDataValueDoesNotHideTheOthers() throws IOException {
        final List<ConfigProblem> problems = validate("worth:\n  wool:\n    0: 5\n    14: red\n    15: 20\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("worth.yml 'worth.wool.14': expected a price of zero or more, found a string (\"red\")",
                problems.get(0).toString());
    }

    @Test
    public void testAZeroPriceIsAPrice() throws IOException {
        assertEquals(Collections.emptyList(), validate("worth:\n  dirt: 0\n"), "zero is a real price and must not be reported");
    }

    @Test
    public void testTheShippedFileIsAccepted() throws IOException {
        assertEquals(Collections.emptyList(), validate(ValidationFixtures.shipped("/worth.yml")));
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("worth.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new WorthValidator().validate(file);
    }
}
