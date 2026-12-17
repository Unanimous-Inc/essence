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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Checks the stored warnings in {@code warn.yml}.
 *
 * <p>A warning is one line of three {@code ;}-separated fields - the time in epoch milliseconds, the issuer and the
 * reason - with {@code \} escaping a separator inside a field. {@code Warnings.reloadConfig} drops a line that does not
 * split into three fields with a numeric first one, and drops a player entirely when that was their only warning, so a
 * hand edit that breaks the quoting deletes a record and says nothing. The rules below are the ones
 * {@code Warnings.Warning.parse} applies.</p>
 */
public final class WarningsValidator extends ConfigValidator {

    /**
     * A validator over {@code warn.yml}.
     */
    public WarningsValidator() {
        super("warn.yml");
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode warnings = section("warnings", root.node("warnings"));
        if (warnings == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(warnings).entrySet()) {
            final String path = "warnings." + entry.getKey();
            final List<? extends CommentedConfigurationNode> records = expectStringList(path, entry.getValue(), "a list of warning records");
            if (records == null) {
                continue;
            }
            for (int i = 0; i < records.size(); i++) {
                final Object raw = records.get(i).raw();
                if (raw == null) {
                    continue;
                }
                final String problem = whyNotARecord((String) raw);
                if (problem != null) {
                    report(path + "[" + i + "]", "a warning record of the form '<epoch millis>;<issuer>;<reason>'", problem);
                }
            }
        }
    }

    /**
     * Reads one record the way the loader does and says what stops it being one.
     *
     * @param record the line as written in the file
     * @return what is wrong with it, or {@code null} when the loader would keep it
     */
    private static String whyNotARecord(final String record) {
        final String[] fields = splitRecord(record);
        if (fields.length != 3) {
            return "a record that splits into " + fields.length + " field(s) where 3 are expected";
        }
        if (!fields[0].matches("[0-9]+")) {
            return "a time that is not a number of milliseconds (\"" + fields[0] + "\")";
        }
        return null;
    }

    /**
     * Splits a record at its first two unescaped separators, which is how {@code Warnings.Warning.parse} reads it: a
     * reason may contain a separator of its own as long as it is escaped.
     */
    private static String[] splitRecord(final String record) {
        final List<String> fields = new ArrayList<>(3);
        final StringBuilder current = new StringBuilder(record.length());
        for (int i = 0; i < record.length(); i++) {
            final char c = record.charAt(i);
            if (c == '\\' && i + 1 < record.length()) {
                current.append(c).append(record.charAt(i + 1));
                i++;
                continue;
            }
            if (c == ';' && fields.size() < 2) {
                fields.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        fields.add(current.toString());
        return fields.toArray(new String[0]);
    }
}
