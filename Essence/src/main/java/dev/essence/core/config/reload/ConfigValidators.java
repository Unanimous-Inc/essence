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
package dev.essence.core.config.reload;

import com.google.gson.JsonParser;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a file for the mistakes its own store would only hit at use time - a kit whose delay is not a number, a warp
 * with no world, a price row that is not a price - so a reload can refuse them while the old values are still live.
 * <p>
 * Everything here is a judgement on the parsed node alone: nothing is written, nothing is renamed, and a file that is
 * fine is left exactly as it was.
 */
final class ConfigValidators {

    /** The split the item database's own row parser uses, so a row this accepts is a row that will not throw there. */
    private static final Pattern CSV_FIELD = Pattern.compile("(\"([^\"]*)\"|[^,]*)(,|$)");
    private static final Pattern JSON_LINE = Pattern.compile("line (\\d+)");

    private ConfigValidators() {
    }

    /**
     * A kit must be a section with an items list and, when it sets one, a delay that is a number of seconds. Those are
     * the exact shapes {@code Kit} reads at claim time, where a mistake surfaces as a user-facing error instead.
     *
     * @return the validator for kits.yml and kits/*.yml
     */
    static ConfigFile.Validator kits() {
        return (file, node) -> {
            final CommentedConfigurationNode kits = node == null ? null : node.node("kits");
            if (kits == null || kits.virtual() || kits.isNull()) {
                return null;
            }
            if (!kits.isMap()) {
                return EssenceConfiguration.ParseFailure.blame(file, YamlText.lineOf(file, "kits"),
                        "kits must be a section of kit names, each holding a delay and an items list");
            }
            for (final Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(kits).entrySet()) {
                final String name = entry.getKey();
                final CommentedConfigurationNode kit = entry.getValue();
                final int line = YamlText.lineOf(file, name);
                if (!kit.isMap()) {
                    return EssenceConfiguration.ParseFailure.blame(file, line,
                            "kit " + name + " must be a section holding delay and items, not a single value");
                }
                final CommentedConfigurationNode items = kit.node("items");
                if (!items.isList()) {
                    return EssenceConfiguration.ParseFailure.blame(file, line,
                            "kit " + name + " needs an items list, one item per line");
                }
                for (final CommentedConfigurationNode item : items.childrenList()) {
                    if (item.isMap() || item.isList()) {
                        return EssenceConfiguration.ParseFailure.blame(file, line,
                                "kit " + name + " has an item that is not a single line of text");
                    }
                }
                final CommentedConfigurationNode delay = kit.node("delay");
                if (!delay.virtual() && !delay.isNull() && !isNumber(delay)) {
                    return EssenceConfiguration.ParseFailure.blame(file, line,
                            "kit " + name + " has a delay that is not a number of seconds");
                }
            }
            return null;
        };
    }

    /**
     * A warp file must name its warp and hold a readable location, which is what {@code Warps} silently drops a file
     * for when it is missing.
     *
     * @return the validator for warps/*.yml
     */
    static ConfigFile.Validator warps() {
        return (file, node) -> {
            if (node == null) {
                return null;
            }
            final CommentedConfigurationNode name = node.node("name");
            if (name.virtual() || name.isNull() || !(name.raw() instanceof String)) {
                return EssenceConfiguration.ParseFailure.blame(file, YamlText.lineOf(file, "name"),
                        "a warp file must name its warp with a name: line");
            }
            try {
                if (node.get(LazyLocation.class) == null) {
                    return EssenceConfiguration.ParseFailure.blame(file, YamlText.lineOf(file, "world"),
                            "a warp file must hold a world and the coordinates to teleport to");
                }
            } catch (final SerializationException unreadable) {
                return EssenceConfiguration.ParseFailure.blame(file, YamlText.lineOf(file, "world"),
                        "the warp location could not be read: " + unreadable.getMessage());
            }
            return null;
        };
    }

    /**
     * worth.yml must hold one price per item, not a section, because a section is a price nothing can sell for.
     *
     * @return the validator for worth.yml
     */
    static ConfigFile.Validator worth() {
        return (file, node) -> {
            final CommentedConfigurationNode worth = node == null ? null : node.node("worth");
            if (worth == null || worth.virtual() || worth.isNull()) {
                return null;
            }
            if (!worth.isMap()) {
                return EssenceConfiguration.ParseFailure.blame(file, YamlText.lineOf(file, "worth"),
                        "worth must be a section of material names and their prices");
            }
            for (final Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(worth).entrySet()) {
                if (entry.getValue().isMap() || entry.getValue().isList()) {
                    return EssenceConfiguration.ParseFailure.blame(file, YamlText.lineOf(file, entry.getKey()),
                            entry.getKey() + " must hold a single price, not a whole section");
                }
            }
            return null;
        };
    }

    /**
     * Checks the item database's comma-separated rows the way its own parser reads them: a row whose id or data is not
     * a number aborts that parse half way through with its maps already cleared.
     *
     * @return the validator for items.csv
     */
    static ConfigFile.Validator itemCsv() {
        return (file, node) -> {
            final List<String> lines = YamlText.read(file);
            for (int index = 0; index < lines.size(); index++) {
                final String line = lines.get(index);
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                try {
                    readCsvRow(line);
                } catch (final NumberFormatException malformed) {
                    return EssenceConfiguration.ParseFailure.blame(file, index + 1,
                            "a row must read name,id,data with a numeric id and data: " + malformed.getMessage());
                }
            }
            return null;
        };
    }

    /**
     * Checks that the item database's JSON is JSON, because {@code FlatItemDb} reads it with Gson and a stray character
     * aborts its rebuild with the item maps already cleared.
     *
     * @return the validator for items.json
     */
    static ConfigFile.Validator itemJson() {
        return (file, node) -> {
            final String text = readWithoutComments(file);
            try {
                new JsonParser().parse(text).getAsJsonObject();
            } catch (final RuntimeException malformed) {
                return EssenceConfiguration.ParseFailure.blame(file, jsonLineOf(malformed),
                        "the item database is not valid JSON: " + malformed.getMessage());
            }
            return null;
        };
    }

    private static void readCsvRow(final String line) {
        final Matcher matcher = CSV_FIELD.matcher(line);
        int column = 0;
        while (matcher.find()) {
            final String field = matcher.group(1);
            if (field == null || field.trim().isEmpty()) {
                continue;
            }
            final String value = field.trim().replace("\"", "");
            if (column == 1) {
                Integer.parseInt(value);
            } else if (column == 2) {
                Short.parseShort(value);
            }
            column++;
        }
    }

    private static String readWithoutComments(final File file) {
        final StringBuilder json = new StringBuilder();
        for (final String line : YamlText.read(file)) {
            if (!line.trim().startsWith("#")) {
                json.append(line).append('\n');
            }
        }
        return json.toString();
    }

    private static int jsonLineOf(final RuntimeException malformed) {
        final String message = malformed.getMessage();
        if (message == null) {
            return EssenceConfiguration.ParseFailure.UNKNOWN_LINE;
        }
        final Matcher matcher = JSON_LINE.matcher(message);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : EssenceConfiguration.ParseFailure.UNKNOWN_LINE;
    }

    private static boolean isNumber(final CommentedConfigurationNode node) {
        if (node.isList() || node.isMap()) {
            return false;
        }
        try {
            return node.get(Double.class) != null;
        } catch (final SerializationException notANumber) {
            return false;
        }
    }
}
