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
 * Feeds {@link WarningsValidator} warning files an operator could write and pins the message each one produces.
 *
 * <p>A record the loader cannot split into three fields is dropped at load, which deletes a warning a player was given,
 * so each shape that survives {@code Warnings.Warning.parse} - including an escaped separator inside the reason - has to
 * come back with no problem.</p>
 */
public class WarningsValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testARecordWithTwoFieldsIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("warnings:\n  steve:\n    - 1700000000000 Steve\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("warn.yml 'warnings.steve[0]': expected a warning record of the form"
                + " '<epoch millis>;<issuer>;<reason>', found a record that splits into 1 field(s) where 3 are expected", problems.get(0).toString());
    }

    @Test
    public void testARecordWithATimeThatIsNotANumberIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("warnings:\n  steve:\n    - yesterday;Alex;griefing\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("warn.yml 'warnings.steve[0]': expected a warning record of the form"
                + " '<epoch millis>;<issuer>;<reason>', found a time that is not a number of milliseconds"
                + " (\"yesterday\")", problems.get(0).toString());
    }

    @Test
    public void testAnEscapedSeparatorInTheReasonIsAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("warnings:\n  steve:\n"
                + "    - 1700000000000;Alex;griefing\\; stole diamonds\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("warn.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new WarningsValidator().validate(file);
    }
}
