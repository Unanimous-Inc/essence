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
 * Feeds {@link BountiesValidator} bounty files an operator could write and pins the message each one produces.
 */
public class BountiesValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testAPoolWithNoTotalIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("bounties:\n  steve:\n    placed-by: Alex\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("bounties.yml 'bounties.steve.total': expected the pool placed on this player"
                + " (a number above zero), found no value", problems.get(0).toString());
    }

    @Test
    public void testAPoolOfZeroIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("bounties:\n  steve:\n    total: 0\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("bounties.yml 'bounties.steve.total': expected the pool placed on this player"
                + " (a number above zero), found zero, so the money this pool holds is dropped at load",
                problems.get(0).toString());
    }

    @Test
    public void testAPoolThatIsAWordIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("bounties:\n  steve:\n    total: lots\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("bounties.yml 'bounties.steve.total': expected the pool placed on this player"
                + " (a number above zero), found a string (\"lots\")", problems.get(0).toString());
    }

    @Test
    public void testAPoolWithMoneyInItIsAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("bounties:\n  steve:\n    total: 250.5\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String yaml) throws IOException {
        final Path file = this.dataFolder.resolve("bounties.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return new BountiesValidator().validate(file);
    }
}
