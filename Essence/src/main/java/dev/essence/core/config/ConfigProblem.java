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
package dev.essence.core.config;

import org.spongepowered.configurate.loader.ParsingException;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One reason a candidate configuration was refused.
 *
 * <p>A parse failure carries the line and column the parser stopped at. A schema failure carries the key the reader
 * could not use, because the admin's next action is to fix that one entry and reload again. Both carry what the reader
 * expected, so the message says what to write rather than only that something is wrong.</p>
 */
public final class ConfigProblem {
    private static final Pattern POSITION = Pattern.compile("line (\\d+), column (\\d+)");
    private static final String IN_READER = "in 'reader'";
    private static final String EXPECTED = "expected ";
    private static final String BUT_FOUND = ", but found ";
    private static final String VALID_YAML = "valid YAML";

    private final String file;
    private final int line;
    private final int column;
    private final String key;
    private final String expected;
    private final String found;
    private final String context;

    private ConfigProblem(final String file, final int line, final int column, final String key, final String expected,
                          final String found, final String context) {
        this.file = file;
        this.line = line;
        this.column = column;
        this.key = key;
        this.expected = expected;
        this.found = found;
        this.context = context;
    }

    /**
     * Describes a file the YAML parser refused, at the position it refused it.
     *
     * <p>Configurate reports the failure as a {@link ParsingException} with no position of its own and a generic
     * message; the mark and the expectation live in the cause, the parser's own message. Both are read out of it here
     * so the refusal says which line to open and what the parser expected there.</p>
     *
     * @param file the file that was parsed
     * @param cause the parser's exception
     * @return a problem naming the file, the line, the column and what the parser expected
     */
    public static ConfigProblem parseFailure(final File file, final ParsingException cause) {
        int line = cause.line();
        int column = cause.column();
        String expected = VALID_YAML;
        String found = null;
        String context = null;
        for (final String rawLine : parserMessage(cause).split("\n")) {
            final String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith(IN_READER)) {
                final Matcher position = POSITION.matcher(trimmed);
                if (position.find()) {
                    line = Integer.parseInt(position.group(1));
                    column = Integer.parseInt(position.group(2));
                }
                continue;
            }
            if (context == null) {
                context = trimmed;
            }
            if (!trimmed.startsWith(EXPECTED)) {
                continue;
            }
            expected = trimmed;
            final int foundAt = trimmed.indexOf(BUT_FOUND);
            if (foundAt >= 0) {
                expected = trimmed.substring(EXPECTED.length(), foundAt);
                found = trimmed.substring(foundAt + BUT_FOUND.length());
            }
        }
        return new ConfigProblem(file.getPath(), line, column, null, expected, found, context);
    }

    /**
     * The parser's own account of the failure, which is the deepest message that names a position.
     *
     * @param cause what the loader threw
     * @return the most specific message there is
     */
    private static String parserMessage(final ParsingException cause) {
        Throwable deepest = cause;
        while (deepest.getCause() != null && deepest.getCause() != deepest) {
            deepest = deepest.getCause();
        }
        final String message = deepest.getMessage();
        return message == null ? "" : message;
    }

    /**
     * Describes a key whose value the reader cannot use, in the words of the rule that refused it.
     *
     * @param file the file holding the key
     * @param key the path of the key as it is spelled in the file
     * @param expected what the reader needs there
     * @param found what the file holds instead
     * @return a problem naming the file, the key and the expectation
     */
    public static ConfigProblem of(final File file, final String key, final String expected, final String found) {
        return new ConfigProblem(file.getPath(), 0, 0, key, expected, found, null);
    }

    /**
     * Describes a file the reload was asked to read but which is not there.
     *
     * @param file the missing file
     * @return a problem naming the file and the expectation
     */
    public static ConfigProblem missing(final File file) {
        return new ConfigProblem(file.getPath(), 0, 0, null, "an existing file", "the file is missing", null);
    }

    public String file() {
        return this.file;
    }

    public int line() {
        return this.line;
    }

    public String key() {
        return this.key;
    }

    public String expected() {
        return this.expected;
    }

    /**
     * Renders the problem as one line an admin can act on: which file, where, what was expected, what was found.
     *
     * @return the rendered problem
     */
    public String describe() {
        final StringBuilder text = new StringBuilder(this.file);
        if (this.line > 0) {
            text.append(" line ").append(this.line);
            if (this.column > 0) {
                text.append(", column ").append(this.column);
            }
        }
        if (this.key != null) {
            text.append(" '").append(this.key).append('\'');
        }
        text.append(": expected ").append(this.expected);
        if (this.found != null) {
            text.append(", found ").append(this.found);
        }
        if (this.context != null && this.line > 0) {
            text.append(" (").append(this.context).append(')');
        }
        return text.toString();
    }

    @Override
    public String toString() {
        return this.describe();
    }
}
