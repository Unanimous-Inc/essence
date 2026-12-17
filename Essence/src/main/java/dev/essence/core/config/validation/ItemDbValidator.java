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
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Checks {@code items.json}, the name-to-item table {@code /give} and every kit line resolve through.
 *
 * <p>{@code FlatItemDb.rebuild} drops the file's {@code #} comment lines and then hands the rest to Gson, which fills
 * {@code ItemData} from the entry's fields - so an entry's material is under {@code material}, the field's own name, and
 * an entry without one deserialises to an item with no material at all. {@code loadJSON} warns about an entry it cannot
 * use with the entry's own text; what it cannot say is where in the file that entry is or what was expected, which is
 * what this validator adds. A number or a list in place of an entry is reported the same way.</p>
 *
 * <p>The file is JSON rather than YAML, so this validator does not extend {@link ConfigValidator}: it reads text and
 * reports the same {@link ConfigProblem} shape, keeping the file, the entry and the expectation in the same order.</p>
 */
public final class ItemDbValidator {

    private static final String FILE = "items.json";

    /**
     * Reads the file and returns what is wrong with it.
     *
     * @param path the file to read
     * @return every problem found, in file order; empty when the file is sound
     */
    public List<ConfigProblem> validate(final Path path) {
        final String json;
        try {
            json = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            return Collections.singletonList(ConfigProblem.of(new File(FILE), "(root)", "a JSON file that can be read", "an unreadable file (" + ex.getMessage() + ")"));
        }
        return validate(json);
    }

    /**
     * Checks the text of an item table.
     *
     * @param json the file's contents
     * @return every problem found; empty when the table is sound
     */
    public List<ConfigProblem> validate(final String json) {
        final List<ConfigProblem> problems = new ArrayList<>();
        final JsonElement parsed;
        try {
            parsed = JsonParser.parseString(withoutComments(json));
        } catch (final JsonParseException ex) {
            problems.add(ConfigProblem.of(new File(FILE), "(root)", "a JSON object", "unparseable JSON (" + ex.getMessage() + ")"));
            return problems;
        }
        if (!parsed.isJsonObject()) {
            problems.add(ConfigProblem.of(new File(FILE), "(root)", "a JSON object of item names", describe(parsed)));
            return problems;
        }

        for (final Map.Entry<String, JsonElement> entry : parsed.getAsJsonObject().entrySet()) {
            final String path = entry.getKey();
            final JsonElement value = entry.getValue();
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                if (value.getAsString().trim().isEmpty()) {
                    problems.add(ConfigProblem.of(new File(FILE), path, "an alias target naming an item", "an empty string"));
                }
            } else if (value.isJsonObject()) {
                final JsonObject object = value.getAsJsonObject();
                if (!object.has("material") || !object.get("material").isJsonPrimitive()
                        || !object.get("material").getAsJsonPrimitive().isString()) {
                    problems.add(ConfigProblem.of(new File(FILE), path + ".material", "the material name this entry is for",
                            describe(object.has("material") ? object.get("material") : null)));
                } else if (object.get("material").getAsString().trim().isEmpty()) {
                    problems.add(ConfigProblem.of(new File(FILE), path + ".material", "the material name this entry is for", "an empty string"));
                }
            } else {
                problems.add(ConfigProblem.of(new File(FILE), path, "an object with a 'material', or a string naming another item", describe(value)));
            }
        }
        return problems;
    }

    /**
     * Drops the {@code #} comment lines the file opens with, as {@code FlatItemDb.rebuild} does before it parses.
     *
     * @param json the file's contents
     * @return the contents without comment lines
     */
    private static String withoutComments(final String json) {
        final StringBuilder kept = new StringBuilder(json.length());
        for (final String line : json.split("\n", -1)) {
            if (!line.startsWith("#")) {
                kept.append(line).append('\n');
            }
        }
        return kept.toString();
    }

    /** What an entry holds, in the words of the report. */
    private static String describe(final JsonElement value) {
        if (value == null) {
            return "no value";
        }
        if (value.isJsonNull()) {
            return "null";
        }
        if (value.isJsonArray()) {
            return "a list of " + value.getAsJsonArray().size() + " entries";
        }
        if (value.isJsonPrimitive()) {
            return "a value (" + value + ")";
        }
        return "an object";
    }
}
