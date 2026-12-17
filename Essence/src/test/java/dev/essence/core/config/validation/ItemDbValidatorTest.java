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
 * Feeds {@link ItemDbValidator} item tables an operator could write and pins the message each one produces.
 *
 * <p>The comment-line case is here because the shipped file opens with {@code #} lines and the loader drops them before
 * parsing: a validator that did not would report the whole file as unparseable.</p>
 */
public class ItemDbValidatorTest {

    @TempDir
    Path dataFolder;

    @Test
    public void testAnEntryThatIsANumberIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("{\"stone\": 5}\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("items.json 'stone': expected an object with a 'material', or a string naming another item,"
                + " found a value (5)", problems.get(0).toString());
    }

    @Test
    public void testAnEntryWithNoMaterialIsNamed() throws IOException {
        final List<ConfigProblem> problems = validate("{\"stone\": {\"aliases\": []}}\n");

        assertEquals(1, problems.size(), problems.toString());
        assertEquals("items.json 'stone.material': expected the material name this entry is for, found no value",
                problems.get(0).toString());
    }

    @Test
    public void testATableThatDoesNotParseIsReportedOnce() throws IOException {
        final List<ConfigProblem> problems = validate("{\"stone\": {\"material\": \"STONE\"\n");

        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).toString().startsWith("items.json '(root)': expected a JSON object,"
                + " found unparseable JSON ("), problems.get(0).toString());
    }

    @Test
    public void testAnEntryAndAnAliasAreBothAccepted() throws IOException {
        final List<ConfigProblem> problems = validate("{\"stone\": {\"material\": \"STONE\"}, \"rock\": \"STONE\"}\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    @Test
    public void testTheShippedTableIsAccepted() throws IOException {
        final List<ConfigProblem> problems = validate(ValidationFixtures.shipped("/items.json"));

        assertEquals(Collections.emptyList(), problems, problems.size() + " problem(s) in the shipped items.json,"
                + " first: " + (problems.isEmpty() ? "none" : problems.get(0).toString()));
    }

    @Test
    public void testCommentLinesAreNotParsed() throws IOException {
        final List<ConfigProblem> problems = validate("#version: 1.0.0\n# a comment\n{\"stone\": {\"material\": \"STONE\"}}\n");

        assertEquals(Collections.emptyList(), problems, problems.toString());
    }

    private List<ConfigProblem> validate(final String json) throws IOException {
        final Path file = this.dataFolder.resolve("items.json");
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
        return new ItemDbValidator().validate(file);
    }
}
