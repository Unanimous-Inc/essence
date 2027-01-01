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
package dev.essence.core.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds every literal translation call to the arguments its message key actually uses.
 *
 * <p>Two defects sit either side of the placeholders in a message: a call that passes more arguments than the format
 * takes silently drops values the caller went to the trouble of resolving, and a format that uses a placeholder no
 * caller supplies prints {@code {n}} to the reader. The placeholder count of a key is the highest one any shipped
 * bundle uses, not only the English one, because a Bulgarian or Japanese sentence can ask for an argument the base
 * bundle does not mention.</p>
 *
 * <p>The scan resolves the key from a literal or a ternary of literals (including a ternary whose condition calls a
 * method), matches parentheses over the whole call so multi-line argument lists are read, flattens
 * {@code new Object[] {}} and checks each ternary branch against the arguments after the key. The fixture cases are
 * the red this guard can be shown to produce for each direction. Calls that deliberately pass extra values are listed
 * in {@code OPTIONAL_EXTRA_ARGUMENTS}: a server may override a message with a format that uses them, so trimming the
 * call would break that override. {@code itemType} is also an argument-free probe: it reads the raw message to decide
 * whether the current bundle embeds the id as {@code {1}} before sending the separate id line.</p>
 */
public class MessagePlaceholderCallSiteTest {

    private static final Pattern TRANSLATION_CALL = Pattern.compile(
            "(?<![\\w$])(?:new\\s+)?(sendTl|broadcastTl|tlLiteral|tlLocale|tlComponent|playerTl|tlSender|replyTl"
                    + "|tl|TranslatableException|ChargeException)\\s*\\(");

    private static final Pattern TERNARY_LITERAL_BRANCHES = Pattern.compile(
            "\\?\\s*\"([^\"\\\\\\n]*)\"\\s*:\\s*\"([^\"\\\\\\n]*)\"");

    private static final String BASE_BUNDLE = "messages.properties";

    private static final String ENGLISH_BUNDLE = "messages_en.properties";

    private static final String BRITISH_BUNDLE = "messages_en_GB.properties";

    private static final Set<String> OPTIONAL_EXTRA_ARGUMENTS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "banFormat", "bedSet", "broadcast", "backUsageMsg", "discordCommandAccountResponseNotLinked",
                    "editsignPaste", "editsignPasteLine", "giveSpawnFailure", "hologramBadId", "homeSet", "homes",
                    "invalidBanner", "itemSoldConsole", "itemType", "itemnameClear", "mailClearedAll", "mailSent",
                    "mailSentTo", "mailSentToExpire", "nickNameBlacklist", "noIgnored", "noKits", "noMail",
                    "noPlacePermission", "notEnoughMoney", "npcBadId", "sudoRun", "sudoSelf", "teleportAllRefused",
                    "teleportBottom", "teleportTop", "teleporting", "unsafeTeleportDestination", "userIsAwaySelf",
                    "userIsNotAwaySelf", "versionDevDivergedLatest", "versionErrorPlayer", "voiceSilenced",
                    "voiceSilencedTime", "warpingTo")));

    private static final Set<String> ARGUMENT_FREE_PROBES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Collections.singletonList("itemType")));

    @Test
    public void aCallThatSuppliesMoreArgumentsThanItsKeyTakesIsReported() {
        final Map<String, Integer> needs = placeholdersOf("one={0}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Object a, final Object b) {\n"
                + "        sender.sendTl(\"one\", a, b);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "the scanner did not report a call that passes two arguments to a format"
                + " with one placeholder: " + findings);
        assertTrue(findings.get(0).toString().contains("one") && findings.get(0).toString().contains("2")
                && findings.get(0).toString().contains("1"),
                "the finding does not name the key and both counts, so a failed build could not say what to fix: "
                        + findings);
    }

    @Test
    public void aFormatWithAPlaceholderNoCallerSuppliesIsReported() {
        final Map<String, Integer> needs = placeholdersOf("two={0} {1}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Object a) {\n"
                + "        sender.sendTl(\"two\", a);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "the scanner did not report a send that leaves the format's second"
                + " placeholder without an argument: " + findings);
        assertTrue(findings.get(0).toString().contains("two") && findings.get(0).toString().contains("1")
                && findings.get(0).toString().contains("2"),
                "the finding does not say that one argument arrived for two placeholders: " + findings);
    }

    @Test
    public void aTranslationThatUsesAPlaceholderNoCallSuppliesIsReported() {
        final Map<String, Map<String, Integer>> packs = new LinkedHashMap<>();
        packs.put(BASE_BUNDLE, placeholdersOf("versionMismatchAll=Version mismatch."));
        packs.put("messages_bg.properties", placeholdersOf("versionMismatchAll=Version mismatch {0}."));
        final List<Finding> findings = mismatches(maximumNeeds(packs), "class Fixture {\n"
                + "    void run() {\n"
                + "        sender.sendTl(\"versionMismatchAll\");\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "the scan kept only the base bundle's placeholders, so a translation"
                + " printing a placeholder nobody supplies went unreported: " + findings);
    }

    @Test
    public void aCompleteCallIsNotReported() {
        final Map<String, Integer> needs = placeholdersOf("one={0}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Object a) {\n"
                + "        sender.sendTl(\"one\", a);\n"
                + "    }\n"
                + "}\n");
        assertTrue(findings.isEmpty(), "the scanner reported a call whose argument count matches its key, so the"
                + " guard would fail every clean tree: " + findings);
    }

    @Test
    public void anUnqualifiedTranslationCallIsReported() {
        final Map<String, Integer> needs = placeholdersOf("one={0}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Object a, final Object b) {\n"
                + "        tlLiteral(\"one\", a, b);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "the scan ignored an unqualified call such as a statically imported"
                + " tlLiteral: " + findings);
    }

    @Test
    public void eachTernaryBranchIsCheckedAgainstTheArgumentCount() {
        final Map<String, Integer> needs = placeholdersOf("one={0}", "two={0} {1}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Object a, final Object b, final boolean flag) {\n"
                + "        sender.sendTl(flag ? \"one\" : \"two\", a, b);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "checking only the maximum placeholder count hid the surplus argument on"
                + " the shorter ternary branch: " + findings);
        assertTrue(findings.get(0).toString().contains("one"),
                "the finding did not name the shorter branch: " + findings);
    }

    @Test
    public void aCauseFirstTranslatableExceptionIsChecked() {
        final Map<String, Integer> needs = placeholdersOf("one={0}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Throwable cause) {\n"
                + "        throw new TranslatableException(cause, \"one\");\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "the scan did not check the key at index 1 of the cause-first"
                + " TranslatableException constructor: " + findings);
    }

    @Test
    public void aTernaryConditionMayCallAMethod() {
        final Map<String, Integer> needs = placeholdersOf("one={0} {1}", "two={0}");
        final List<Finding> findings = mismatches(needs, "class Fixture {\n"
                + "    void run(final Object a) {\n"
                + "        sender.sendTl(items.size() > 0 ? \"one\" : \"two\", a);\n"
                + "    }\n"
                + "}\n");
        assertEquals(1, findings.size(), "a method call in the ternary condition hid both literal branches: "
                + findings);
        assertTrue(findings.get(0).toString().contains("one"),
                "the finding did not name the short branch: " + findings);
    }

    @Test
    public void quotedTextIsNotAPlaceholderButADoubledQuoteStillIs() {
        assertEquals(0, placeholderCount("'{0}' is not a number."),
                "quoted text was counted as a placeholder, but MessageFormat prints it literally");
        assertEquals(1, placeholderCount("''{0}'' is not a number."),
                "the escaped quotes hid the placeholder outside them");
    }

    @Test
    public void theThreeAuthoredPacksUseTheSamePlaceholders() throws IOException {
        final Map<String, Map<String, Integer>> indexed = new TreeMap<>();
        for (final Map.Entry<String, URL> entry : MessageBundleFixtures.findBundles().entrySet()) {
            if (!BASE_BUNDLE.equals(entry.getKey()) && !ENGLISH_BUNDLE.equals(entry.getKey())
                    && !BRITISH_BUNDLE.equals(entry.getKey())) {
                continue;
            }
            final Map<String, Integer> counts = new TreeMap<>();
            for (final Map.Entry<String, String> message : MessageBundleFixtures.read(entry.getValue()).entrySet()) {
                counts.put(message.getKey(), placeholderCount(message.getValue()));
            }
            indexed.put(entry.getKey(), counts);
        }
        assertEquals(3, indexed.size(), "the three authored bundles were not all on the classpath: "
                + indexed.keySet());
        final List<String> drift = new ArrayList<>();
        final Map<String, Integer> base = indexed.get(BASE_BUNDLE);
        for (final String bundle : new String[] {ENGLISH_BUNDLE, BRITISH_BUNDLE}) {
            final Map<String, Integer> other = indexed.get(bundle);
            for (final Map.Entry<String, Integer> message : base.entrySet()) {
                final Integer count = other.get(message.getKey());
                if (count != null && !count.equals(message.getValue())) {
                    drift.add(bundle + ": " + message.getKey() + " uses " + count + " placeholders where "
                            + BASE_BUNDLE + " uses " + message.getValue());
                }
            }
        }
        assertTrue(drift.isEmpty(), "the authored bundles disagree on how many placeholders a key uses: " + drift);
    }

    @Test
    public void everyLiteralCallSuppliesTheArgumentsItsKeyTakes() throws IOException {
        final Map<String, Map<String, Integer>> packs = loadShippedPacks();
        assertTrue(packs.size() > 30, "the shipped message bundles did not load, found " + packs.size());
        final Map<String, Integer> needs = maximumNeeds(packs);
        assertTrue(needs.size() > 1000, "the message packs did not load their keys, found " + needs.size());

        final List<Path> sources = sourceFiles();
        assertTrue(sources.size() > 300, "the source tree was not found, found " + sources.size());

        final List<String> findings = new ArrayList<>();
        for (final Path source : sources) {
            final String code = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
            for (final Finding finding : mismatches(needs, code)) {
                findings.add(source.getFileName() + ": " + finding);
            }
        }
        findings.sort(String::compareTo);
        assertTrue(findings.isEmpty(), "these literal calls pass a different number of arguments than their key's"
                + " placeholders take, so a supplied value is dropped or a placeholder renders as literal text: "
                + findings);
    }

    private static Map<String, Map<String, Integer>> loadShippedPacks() throws IOException {
        final Map<String, Map<String, Integer>> packs = new TreeMap<>();
        for (final Map.Entry<String, URL> entry : MessageBundleFixtures.findBundles().entrySet()) {
            final Map<String, Integer> counts = new TreeMap<>();
            for (final Map.Entry<String, String> message : MessageBundleFixtures.read(entry.getValue()).entrySet()) {
                counts.put(message.getKey(), placeholderCount(message.getValue()));
            }
            packs.put(entry.getKey(), counts);
        }
        return packs;
    }

    private static Map<String, Integer> maximumNeeds(final Map<String, Map<String, Integer>> packs) {
        final Map<String, Integer> needs = new TreeMap<>();
        for (final Map<String, Integer> pack : packs.values()) {
            for (final Map.Entry<String, Integer> message : pack.entrySet()) {
                final Integer current = needs.get(message.getKey());
                if (current == null || message.getValue() > current) {
                    needs.put(message.getKey(), message.getValue());
                }
            }
        }
        return needs;
    }

    private static Map<String, Integer> placeholdersOf(final String... lines) {
        final Map<String, Integer> needs = new LinkedHashMap<>();
        for (final String line : lines) {
            final int split = line.indexOf('=');
            needs.put(line.substring(0, split), placeholderCount(line.substring(split + 1)));
        }
        return needs;
    }

    /**
     * The placeholders a message uses, by highest index plus one.
     *
     * @param text the message text
     * @return how many arguments the format takes
     */
    private static int placeholderCount(final String text) {
        final Set<Integer> indexes = placeholderIndexes(text);
        int highest = -1;
        for (final Integer index : indexes) {
            highest = Math.max(highest, index);
        }
        return highest + 1;
    }

    /**
     * The argument indexes a message text addresses, ignoring doubled quotes as MessageFormat does.
     *
     * @param text the message text
     * @return the indexes it uses
     */
    private static Set<Integer> placeholderIndexes(final String text) {
        final Set<Integer> indexes = new TreeSet<>();
        boolean quoted = false;
        int index = 0;
        while (index < text.length()) {
            final char c = text.charAt(index);
            if (c == '\'') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '\'') {
                    index += 2;
                } else {
                    quoted = !quoted;
                    index++;
                }
                continue;
            }
            if (!quoted && c == '{') {
                int end = index + 1;
                while (end < text.length() && Character.isDigit(text.charAt(end))) {
                    end++;
                }
                if (end > index + 1 && end < text.length()
                        && (text.charAt(end) == '}' || text.charAt(end) == ',')) {
                    indexes.add(Integer.parseInt(text.substring(index + 1, end)));
                }
            }
            index++;
        }
        return indexes;
    }

    private static List<Finding> mismatches(final Map<String, Integer> needs, final String source) {
        final List<Finding> findings = new ArrayList<>();
        final Matcher matcher = TRANSLATION_CALL.matcher(source);
        while (matcher.find()) {
            final String method = matcher.group(1);
            final List<String> args = arguments(source, matcher.end());
            if (args.isEmpty()) {
                continue;
            }
            final int keyIndex = keyIndex(method, args, needs.keySet());
            if (keyIndex < 0) {
                continue;
            }
            final List<String> keys = keysIn(args.get(keyIndex), needs.keySet());
            if (keys.isEmpty()) {
                continue;
            }
            int passed = 0;
            for (final String argument : args.subList(keyIndex + 1, args.size())) {
                passed += argumentCount(argument);
            }
            for (final String key : keys) {
                final int needed = needs.get(key);
                if (passed == needed) {
                    continue;
                }
                if (passed > needed && OPTIONAL_EXTRA_ARGUMENTS.contains(key)) {
                    continue;
                }
                if (passed < needed && ARGUMENT_FREE_PROBES.contains(key)) {
                    continue;
                }
                findings.add(new Finding(lineOf(source, matcher.start()), method, key, passed, needed));
            }
        }
        return findings;
    }

    private static int keyIndex(final String method, final List<String> args, final Set<String> keys) {
        if ("tlLocale".equals(method)) {
            return args.size() > 1 && !keysIn(args.get(1), keys).isEmpty() ? 1 : -1;
        }
        if ("TranslatableException".equals(method)) {
            if (!keysIn(args.get(0), keys).isEmpty()) {
                return 0;
            }
            return args.size() > 1 && !keysIn(args.get(1), keys).isEmpty() ? 1 : -1;
        }
        if ("broadcastTl".equals(method)) {
            for (int index = 0; index < args.size(); index++) {
                if (!keysIn(args.get(index), keys).isEmpty()) {
                    return index;
                }
            }
            return -1;
        }
        return keysIn(args.get(0), keys).isEmpty() ? -1 : 0;
    }

    private static List<String> keysIn(final String expression, final Set<String> keys) {
        final String trimmed = expression.trim();
        final Matcher ternary = TERNARY_LITERAL_BRANCHES.matcher(trimmed);
        final List<String> branches = new ArrayList<>();
        while (ternary.find()) {
            for (int group = 1; group <= ternary.groupCount(); group++) {
                if (keys.contains(ternary.group(group))) {
                    branches.add(ternary.group(group));
                }
            }
        }
        if (!branches.isEmpty()) {
            return branches;
        }
        if (trimmed.indexOf('(') >= 0 || trimmed.indexOf("->") >= 0) {
            return Collections.emptyList();
        }
        final List<String> found = new ArrayList<>();
        int index = trimmed.indexOf('"');
        while (index >= 0) {
            final int end = trimmed.indexOf('"', index + 1);
            if (end < 0) {
                break;
            }
            final String literal = trimmed.substring(index + 1, end);
            if (keys.contains(literal)) {
                found.add(literal);
            }
            index = trimmed.indexOf('"', end + 1);
        }
        return found;
    }

    private static int argumentCount(final String argument) {
        final String trimmed = argument.trim();
        if (trimmed.startsWith("new Object[")) {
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

    private static int lineOf(final String source, final int offset) {
        int line = 1;
        for (int index = 0; index < offset && index < source.length(); index++) {
            if (source.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static List<Path> sourceFiles() throws IOException {
        final List<Path> files = new ArrayList<>();
        for (final String module : new String[] {"Essence", "EssenceDiscord", "EssenceXMPP"}) {
            final Path root = moduleSourceRoot(module);
            if (root == null) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(root)) {
                files.addAll(walk.filter(path -> path.getFileName().toString().endsWith(".java"))
                        .collect(Collectors.toList()));
            }
        }
        return files;
    }

    private static Path moduleSourceRoot(final String module) {
        for (final String candidate : new String[] {module + "/src/main/java", "../" + module + "/src/main/java",
            "../../" + module + "/src/main/java"}) {
            final Path root = Paths.get(candidate);
            if (Files.isDirectory(root)) {
                return root;
            }
        }
        return null;
    }

    private static final class Finding {

        private final int line;

        private final String method;

        private final String key;

        private final int passed;

        private final int needed;

        private Finding(final int line, final String method, final String key, final int passed, final int needed) {
            this.line = line;
            this.method = method;
            this.key = key;
            this.passed = passed;
            this.needed = needed;
        }

        @Override
        public String toString() {
            return "line " + this.line + " " + this.method + "(" + this.key + ") supplies " + this.passed
                    + " argument(s) for " + this.needed + " placeholder(s)";
        }
    }
}
