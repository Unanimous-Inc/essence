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
package dev.essence.core.messaging;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the one defect a message key can carry that nothing else catches: a send that passes fewer arguments than the
 * key's placeholders take, which renders a literal {@code {n}} to whoever reads the line.
 *
 * <p>The scan in {@code shortSends} matches parentheses over each call expression, so an argument that continues on
 * the next line is counted, flattens {@code new Object[] {}}, skips string literals and nested calls, resolves both
 * branches of a ternary key, and compares the argument count with the highest {@code {n}} the key's text uses. A
 * line-based pass cannot do this: it both invents rows whose arguments sit on the following line and misses rows
 * whose arguments are spread over several.
 *
 * <p>The three fixture cases are the red this guard can be shown to produce. They cannot fail on today's tree,
 * because no send in it is short, so the fixtures stand in for the defect and prove the scanner reports one when it
 * is there rather than reporting nothing whatever it is handed. The last case is the scan itself.
 */
public class MessagePlaceholderCountTest {

    @Test
    public void aSendWithFewerArgumentsThanPlaceholdersIsReported() {
        final Map<String, Integer> needs = placeholdersOf(
                "bountyPlaced=You placed a bounty of {0} on {1}. The pool is {2}.");
        final List<String> reportedCalls = shortSends(needs, "class Fixture {\n"
                + "    void run(final Object a) {\n"
                + "        sender.sendTl(\"bountyPlaced\", a);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, reportedCalls.size(), "the scanner did not report a send that passes one argument to a key with"
            + " three placeholders, so it cannot report the defect this case exists for: " + reportedCalls);
        assertTrue(reportedCalls.get(0).contains("bountyPlaced") && reportedCalls.get(0).contains("3")
                && reportedCalls.get(0).contains("1"),
            "the finding does not name the key and both counts, so a failing build would not say what to fix: "
                + reportedCalls);
    }

    @Test
    public void anArgumentOnTheNextLineIsCounted() {
        final Map<String, Integer> needs = placeholdersOf(
                "bountyPlaced=You placed a bounty of {0} on {1}. The pool is {2}.");
        final List<String> reportedCalls = shortSends(needs, "class Fixture {\n"
                + "    void run(final Object a, final Object b) {\n"
                + "        sender.sendTl(\"bountyPlaced\", a,\n"
                + "                b);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, reportedCalls.size(), "the scanner lost an argument that continues on the next line, which is the"
            + " mistake a line-based pass makes: " + reportedCalls);
        assertTrue(reportedCalls.get(0).contains("2"),
            "the finding does not say that two arguments arrived, so the count it reports is not the call's: "
                + reportedCalls);
    }

    @Test
    public void aShortObjectArrayIsReportedAndACompleteCallIsNot() {
        final Map<String, Integer> needs = placeholdersOf("bountyNotify={0} placed a bounty of {1} on {2}.");
        final List<String> reported = shortSends(needs, "class Fixture {\n"
                + "    void run(final Object a, final Object b) {\n"
                + "        ess.broadcastTl(null, \"essence.bounty.notify\", \"bountyNotify\","
                + " new Object[] {a, b});\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, reported.size(), "the scanner did not flatten new Object[] {}, so the array form is invisible"
            + " to it: " + reported);
        assertTrue(reported.get(0).contains("2"),
            "the finding does not count the array's two entries, so the flattened count is not the array's: "
                + reported);

        final List<String> complete = shortSends(needs, "class Fixture {\n"
                + "    void run(final Object a, final Object b, final Object c) {\n"
                + "        ess.broadcastTl(null, \"essence.bounty.notify\", \"bountyNotify\","
                + " new Object[] {a, b, c});\n"
                + "        sender.sendTl(\"bountyNotify\", a, b, c);\n"
                + "    }\n"
                + "}\n");
        assertTrue(complete.isEmpty(), "the scanner reported a send whose arguments match its key, so it reports"
            + " everything it is handed and the guard proves nothing: " + complete);
    }

    @Test
    public void everySendInTheCorePassesAsManyArgumentsAsItsKeyTakes() throws IOException {
        final Map<String, Integer> needs = new TreeMap<>();
        loadInto(needs, "/messages.properties");
        loadInto(needs, "/messages_en.properties");
        assertTrue(needs.size() > 1000, "the message bundles did not load from the classpath, found " + needs.size()
            + " keys, so this case would pass by scanning nothing");

        final Path root = sourceRoot().toPath();
        final List<Path> sources;
        try (Stream<Path> walk = Files.walk(root)) {
            sources = walk.filter(path -> path.getFileName().toString().endsWith(".java"))
                .collect(Collectors.toList());
        }
        assertTrue(sources.size() > 300, "the core sources were not found under " + root + ", found " + sources.size());

        final List<String> reportedCalls = new ArrayList<>();
        for (final Path source : sources) {
            final String code = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
            for (final String finding : shortSends(needs, code)) {
                reportedCalls.add(source.getFileName() + ": " + finding);
            }
        }
        assertTrue(reportedCalls.isEmpty(),
            "these sends pass fewer arguments than their key's placeholders take, so the reader is shown a literal"
                + " {n}: " + reportedCalls);
    }

    /**
     * Reads a {@code .properties} file from the classpath and records the number of placeholders for each key.
     *
     * @param into the map to fill
     * @param resource the classpath resource
     * @throws IOException when the resource cannot be read
     */
    private static void loadInto(final Map<String, Integer> into, final String resource) throws IOException {
        final InputStream stream = MessagePlaceholderCountTest.class.getResourceAsStream(resource);
        assertTrue(stream != null, resource + " is not on the test classpath");
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            final Properties properties = new Properties();
            properties.load(reader);
            for (final String key : properties.stringPropertyNames()) {
                into.put(key, placeholderCount(properties.getProperty(key)));
            }
        }
    }

    /**
     * Builds a placeholder table from {@code key=text} lines, for the fixture cases.
     *
     * @param lines the fixture bundle
     * @return each key's placeholder count
     */
    private static Map<String, Integer> placeholdersOf(final String... lines) {
        final Map<String, Integer> needs = new LinkedHashMap<>();
        for (final String line : lines) {
            final int split = line.indexOf('=');
            needs.put(line.substring(0, split), placeholderCount(line.substring(split + 1)));
        }
        return needs;
    }

    /**
     * The highest placeholder index in a message, plus one, or zero for a message with none.
     *
     * @param text the message text
     * @return how many arguments the message takes
     */
    private static int placeholderCount(final String text) {
        int highest = -1;
        int index = text.indexOf('{');
        while (index >= 0) {
            int end = index + 1;
            while (end < text.length() && Character.isDigit(text.charAt(end))) {
                end++;
            }
            if (end > index + 1 && end < text.length() && text.charAt(end) == '}') {
                highest = Math.max(highest, Integer.parseInt(text.substring(index + 1, end)));
            }
            index = text.indexOf('{', index + 1);
        }
        return highest + 1;
    }

    /**
     * Finds every {@code sendTl} and {@code broadcastTl} call whose argument count is below its key's placeholder
     * count.
     *
     * <p>{@code tl} and {@code tlLiteral} are deliberately not scanned: they read a message instead of sending one, and
     * one caller compares the result to decide whether the running locale's key carries a second placeholder.
     *
     * @param needs each key's placeholder count
     * @param source the Java source to scan
     * @return one finding per short send
     */
    private static List<String> shortSends(final Map<String, Integer> needs, final String source) {
        final List<String> findings = new ArrayList<>();
        int from = 0;
        while (true) {
            final int sendTl = source.indexOf(".sendTl(", from);
            final int broadcastTl = source.indexOf(".broadcastTl(", from);
            if (sendTl < 0 && broadcastTl < 0) {
                return findings;
            }
            final boolean isSend = broadcastTl < 0 || (sendTl >= 0 && sendTl < broadcastTl);
            final int call = isSend ? sendTl : broadcastTl;
            from = call + 1;
            final int open = call + (isSend ? ".sendTl(".length() : ".broadcastTl(".length());
            final List<String> args = arguments(source, open);
            if (args.isEmpty()) {
                continue;
            }
            final int keyIndex = isSend ? 0 : (args.size() >= 4 ? 2 : 1);
            if (keyIndex >= args.size()) {
                continue;
            }
            final int needed = neededFor(needs, args.get(keyIndex));
            if (needed < 1) {
                continue;
            }
            int passed = 0;
            for (final String argument : args.subList(keyIndex + 1, args.size())) {
                passed += argumentCount(argument);
            }
            if (passed < needed) {
                final int line = lineOf(source, call);
                findings.add("line " + line + " sends " + args.get(keyIndex).trim() + " with " + passed
                    + " argument(s) for " + needed + " placeholder(s)");
            }
        }
    }

    /**
     * The placeholder count for the key expression, taking the highest of both branches when it is a ternary.
     *
     * @param needs each key's placeholder count
     * @param expression the key expression as written
     * @return the number of arguments the expression's keys take
     */
    private static int neededFor(final Map<String, Integer> needs, final String expression) {
        int needed = -1;
        final String trimmed = expression.trim();
        if (trimmed.length() > 1 && trimmed.charAt(0) == '"' && trimmed.charAt(trimmed.length() - 1) == '"'
                && trimmed.indexOf('"', 1) == trimmed.length() - 1) {
            final Integer direct = needs.get(trimmed.substring(1, trimmed.length() - 1));
            return direct == null ? -1 : direct;
        }
        int index = trimmed.indexOf('"');
        while (index >= 0) {
            final int end = trimmed.indexOf('"', index + 1);
            if (end < 0) {
                break;
            }
            final Integer count = needs.get(trimmed.substring(index + 1, end));
            if (count != null) {
                needed = Math.max(needed, count);
            }
            index = trimmed.indexOf('"', end + 1);
        }
        return needed;
    }

    /**
     * Splits one argument expression into the number of arguments it contributes, flattening an {@code Object[]} into
     * its entries.
     *
     * @param argument one top-level argument as written
     * @return how many values the call receives from it
     */
    private static int argumentCount(final String argument) {
        final String trimmed = argument.trim();
        if (trimmed.startsWith("new Object[]")) {
            final int open = trimmed.indexOf('{');
            final int close = trimmed.lastIndexOf('}');
            if (open < 0 || close <= open) {
                return 1;
            }
            final List<String> entries = split(trimmed.substring(open + 1, close), ',');
            return entries.isEmpty() ? 0 : entries.size();
        }
        return trimmed.isEmpty() ? 0 : 1;
    }

    /**
     * Reads the top-level arguments of a call whose opening parenthesis ends at {@code open}.
     *
     * @param source the source being scanned
     * @param open the index just past the opening parenthesis
     * @return the arguments, trimmed and in order
     */
    private static List<String> arguments(final String source, final int open) {
        final StringBuilder body = new StringBuilder();
        int depth = 1;
        boolean inString = false;
        boolean escaped = false;
        int index = open;
        while (index < source.length() && depth > 0) {
            final char c = source.charAt(index);
            if (inString) {
                body.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
                body.append(c);
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
                body.append(c);
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth > 0) {
                    body.append(c);
                }
            } else {
                body.append(c);
            }
            index++;
        }
        return split(body.toString(), ',');
    }

    /**
     * Splits an argument list on the separators that sit outside any nested brackets or string literal.
     *
     * @param body the text between the parentheses
     * @param separator the separator to split on
     * @return the trimmed parts, with empty parts dropped
     */
    private static List<String> split(final String body, final char separator) {
        final List<String> parts = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < body.length(); index++) {
            final char c = body.charAt(index);
            if (inString) {
                current.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (c == separator && depth == 0) {
                if (!current.toString().trim().isEmpty()) {
                    parts.add(current.toString().trim());
                }
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        if (!current.toString().trim().isEmpty()) {
            parts.add(current.toString().trim());
        }
        return parts;
    }

    /**
     * The one-based line number of an offset.
     *
     * @param source the scanned source
     * @param offset the offset to locate
     * @return its line number
     */
    private static int lineOf(final String source, final int offset) {
        int line = 1;
        for (int index = 0; index < offset && index < source.length(); index++) {
            if (source.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    /**
     * Resolves {@code Essence/src/main/java}. Gradle runs tests with the module directory as the working directory; the
     * other candidates cover running from the repository root.
     */
    private static File sourceRoot() {
        for (final String candidate : new String[] {"src/main/java", "Essence/src/main/java",
            "../Essence/src/main/java"}) {
            final File root = new File(candidate, "dev" + File.separator + "essence");
            if (root.isDirectory()) {
                return new File(candidate);
            }
        }
        throw new IllegalStateException("could not locate the core sources from "
            + new File(".").getAbsolutePath());
    }
}
