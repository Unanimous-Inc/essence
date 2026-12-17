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

import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.List;
import java.util.Map;

/**
 * Checks a kit file, {@code kits.yml} or one file under {@code kits/}.
 *
 * <p>{@code Kits.parseKit} keeps any kit whose node is a section and reads {@code delay} only when a player claims the
 * kit: a delay that is a word throws {@code kitError2} at that moment, and an item line with no amount is read as an
 * item name the item database does not have. The file that {@code kits.yml} documents - every item followed by an
 * amount, a delay in seconds, or a {@code /command} line - is what this validator holds it to.</p>
 */
public final class KitsValidator extends ConfigValidator {

    /**
     * A validator over the kit files, which are {@code kits.yml} and everything under {@code kits/}.
     */
    public KitsValidator() {
        this("kits.yml");
    }

    /**
     * A validator that reports against one named kit file.
     *
     * @param file the file name or path, as it should appear in every problem
     */
    public KitsValidator(final String file) {
        super(file);
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode kits = section("kits", root.node("kits"));
        if (kits == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(kits).entrySet()) {
            final String path = "kits." + entry.getKey();
            final CommentedConfigurationNode kit = section(path, entry.getValue());
            if (kit == null) {
                continue;
            }
            if (!kit.node("delay").virtual()) {
                expectNumber(path + ".delay", kit.node("delay"), "a delay in seconds (a number, or -1 for a one-time kit)");
            }
            final CommentedConfigurationNode items = kit.node("items");
            if (!items.virtual()) {
                checkItems(path + ".items", items);
            }
        }
    }

    /**
     * Checks one kit's item list: every line is either a command for the player or an item followed by an amount,
     * which is the syntax the header of {@code kits.yml} states.
     */
    private void checkItems(final String path, final CommentedConfigurationNode items) {
        final List<? extends CommentedConfigurationNode> lines = expectStringList(path, items, "a list of item lines");
        if (lines == null) {
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            final Object raw = lines.get(i).raw();
            if (raw == null) {
                continue;
            }
            final String line = ((String) raw).trim();
            if (line.isEmpty()) {
                report(path + "[" + i + "]", "an item line or a '/command' line", "an empty line");
            } else if (!line.startsWith("/")) {
                checkItemLine(path + "[" + i + "]", line);
            }
        }
    }

    /**
     * Checks one item line's shape: {@code <item> <amount> [modifiers...]}, where the item may carry a data value
     * after a colon and the amount is the whole number the line cannot work without.
     */
    private void checkItemLine(final String path, final String line) {
        final String[] parts = line.split("\\s+");
        if (parts.length < 2) {
            report(path, "an item line of the form '<item> <amount>', or a '/command' line", "an item with no amount (\"" + line + "\")");
        } else if (!parts[1].matches("[0-9]+")) {
            report(path, "an item line of the form '<item> <amount>'", "an amount that is not a whole number (\"" + parts[1] + "\" in \"" + line + "\")");
        }
    }
}
