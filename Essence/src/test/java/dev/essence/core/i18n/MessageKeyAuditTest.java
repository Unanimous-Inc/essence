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

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Walks the source for every message-key lookup and holds the three authored bundles to it.
 *
 * <p>Two defects sit either side of the key table and neither parity test can see them: a key the code asks for that
 * no bundle defines, which renders as {@code [key]} to the player; and a key the base bundle defines that no code
 * asks for, which is a line waiting to be reworded or removed. Both are checked here against the base, English and
 * British bundles, since those are the three this repository authors.</p>
 *
 * <p>A lookup is read from the source rather than from a hand-maintained list: literal arguments to the translation
 * calls and their in-repo wrappers, the ternary branches, and the key families the code builds dynamically — a
 * command's description and usage chain, the chat-type format and permission lines, and the four mail formats.
 * Every string literal in the source that names a base key counts as a reference too, which is how keys held in an
 * enum or a map field are reached without naming every holder.</p>
 *
 * <p>The fixture cases are the red this guard can be shown to produce: one missing lookup, one dead base key and one
 * command usage line whose description key is absent each pass through the same scan and must be reported.</p>
 */
public class MessageKeyAuditTest {

    private static final String BASE = "messages.properties";

    private static final String EN = "messages_en.properties";

    private static final String EN_GB = "messages_en_GB.properties";

    private static final List<String> AUTHORED = Collections.unmodifiableList(Arrays.asList(BASE, EN, EN_GB));

    private static final List<String> KEY_CALLS = Collections.unmodifiableList(Arrays.asList(
            "tlLiteral", "tlLocale", "sendTl", "broadcastTl", "playerTl", "tlComponent", "tlSender", "hasKey",
            "tl", "replyTl", "TranslatableException", "ChargeException"));

    private static final List<String> MAIL_KEYS = Collections.unmodifiableList(Arrays.asList(
            "mailFormatNew", "mailFormatNewRead", "mailFormatNewTimed", "mailFormatNewReadTimed"));

    private static final Pattern STRING_LITERAL = Pattern.compile("\"([^\"\\\\\\n]*)\"");

    private static final Pattern TERNARY_BRANCHES = Pattern.compile("\\?\\s*\"([^\"]*)\"\\s*:\\s*\"([^\"]*)\"");

    private static final Pattern ONLY_LITERAL = Pattern.compile("^\\s*\\(?\\s*\"([^\"]*)\"\\s*\\)?\\s*$");

    @Test
    public void aKeyLookedUpButMissingFromAPackIsReported() {
        final String source = "class Fixture {\n"
                + "    void run() {\n"
                + "        sender.sendTl(\"keyNoPackCarries\");\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("keyEveryPackCarries", "text");
        final Map<String, Map<String, String>> packs = packMap(base);
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> missing = missingFromPacks(referenced, packs);
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("keyNoPackCarries")),
                "the audit did not report a literal sendTl key that no pack defines, so it cannot catch the "
                        + "missing-key defect this case exists for: " + missing);
    }

    @Test
    public void aBaseKeyLookedUpNowhereIsReported() {
        final String source = "class Fixture {\n"
                + "    void run() {\n"
                + "        sender.sendTl(\"keyEveryPackCarries\");\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = new LinkedHashMap<>();
        base.put("keyEveryPackCarries", "text");
        base.put("keyNothingLooksUp", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> unused = unusedBaseKeys(base.keySet(), referenced, source);
        assertTrue(unused.contains("keyNothingLooksUp"),
                "the audit did not report a base key that no lookup reaches, so it cannot catch the dead-key "
                        + "defect this case exists for: " + unused);
    }

    @Test
    public void aCommandUsageLineWithoutItsDescriptionKeyIsReported() {
        final Map<String, String> base = new LinkedHashMap<>();
        base.put("demoCommandUsage1", "/<command>");
        final Set<String> referenced = new LinkedHashSet<>();
        referenced.addAll(dynamicKeys(base.keySet(), Collections.<String>emptySet(),
                Collections.singleton("demo"), Collections.<String>emptySet()));
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("demoCommandUsage1Description")),
                "the audit did not derive the usage description EssenceCommand looks up beside a numbered usage "
                        + "line, so a command missing that key would pass: " + missing);
    }

    @Test
    public void aKeyPassedThroughAnAlertWrapperIsReported() {
        final String source = "class Fixture {\n"
                + "    void run(Object user, Object item) {\n"
                + "        build.alert(user, item, \"keyOnlyInAlertWrapper\");\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("keyEveryPackCarries", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("keyOnlyInAlertWrapper")),
                "the audit did not read the key AntiBuild.alert forwards to tlLiteral/playerTl, so a missing alert "
                        + "key would pass: " + missing);
    }

    @Test
    public void aTernaryKeyInTheSenderFreeBroadcastIsReported() {
        final String source = "class Fixture {\n"
                + "    void run(boolean flag, Object value) {\n"
                + "        ess.broadcastTl(flag ? \"broadcastLeftKey\" : \"broadcastRightKey\", value);\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("keyEveryPackCarries", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("broadcastLeftKey"))
                        && missing.stream().anyMatch(finding -> finding.contains("broadcastRightKey")),
                "the audit did not treat a ternary first argument as the sender-free broadcastTl key, so both "
                        + "branches escaped: " + missing);
    }

    @Test
    public void anEnumHeldKeyIsStillRequiredInEveryPack() {
        final String source = "class Fixture {\n"
                + "    enum Kind {\n"
                + "        A(\"enumHeldKey\");\n"
                + "        private final String prefixKey;\n"
                + "        Kind(final String prefixKey) { this.prefixKey = prefixKey; }\n"
                + "    }\n"
                + "    void run() {\n"
                + "        use(Kind.A.prefixKey);\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("keyEveryPackCarries", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("enumHeldKey")),
                "the audit did not read a key held in an enum constructor argument, so deleting it from every pack "
                        + "would escape the missing-key check: " + missing);
    }

    @Test
    public void aTernaryInsideTheSenderIsNotMistakenForTheKey() {
        final String source = "class Fixture {\n"
                + "    void run(boolean flag) {\n"
                + "        ess.broadcastTl(ess.getUser(flag ? \"Alice\" : \"Bob\"), \"broadcastKey\");\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("broadcastKey", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        assertTrue(referenced.contains("broadcastKey"), "the audit did not take the second argument of the sender "
                + "overload as the key: " + referenced);
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().noneMatch(finding -> finding.contains("Alice") || finding.contains("Bob")),
                "the audit read the sender's ternary branches as keys, so it would report false missing keys: "
                        + missing);
    }

    @Test
    public void aKeyHeldInALocalVariableIsStillRequiredInEveryPack() {
        final String source = "class Fixture {\n"
                + "    void run(final Object sender) {\n"
                + "        String tlKey = \"localVariableKey\";\n"
                + "        sender.sendTl(tlKey);\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("keyEveryPackCarries", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("localVariableKey")),
                "the audit did not resolve a literal assigned to a local key variable, so deleting it from every "
                        + "pack would escape the missing-key check: " + missing);
    }

    @Test
    public void aParenthesizedTernaryInTheSenderFreeBroadcastIsReported() {
        final String source = "class Fixture {\n"
                + "    void run(boolean flag, Object value) {\n"
                + "        ess.broadcastTl((flag ? \"parenLeftKey\" : \"parenRightKey\"), value);\n"
                + "    }\n"
                + "}\n";
        final Map<String, String> base = Collections.singletonMap("keyEveryPackCarries", "text");
        final Set<String> referenced = referencedKeys(Collections.singletonList(source), base.keySet(),
                Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet());
        final List<String> missing = missingFromPacks(referenced, packMap(base));
        assertTrue(missing.stream().anyMatch(finding -> finding.contains("parenLeftKey"))
                        && missing.stream().anyMatch(finding -> finding.contains("parenRightKey")),
                "the audit did not look through the parentheses around a sender-free ternary key: " + missing);
    }

    @Test
    public void everyMessageKeyLookedUpInSourceResolvesInAllThreePacks() throws IOException {
        final Map<String, Map<String, String>> packs = readAuthoredPacks();
        final List<String> sources = sourceTexts();
        final Set<String> referenced = referencedKeys(sources, packs.get(BASE).keySet(), pluginCommandNames(),
                commandConstructorNames(), chatTypeKeys());
        assertTrue(referenced.size() > 1000, "the scan found only " + referenced.size() + " referenced key(s), so it "
                + "would pass while looking up almost nothing");
        final List<String> missing = missingFromPacks(referenced, packs);
        assertTrue(missing.isEmpty(), "these message keys are looked up by the source but do not resolve in every "
                + "authored pack, so the player sees the key or an empty line: " + missing);
    }

    @Test
    public void everyBaseKeyIsReferencedBySource() throws IOException {
        final Map<String, Map<String, String>> packs = readAuthoredPacks();
        final List<String> sources = sourceTexts();
        final Set<String> referenced = referencedKeys(sources, packs.get(BASE).keySet(), pluginCommandNames(),
                commandConstructorNames(), chatTypeKeys());
        final List<String> unused = unusedBaseKeys(packs.get(BASE).keySet(), referenced, join(sources));
        assertTrue(unused.isEmpty(), "these keys are defined in " + BASE + " and no lookup in the source reaches "
                + "them, so they are dead lines that can be removed or wired: " + unused);
    }

    @Test
    public void theThreeAuthoredPacksCarryTheSameKeys() throws IOException {
        final Map<String, Map<String, String>> packs = readAuthoredPacks();
        final Set<String> base = new TreeSet<>(packs.get(BASE).keySet());
        for (final String bundle : AUTHORED) {
            final Set<String> theirs = new TreeSet<>(packs.get(bundle).keySet());
            final Set<String> missing = new TreeSet<>(base);
            missing.removeAll(theirs);
            final Set<String> extra = new TreeSet<>(theirs);
            extra.removeAll(base);
            assertTrue(missing.isEmpty() && extra.isEmpty(), bundle + " is out of step with " + BASE
                    + ": missing " + missing + ", extra " + extra);
        }
    }

    /**
     * Reads the three packs this repository authors from the test classpath, the way the plugin reads them.
     *
     * @return each pack's key-to-value map
     * @throws IOException when a bundle is not on the classpath or cannot be read
     */
    private static Map<String, Map<String, String>> readAuthoredPacks() throws IOException {
        final Map<String, Map<String, String>> packs = new LinkedHashMap<>();
        for (final String bundle : AUTHORED) {
            final URL url = MessageKeyAuditTest.class.getResource("/" + bundle);
            assertNotNull(url, bundle + " is not on the test classpath");
            packs.put(bundle, MessageBundleFixtures.read(url));
        }
        return packs;
    }

    /**
     * Reports every referenced key that is absent or valueless in any authored pack.
     *
     * @param referenced the keys the source looks up
     * @param packs each pack's values
     * @return one finding per missing key and pack
     */
    private static List<String> missingFromPacks(final Set<String> referenced,
            final Map<String, Map<String, String>> packs) {
        final List<String> missing = new ArrayList<>();
        for (final String key : referenced) {
            for (final String bundle : AUTHORED) {
                final String value = packs.get(bundle).get(key);
                if (value == null || value.trim().isEmpty()) {
                    missing.add(bundle + ": " + key);
                }
            }
        }
        return missing;
    }

    /**
     * Reports every base key no lookup reaches.
     *
     * @param baseKeys the base pack's keys
     * @param referenced the keys the lookup scan reached
     * @param source the joined source text
     * @return the base keys that are neither referenced nor named by a matching source literal
     */
    private static List<String> unusedBaseKeys(final Set<String> baseKeys, final Set<String> referenced,
            final String source) {
        final Set<String> literals = new LinkedHashSet<>();
        final Matcher matcher = STRING_LITERAL.matcher(source);
        while (matcher.find()) {
            literals.add(matcher.group(1));
        }
        final Set<String> used = new LinkedHashSet<>(referenced);
        for (final String literal : literals) {
            if (baseKeys.contains(literal)) {
                used.add(literal);
            }
        }
        final List<String> unused = new ArrayList<>();
        for (final String key : baseKeys) {
            if (!used.contains(key)) {
                unused.add(key);
            }
        }
        Collections.sort(unused);
        return unused;
    }

    /**
     * Scans source text for keys the translation calls and their wrappers look up, then adds the families the code
     * builds dynamically.
     *
     * @param sources every main-source file's text
     * @param baseKeys the base pack's keys, used to stop a numbered usage chain where the code stops
     * @param pluginCommands the command names in every module's plugin.yml
     * @param commandNames the command names passed to EssenceCommand's constructor
     * @param chatTypes the ChatType keys the chat handler formats
     * @return every key the source references
     */
    private static Set<String> referencedKeys(final List<String> sources, final Set<String> baseKeys,
            final Set<String> pluginCommands, final Set<String> commandNames, final Set<String> chatTypes) {
        final Set<String> referenced = new LinkedHashSet<>();
        for (final String source : sources) {
            final Map<String, Set<String>> assignments = literalAssignments(source);
            for (final String callName : KEY_CALLS) {
                collectCallLiterals(source, callName, referenced, assignments);
            }
            collectHelperLiterals(source, referenced);
            collectEnumKeyLiterals(source, referenced);
        }
        referenced.addAll(dynamicKeys(baseKeys, pluginCommands, commandNames, chatTypes));
        return referenced;
    }

    /**
     * Collects the string literals passed to an enum whose constructor or fields name a key, since those values are
     * reached through a member access rather than a literal at the call site.
     *
     * @param source the source text
     * @param into the set to add to
     */
    private static void collectEnumKeyLiterals(final String source, final Set<String> into) {
        final Matcher declaration = Pattern.compile("\\benum\\s+\\w+\\s*\\{").matcher(source);
        while (declaration.find()) {
            final int open = declaration.end() - 1;
            final int close = matchingBrace(source, open);
            if (close < 0) {
                continue;
            }
            final String body = source.substring(open + 1, close);
            if (!body.contains("Key")) {
                continue;
            }
            final int semicolon = body.indexOf(';');
            final String constants = semicolon >= 0 ? body.substring(0, semicolon) : body;
            final Matcher literal = STRING_LITERAL.matcher(constants);
            while (literal.find()) {
                into.add(literal.group(1));
            }
        }
    }

    /**
     * Finds the closing brace matching the one at {@code open}, skipping string literals.
     *
     * @param source the source text
     * @param open the index of the opening brace
     * @return the index of its matching brace, or -1 when the source ends first
     */
    private static int matchingBrace(final String source, final int open) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = open; index < source.length(); index++) {
            final char c = source.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        return -1;
    }

    /**
     * Collects literal keys from one lookup call in the source.
     *
     * @param source the source text
     * @param callName the method or constructor name
     * @param into the set to add to
     * @param assignments literal values assigned to local variables in this source
     */
    private static void collectCallLiterals(final String source, final String callName, final Set<String> into,
            final Map<String, Set<String>> assignments) {
        final Matcher matcher = Pattern.compile("\\b" + Pattern.quote(callName) + "\\s*\\(").matcher(source);
        while (matcher.find()) {
            final List<String> args = arguments(source, matcher.end());
            if (args.isEmpty()) {
                continue;
            }
            int keyIndex = 0;
            if ("tlLocale".equals(callName)) {
                keyIndex = 1;
            } else if ("broadcastTl".equals(callName)) {
                keyIndex = broadcastKeyIndex(args);
            } else if ("TranslatableException".equals(callName) || "ChargeException".equals(callName)) {
                if (literalKeys(args.get(0)).isEmpty() && args.size() > 1) {
                    keyIndex = 1;
                }
            }
            if (keyIndex < args.size()) {
                final String keyArgument = args.get(keyIndex).trim();
                final List<String> literals = literalKeys(keyArgument);
                if (!literals.isEmpty()) {
                    into.addAll(literals);
                } else if (assignments.containsKey(keyArgument)) {
                    into.addAll(assignments.get(keyArgument));
                }
            }
        }
    }

    /**
     * Collects the string literals assigned to local variables, so a key held in a variable and passed to a
     * translation call is still required.
     *
     * @param source the source text
     * @return each assigned variable's literal values
     */
    private static Map<String, Set<String>> literalAssignments(final String source) {
        final Map<String, Set<String>> assignments = new LinkedHashMap<>();
        final Matcher matcher = Pattern.compile("\\b(\\w+)\\s*=\\s*\"([^\"\\\\\\n]*)\"\\s*;").matcher(source);
        while (matcher.find()) {
            if (matcher.group(2).isEmpty()) {
                continue;
            }
            final String variable = matcher.group(1);
            if (!assignments.containsKey(variable)) {
                assignments.put(variable, new LinkedHashSet<>());
            }
            assignments.get(variable).add(matcher.group(2));
        }
        return assignments;
    }

    /**
     * Collects literal keys from the in-repo helpers that forward a key to a translation call.
     *
     * @param source the source text
     * @param into the set to add to
     */
    private static void collectHelperLiterals(final String source, final Set<String> into) {
        final List<String> helpers = Arrays.asList("text", "alert", "tell", "say", "answerLater",
                "fallBackFromRandomSpawn", "replyTl");
        for (final String helper : helpers) {
            final Matcher matcher = Pattern.compile("\\b" + Pattern.quote(helper) + "\\s*\\(").matcher(source);
            while (matcher.find()) {
                final List<String> args = arguments(source, matcher.end());
                if ("text".equals(helper) || "alert".equals(helper)) {
                    if (args.size() < 3) {
                        continue;
                    }
                } else if (!"replyTl".equals(helper) && args.size() < 2) {
                    continue;
                }
                final int keyIndex = "text".equals(helper) || "alert".equals(helper) ? 2
                        : ("replyTl".equals(helper) ? 0 : 1);
                if (keyIndex < args.size()) {
                    into.addAll(literalKeys(args.get(keyIndex)));
                }
            }
        }
    }

    /**
     * Chooses the key argument of a {@code broadcastTl} call from its overload shape.
     *
     * @param args the call's arguments
     * @return the index of the key argument
     */
    private static int broadcastKeyIndex(final List<String> args) {
        final String first = args.get(0).trim();
        if (isKeyExpression(first)) {
            return 0;
        }
        final String second = args.size() > 1 ? args.get(1).trim() : "";
        if (second.contains("->")) {
            final String third = args.size() > 2 ? args.get(2).trim() : "";
            if ("true".equals(third) || "false".equals(third)) {
                return 3;
            }
            return 2;
        }
        if (second.startsWith("\"") && second.contains("essence.")) {
            return 2;
        }
        return 1;
    }

    /**
     * Reports whether the whole expression is a string literal or a top-level ternary, so a ternary nested inside a
     * sender call is not mistaken for the key argument.
     *
     * @param expression the first argument expression
     * @return true when the expression itself is a key expression
     */
    private static boolean isKeyExpression(final String expression) {
        final String trimmed = stripOuterParentheses(expression);
        if (ONLY_LITERAL.matcher(trimmed).matches()) {
            return true;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        boolean question = false;
        boolean colon = false;
        for (int index = 0; index < trimmed.length(); index++) {
            final char c = trimmed.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            } else if (depth == 0 && c == '?') {
                question = true;
            } else if (depth == 0 && c == ':' && question) {
                colon = true;
            }
        }
        return question && colon;
    }

    /**
     * Strips balanced parentheses wrapping the whole expression.
     *
     * @param expression the expression to unwrap
     * @return the expression without its outer parentheses
     */
    private static String stripOuterParentheses(final String expression) {
        String trimmed = expression.trim();
        while (trimmed.startsWith("(")) {
            final int close = matchingParenthesis(trimmed, 0);
            if (close != trimmed.length() - 1) {
                break;
            }
            trimmed = trimmed.substring(1, close).trim();
        }
        return trimmed;
    }

    /**
     * Finds the closing parenthesis matching the one at {@code open}, skipping string literals.
     *
     * @param text the expression
     * @param open the index of the opening parenthesis
     * @return the index of its match, or -1 when none closes it
     */
    private static int matchingParenthesis(final String text, final int open) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = open; index < text.length(); index++) {
            final char c = text.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        return -1;
    }

    /**
     * Resolves the literal keys a key argument names: a single string, a comparison's two literal branches, or a
     * concatenation of literals.
     *
     * @param expression the argument expression
     * @return the key literals in it, or an empty set when the expression is computed from a variable
     */
    private static List<String> literalKeys(final String expression) {
        final String trimmed = expression.trim();
        final List<String> keys = new ArrayList<>();
        final Matcher only = ONLY_LITERAL.matcher(trimmed);
        if (only.matches()) {
            keys.add(only.group(1));
            return keys;
        }
        final Matcher branches = TERNARY_BRANCHES.matcher(trimmed);
        while (branches.find()) {
            keys.add(branches.group(1));
            keys.add(branches.group(2));
        }
        return keys;
    }

    /**
     * Builds the key families the code constructs at runtime.
     *
     * @param baseKeys the base pack's keys
     * @param pluginCommands every module plugin.yml's command names
     * @param commandNames the command names passed to EssenceCommand's constructor
     * @param chatTypes the ChatType keys
     * @return the dynamically referenced keys
     */
    private static Set<String> dynamicKeys(final Set<String> baseKeys, final Set<String> pluginCommands,
            final Set<String> commandNames, final Set<String> chatTypes) {
        final Set<String> keys = new LinkedHashSet<>();
        for (final String command : pluginCommands) {
            keys.add(command + "CommandDescription");
            keys.add(command + "CommandUsage");
        }
        for (final String command : commandNames) {
            for (int index = 1; baseKeys.contains(command + "CommandUsage" + index); index++) {
                keys.add(command + "CommandUsage" + index);
                keys.add(command + "CommandUsage" + index + "Description");
            }
        }
        for (final String chatType : chatTypes) {
            keys.add(chatType + "Format");
            keys.add("notAllowedTo" + Character.toUpperCase(chatType.charAt(0)) + chatType.substring(1));
        }
        keys.addAll(MAIL_KEYS);
        return keys;
    }

    /**
     * Reads the command names declared by every module's plugin.yml, since CommandDataTask harvests description and
     * usage records for each of them from the base message bundle.
     *
     * @return the command names
     * @throws IOException when a plugin.yml cannot be read
     */
    private static Set<String> pluginCommandNames() throws IOException {
        final Set<String> names = new LinkedHashSet<>();
        final Path root = repositoryRoot().toPath();
        try (Stream<Path> walk = Files.walk(root)) {
            for (final Path path : walk.filter(candidate -> candidate.toString().replace('\\', '/')
                    .endsWith("/src/main/resources/plugin.yml")).collect(Collectors.toList())) {
                final String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                boolean inCommands = false;
                for (final String line : text.split("\n")) {
                    if (line.matches("^commands:.*")) {
                        inCommands = true;
                        continue;
                    }
                    if (inCommands) {
                        if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0))) {
                            inCommands = false;
                            continue;
                        }
                        final Matcher matcher = Pattern.compile("^  ([A-Za-z0-9_]+):").matcher(line);
                        if (matcher.find()) {
                            names.add(matcher.group(1));
                        }
                    }
                }
            }
        }
        return names;
    }

    /**
     * Reads the command names passed to EssenceCommand's constructor from the source files that declare commands.
     *
     * @return the command names
     * @throws IOException when a source file cannot be read
     */
    private static Set<String> commandConstructorNames() throws IOException {
        final Set<String> names = new LinkedHashSet<>();
        final Pattern constructor = Pattern.compile("\\b(?:super|this)\\s*\\(\\s*\"([^\"]+)\"");
        for (final Path source : sourceFiles()) {
            final String text = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
            final String path = source.toString().replace('\\', '/');
            if (!path.contains("/commands/") && !text.contains("EssenceCommand") && !text.contains("EssenceLoopCommand")) {
                continue;
            }
            final Matcher matcher = constructor.matcher(text);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    /**
     * Reads the lower-case keys of the reachable ChatType constants, which the chat handler uses to build its format
     * and permission-denial keys.
     *
     * @return the chat type keys, without {@code UNKNOWN}
     * @throws IOException when ChatType.java cannot be read
     */
    private static Set<String> chatTypeKeys() throws IOException {
        final Set<String> keys = new LinkedHashSet<>();
        for (final Path source : sourceFiles()) {
            if (!"ChatType.java".equals(source.getFileName().toString())) {
                continue;
            }
            final String text = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
            final int start = text.indexOf("enum ChatType {");
            final int end = text.indexOf(';', start);
            if (start < 0 || end < 0) {
                continue;
            }
            final String body = text.substring(start + "enum ChatType {".length(), end);
            final Matcher constant = Pattern.compile("(?m)^\\s*([A-Z][A-Z0-9_]*)\\b").matcher(body);
            while (constant.find()) {
                final String name = constant.group(1);
                if (!"UNKNOWN".equals(name)) {
                    keys.add(name.toLowerCase(java.util.Locale.ENGLISH));
                }
            }
        }
        return keys;
    }

    /**
     * Reads every main-source file in the repository.
     *
     * @return the source paths
     * @throws IOException when the tree cannot be walked
     */
    private static List<Path> sourceFiles() throws IOException {
        final Path root = repositoryRoot().toPath();
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(path -> path.getFileName().toString().endsWith(".java"))
                    .filter(path -> path.toString().replace('\\', '/').contains("/src/main/java/"))
                    .collect(Collectors.toList());
        }
    }

    /**
     * Reads every main-source file in the repository as text.
     *
     * @return the file contents
     * @throws IOException when a file cannot be read
     */
    private static List<String> sourceTexts() throws IOException {
        final List<String> texts = new ArrayList<>();
        for (final Path path : sourceFiles()) {
            texts.add(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
        }
        return texts;
    }

    /**
     * Resolves the repository root by walking up to the directory that holds the core module.
     *
     * @return the repository root
     */
    private static File repositoryRoot() {
        File dir = new File(".").getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "Essence/src/main/java").isDirectory()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("could not locate the repository root from "
                + new File(".").getAbsolutePath());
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
     * Splits an argument list on separators outside brackets and string literals.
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
     * Builds the three-pack map for a fixture from one base bundle.
     *
     * @param base the fixture's base bundle
     * @return the three packs, all carrying the fixture
     */
    private static Map<String, Map<String, String>> packMap(final Map<String, String> base) {
        final Map<String, Map<String, String>> packs = new LinkedHashMap<>();
        for (final String bundle : AUTHORED) {
            packs.put(bundle, base);
        }
        return packs;
    }

    /**
     * Joins source texts with newlines.
     *
     * @param sources the source texts
     * @return the joined text
     */
    private static String join(final List<String> sources) {
        final StringBuilder builder = new StringBuilder();
        for (final String source : sources) {
            builder.append(source).append('\n');
        }
        return builder.toString();
    }
}
