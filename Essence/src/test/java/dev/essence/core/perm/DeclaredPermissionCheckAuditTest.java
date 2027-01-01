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
package dev.essence.core.perm;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the declared side of {@code plugin.yml} against the gates the code actually runs.
 *
 * <p>{@link PluginYmlPermissionsTest} proves the forward direction - a node the code checks is
 * declared. This class proves the reverse: every declared node is reached by a gate, or is a
 * documented parent/grant node that exists to be given as a group. It reads the literals passed to
 * permission gates, the shared node constants, the toggle-command constructor gates, the recipient
 * gates on broadcasts, the format-suffix families, the command dispatcher's {@code essence.<command>}
 * gate and the permission values the shipped YAML files configure, so a node the code truly never
 * touches is reported instead of being hidden by a mention in a message key or a comment.</p>
 */
public class DeclaredPermissionCheckAuditTest {

    /**
     * Declared nodes that no gate checks because they exist only to be granted as a group. Each one
     * must be either a wildcard grant (a node ending in {@code .*}) or a grouping parent carrying
     * {@code children:}. A declaration that stops being a grant, or a list entry whose node the code
     * now checks, fails {@link #everyDocumentedParentNodeIsAnUncheckedGrantDeclaration()}.
     */
    private static final Map<String, String> PARENT_NODES = Collections.unmodifiableMap(parentNodes());

    /** The calls that gate a permission - a sender check, a recipient check or a meta gate. */
    private static final Pattern GATE_CALL = Pattern.compile(
        "(?:isAuthorized|isAuthorizedCached|isAuthorizedExact|isPermissionSet|isPermissionSetExact"
            + "|isOfflinePermissionSet|hasPermission|hasPermissionCached|hasMetaPermission|requireAuth"
            + "|broadcastTl|broadcast)\\s*\\("
            // A visibility helper can take the node check as a predicate; only a receiver named for authorization
            // counts, so an unrelated list.test(...) cannot pass as a permission gate.
            + "|[A-Za-z0-9_]*(?:[Aa]uthoriz|[Pp]ermission)[A-Za-z0-9_]*\\s*\\.test\\s*\\(");

    /** A toggle command declares its "for other players" node in the constructor. */
    private static final Pattern TOGGLE_GATE = Pattern.compile(
        "super\\s*\\(\\s*\"[^\"]*\"\\s*,\\s*\"(essence\\.[^\"]*)\"");

    /** Format gates append {@code .color}/{@code .format}/{@code .magic}/{@code .rgb}/{@code .url} to the base. */
    private static final Pattern FORMAT_BASE_CALL = Pattern.compile(
        "(?:formatString|formatMessage|unformatString|getSupported)\\s*\\([^,]+,\\s*\"(essence\\.[^\"]*)\"");

    private static final Pattern NODE_LITERAL = Pattern.compile("\"(essence\\.[^\"]*)\"");

    private static final Pattern NODE_TEMPLATE = Pattern.compile("essence\\.[A-Za-z0-9_.<>*-]+");

    private static final Set<String> FORMAT_SLOTS = new LinkedHashSet<>(
        Arrays.asList("color", "format", "magic", "rgb", "url"));

    /**
     * Assembled families whose suffix is bounded by the code that builds them. A generic prefix match
     * would let any unused {@code essence.warn.<anything>} pass as checked, so these families accept
     * only the suffixes the callers can actually pass. Everything not named here has a data-driven
     * suffix (world, warp, kit, mob, material, potion and so on).
     */
    private static final Map<String, Set<String>> BOUNDED_FAMILIES = boundedFamilies();

    /** Assignments of a string variable or constant, resolved so a gate argument can name one. */
    private static final Pattern STRING_ASSIGNMENT = Pattern.compile(
        "(?:final\\s+)?String\\s+([A-Za-z0-9_]+)\\s*=\\s*([^;]+);");

    private static final Pattern IDENTIFIER = Pattern.compile(
        "[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*");

    /** A shared constant declaration, collected source-wide so a gate in another class can resolve it. */
    private static final Pattern STATIC_FINAL_ASSIGNMENT = Pattern.compile(
        "(?:static\\s+final|final\\s+static)\\s+String\\s+([A-Za-z0-9_]+)\\s*=");

    /** A static import that can bring a shared node constant into a class unqualified. */
    private static final Pattern STATIC_IMPORT = Pattern.compile(
        "import\\s+static\\s+([A-Za-z0-9_.]+)\\.([A-Za-z0-9_]+)\\s*;");

    @Test
    public void everyDeclaredPermissionIsCheckedOrADocumentedParentNode() throws IOException {
        final Map<String, Object> declarations = declaredPermissionDeclarations();
        final CheckScan scan = scan();
        final Set<String> unreferenced = new TreeSet<>(declarations.keySet());
        unreferenced.removeAll(scan.checked);
        for (final String node : new TreeSet<>(unreferenced)) {
            if (scan.isChecked(node)) {
                unreferenced.remove(node);
            }
        }
        unreferenced.removeAll(PARENT_NODES.keySet());

        assertTrue(scan.checked.size() > 500,
            "the check scan found only " + scan.checked.size() + " permission nodes in src/main; expected every "
                + "command gate, feature gate and shared node constant");
        assertTrue(unreferenced.isEmpty(),
            "plugin.yml declares these permissions, but no code gate, command dispatch, dynamic family, format base or "
                + "shipped config permission reaches them, and they are not in the documented parent-node list: "
                + unreferenced);
    }

    @Test
    public void theScanIgnoresLiteralsInArgumentsAndUnusedConstants() {
        final CheckScan calls = new CheckScan();
        final String parenCode = "sender.isAuthorized(\"essence.live\", \"text (\"); log.info(\"essence.dead\");";
        scanGateCalls(parenCode, calls, resolveAssignments(parenCode), Collections.emptyMap(),
            Collections.emptyMap());
        assertTrue(calls.checked.contains("essence.live"),
            "the gate argument was not recorded: " + calls.checked);
        assertFalse(calls.checked.contains("essence.dead"),
            "a parenthesis inside a message literal let the scan read past the gate and record essence.dead");

        final CheckScan constants = new CheckScan();
        final String constantCode = "final String USED_NODE = \"essence.used\";"
            + " final String UNUSED_NODE = \"essence.unused\"; sender.isAuthorized(USED_NODE);";
        scanGateCalls(constantCode, constants, resolveAssignments(constantCode), Collections.emptyMap(),
            Collections.emptyMap());
        assertTrue(constants.checked.contains("essence.used"),
            "the constant a gate names was not resolved: " + constants.checked);
        assertFalse(constants.checked.contains("essence.unused"),
            "an unused constant was counted as a checked node: " + constants.checked);

        final CheckScan shared = new CheckScan();
        final Map<String, Set<String>> sharedConstants = new LinkedHashMap<>();
        sharedConstants.put("Nodes.SHARED_NODE", new LinkedHashSet<>(Arrays.asList("essence.shared")));
        sharedConstants.put("Other.SHARED_NODE", new LinkedHashSet<>(Arrays.asList("essence.other")));
        scanGateCalls("player.hasPermission(Nodes.SHARED_NODE);", shared, Collections.emptyMap(), sharedConstants,
            Collections.emptyMap());
        assertTrue(shared.checked.contains("essence.shared"),
            "a shared constant referenced through its class was not resolved: " + shared.checked);
        assertFalse(shared.checked.contains("essence.other"),
            "a same-named constant from another class was recorded for a qualified reference: " + shared.checked);

        final CheckScan quoted = new CheckScan();
        scanGateCalls("player.hasPermission(\"SHARED_NODE\");", quoted, Collections.emptyMap(), sharedConstants,
            Collections.emptyMap());
        assertFalse(quoted.checked.contains("essence.shared"),
            "an identifier inside a string literal was resolved as a constant: " + quoted.checked);

        final CheckScan imported = new CheckScan();
        final Map<String, String> imports = new LinkedHashMap<>();
        imports.put("SHARED_NODE", "Nodes.SHARED_NODE");
        scanGateCalls("player.hasPermission(SHARED_NODE);", imported, Collections.emptyMap(), sharedConstants,
            imports);
        assertTrue(imported.checked.contains("essence.shared"),
            "a statically imported constant was not resolved: " + imported.checked);

        final CheckScan bounded = new CheckScan();
        assertFalse(bounded.isChecked("essence.warn.list"),
            "a bounded suffix counted before any family prefix was discovered");
        bounded.prefixes.add("essence.warn.");
        assertTrue(bounded.isChecked("essence.warn.list"), "a bounded suffix the caller can pass was rejected");
        assertFalse(bounded.isChecked("essence.warn.retired"),
            "a suffix no caller can pass was accepted through the bounded family prefix");

        final CheckScan quotedCall = new CheckScan();
        scanGateCalls("log.info(\"hasPermission(\"); log.info(\"essence.audit.dead\");", quotedCall,
            Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());
        assertFalse(quotedCall.checked.contains("essence.audit.dead"),
            "a gate name inside a message literal started a scan that recorded essence.audit.dead");

        final CheckScan thisField = new CheckScan();
        final String fieldCode = "final String NODE = \"essence.live\"; player.hasPermission(this.NODE);";
        scanGateCalls(fieldCode, thisField, resolveAssignments(fieldCode), Collections.emptyMap(),
            Collections.emptyMap());
        assertTrue(thisField.checked.contains("essence.live"),
            "a this-qualified field constant was not resolved: " + thisField.checked);
    }

    @Test
    public void theScanRecognisesAuthorizationPredicateGates() {
        final CheckScan predicate = new CheckScan();
        final String code = "final String NODE = \"essence.predicate.live\";"
            + " authorized.test(NODE);"
            + " final String OTHER = \"essence.predicate.dead\"; list.test(OTHER);";
        scanGateCalls(code, predicate, resolveAssignments(code), Collections.emptyMap(), Collections.emptyMap());
        assertTrue(predicate.checked.contains("essence.predicate.live"),
            "an authorization predicate gate was not recorded: " + predicate.checked);
        assertFalse(predicate.checked.contains("essence.predicate.dead"),
            "an unrelated predicate was counted as a permission gate: " + predicate.checked);
    }

    @Test
    public void everyWildcardGrantIsDocumentedAsAParentNode() throws IOException {
        final Set<String> missing = new TreeSet<>();
        for (final String node : declaredPermissionDeclarations().keySet()) {
            if (isWildcard(node) && !PARENT_NODES.containsKey(node)) {
                missing.add(node);
            }
        }
        assertTrue(missing.isEmpty(),
            "plugin.yml declares these wildcard grants, but no code checks a wildcard and they are not in the "
                + "documented parent-node list: " + missing);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void everyDocumentedParentNodeIsAnUncheckedGrantDeclaration() throws IOException {
        final Map<String, Object> declarations = declaredPermissionDeclarations();
        final CheckScan scan = scan();
        final Map<String, String> wrong = new TreeMap<>();
        for (final Map.Entry<String, String> entry : PARENT_NODES.entrySet()) {
            final String node = entry.getKey();
            final Object raw = declarations.get(node);
            if (raw == null) {
                wrong.put(node, "not declared in plugin.yml");
                continue;
            }
            if (entry.getValue() == null || entry.getValue().trim().isEmpty()) {
                wrong.put(node, "no reason recorded");
                continue;
            }
            if (scan.isChecked(node)) {
                wrong.put(node, "the code checks it, so it no longer belongs in the parent-node list");
                continue;
            }
            final Map<String, Object> declaration = (Map<String, Object>) raw;
            if (!(declaration.get("children") instanceof Map) && !node.endsWith(".*")) {
                wrong.put(node, "neither a wildcard grant nor a grouping parent carrying children");
            }
        }
        assertTrue(wrong.isEmpty(),
            "the documented parent-node list must name only declared, unchecked grant nodes with a reason: " + wrong);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void everyDeclaredChildNodeIsDeclaredItself() throws IOException {
        final Map<String, Object> declarations = declaredPermissionDeclarations();
        final Map<String, String> missing = new TreeMap<>();
        for (final Map.Entry<String, Object> entry : declarations.entrySet()) {
            final Object raw = entry.getValue();
            final Object children = raw instanceof Map ? ((Map<String, Object>) raw).get("children") : null;
            if (!(children instanceof Map)) {
                continue;
            }
            for (final String child : ((Map<String, Object>) children).keySet()) {
                if (!declarations.containsKey(child)) {
                    missing.put(entry.getKey() + " -> " + child, "the child node is not declared");
                }
            }
        }
        assertTrue(missing.isEmpty(),
            "these declared parent nodes grant children plugin.yml never declares, so the child cannot be listed or "
                + "granted by name: " + missing);
    }

    @Test
    public void theCheckScanCoversLiteralConstantAndDispatchGates() throws IOException {
        final CheckScan scan = scan();
        for (final String node : new String[]{"essence.pvp.bypass", "essence.claim.bypass", "essence.essence",
            "essence.msg"}) {
            assertTrue(scan.isChecked(node), "the check scan missed the gate on " + node);
        }
        assertTrue(scan.prefixes.contains("essence.kits."),
            "the check scan missed the assembled family prefix essence.kits., found " + scan.prefixes);
        assertTrue(scan.formatBases.contains("essence.signs"),
            "the check scan missed the format base essence.signs, found " + scan.formatBases);
    }

    private static Map<String, String> parentNodes() {
        final Map<String, String> parents = new LinkedHashMap<>();
        parents.put("essence.exempt",
            "grouping parent for the moderator exemptions; each child (essence.ban.exempt, essence.kick.exempt, "
                + "essence.mute.exempt, ...) is the node the moderation listener checks, and no command reads the "
                + "parent itself.");
        parents.put("essence.exempt.protect",
            "nested grouping parent for the build-protection exemptions; the protection listeners check the four "
                + "children (essence.protect.exemptbreak, .exemptplacement, .exemptusage and .alerts.notrigger) "
                + "individually.");
        parents.put("essence.seen.extra",
            "grouping parent for the /seen detail nodes; /seen checks essence.seen.ip, .location, .uuid, "
                + ".firstlogin and .whitelist one at a time and never the parent.");
        parents.put("essence.gamemode.*",
            "wildcard grant covering the modes /gamemode checks individually (essence.gamemode, .others and .all, "
                + "which the children list names).");
        parents.put("essence.kits.*",
            "wildcard grant covering every essence.kits.<kit-name> node /kit checks; the kit list is data-driven, "
                + "so the wildcard cannot be enumerated as children.");
        parents.put("essence.spawner.*",
            "wildcard grant covering every essence.spawner.<mob-type> node /spawner checks when changing a "
                + "spawner's type; the mob list is the server's.");
        parents.put("essence.spawnerconvert.*",
            "wildcard grant covering every essence.spawnerconvert.<mob-type> node the block listener checks when a "
                + "spawner of another type is placed.");
        parents.put("essence.spawnmob.*",
            "wildcard grant covering every essence.spawnmob.<mob-type> node /spawnmob checks; the mob list is the "
                + "server's.");
        parents.put("essence.*",
            "root wildcard declared for operators (default: op) that grants the whole tree; the dispatcher checks "
                + "each essence.<command> node instead, so no gate reads the wildcard.");
        parents.put("essence.warp.overwrite.*",
            "wildcard grant covering every essence.warp.overwrite.<warp-name> node /setwarp checks before "
                + "replacing an existing warp; the warp names are data-driven.");
        return parents;
    }

    private static boolean isWildcard(final String node) {
        return node.endsWith(".*");
    }

    private static CheckScan scan() throws IOException {
        final CheckScan scan = new CheckScan();
        final File mainRoot = mainSourceRoot();
        final List<Path> sources;
        try (Stream<Path> walk = Files.walk(mainRoot.toPath())) {
            sources = walk.filter(path -> path.getFileName().toString().endsWith(".java"))
                .collect(Collectors.toList());
        }
        final Map<Path, String> codes = new LinkedHashMap<>();
        final Map<Path, Map<String, String>> assignmentsByFile = new LinkedHashMap<>();
        final Map<Path, Map<String, String>> importsByFile = new LinkedHashMap<>();
        final Map<String, Set<String>> sharedConstants = new LinkedHashMap<>();
        for (final Path source : sources) {
            final String code = stripComments(new String(Files.readAllBytes(source), StandardCharsets.UTF_8));
            final Map<String, String> assignments = resolveAssignments(code);
            codes.put(source, code);
            assignmentsByFile.put(source, assignments);
            importsByFile.put(source, staticImports(code));
            final String className = source.getFileName().toString().replace(".java", "");
            final Matcher names = STATIC_FINAL_ASSIGNMENT.matcher(code);
            while (names.find()) {
                final String value = assignments.get(names.group(1));
                if (value != null) {
                    sharedConstants.computeIfAbsent(className + "." + names.group(1), key -> new LinkedHashSet<>())
                        .add(value);
                }
            }
        }
        for (final Path source : sources) {
            final String code = codes.get(source);
            scanGateCalls(code, scan, assignmentsByFile.get(source), sharedConstants, importsByFile.get(source));
            scanToggleGates(code, scan);
            scanFormatBases(code, scan);
            scanPrefixLiterals(code, scan);
        }
        final Map<String, Object> root = pluginYmlRoot();
        final Object commands = root.get("commands");
        assertNotNull(commands, "plugin.yml has no commands section");
        for (final Object command : commandNames(commands)) {
            scan.checked.add("essence." + ("r".equals(command) ? "msg" : command));
        }
        scanShippedConfigPermissions(scan, mainRoot);
        return scan;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> commandNames(final Object commands) {
        if (commands instanceof Map) {
            final Set<String> names = new LinkedHashSet<>();
            for (final Object key : ((Map<String, Object>) commands).keySet()) {
                names.add(String.valueOf(key));
            }
            return names;
        }
        return Collections.emptySet();
    }

    private static void scanGateCalls(final String code, final CheckScan scan,
        final Map<String, String> assignments, final Map<String, Set<String>> sharedConstants,
        final Map<String, String> imports) {
        final Matcher matcher = GATE_CALL.matcher(maskLiterals(code));
        while (matcher.find()) {
            final int end = closeParen(code, matcher.end());
            final String snippet = code.substring(matcher.end(), end);
            addLiterals(snippet, scan);
            resolveIdentifiers(snippet, assignments, sharedConstants, imports, scan);
        }
    }

    /** Maps each class brought in by a static import to the {@code Class.NAME} keys it provides. */
    private static Map<String, String> staticImports(final String code) {
        final Map<String, String> imports = new LinkedHashMap<>();
        final Matcher matcher = STATIC_IMPORT.matcher(code);
        while (matcher.find()) {
            final String classPath = matcher.group(1);
            final String className = classPath.substring(classPath.lastIndexOf('.') + 1);
            imports.put(matcher.group(2), className + "." + matcher.group(2));
        }
        return imports;
    }

    /** Finds the parenthesis closing a call that opened just before {@code start}, skipping literal text. */
    private static int closeParen(final String code, final int start) {
        int index = start;
        int depth = 1;
        while (index < code.length() && depth > 0) {
            final char c = code.charAt(index);
            if (c == '"' || c == '\'') {
                index = skipLiteral(code, index);
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            }
            index++;
        }
        return index;
    }

    private static int skipLiteral(final String code, final int start) {
        final char quote = code.charAt(start);
        int index = start + 1;
        while (index < code.length()) {
            final char c = code.charAt(index);
            if (c == '\\') {
                index += 2;
                continue;
            }
            if (c == quote) {
                return index + 1;
            }
            index++;
        }
        return index;
    }

    private static void resolveIdentifiers(final String snippet, final Map<String, String> assignments,
        final Map<String, Set<String>> sharedConstants, final Map<String, String> imports, final CheckScan scan) {
        final String unquoted = maskLiterals(snippet);
        final Matcher matcher = IDENTIFIER.matcher(unquoted);
        while (matcher.find()) {
            final String reference = matcher.group();
            if (reference.indexOf('.') < 0) {
                final String value = assignments.get(reference);
                if (value != null) {
                    addNode(value, scan);
                    continue;
                }
                final String imported = imports.get(reference);
                if (imported != null) {
                    addShared(imported, sharedConstants, scan);
                }
                continue;
            }
            final String[] parts = reference.split("\\.");
            if (parts.length == 2 && "this".equals(parts[0])) {
                final String value = assignments.get(parts[1]);
                if (value != null) {
                    addNode(value, scan);
                }
                continue;
            }
            final String qualified = parts[parts.length - 2] + "." + parts[parts.length - 1];
            addShared(qualified, sharedConstants, scan);
        }
    }

    private static void addShared(final String qualified, final Map<String, Set<String>> sharedConstants,
        final CheckScan scan) {
        final Set<String> shared = sharedConstants.get(qualified);
        if (shared == null) {
            return;
        }
        for (final String sharedValue : shared) {
            addNode(sharedValue, scan);
        }
    }

    /** Replaces quoted string and character literals with spaces so their contents cannot look like code. */
    private static String maskLiterals(final String code) {
        final StringBuilder out = new StringBuilder(code.length());
        int index = 0;
        while (index < code.length()) {
            final char c = code.charAt(index);
            if (c == '"' || c == '\'') {
                final int end = skipLiteral(code, index);
                for (int blank = index; blank < end && blank < code.length(); blank++) {
                    out.append(' ');
                }
                index = end;
            } else {
                out.append(c);
                index++;
            }
        }
        return out.toString();
    }

    /**
     * Resolves {@code String NAME = <literal or concatenation of literals and earlier names>;} so a
     * gate passing a constant resolves to the node it names rather than a literal scan counting every
     * assignment in the tree.
     */
    private static Map<String, String> resolveAssignments(final String code) {
        final Map<String, String> resolved = new LinkedHashMap<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            final Matcher matcher = STRING_ASSIGNMENT.matcher(code);
            while (matcher.find()) {
                final String name = matcher.group(1);
                if (resolved.containsKey(name)) {
                    continue;
                }
                final String value = evaluateExpression(matcher.group(2), resolved);
                if (value != null) {
                    resolved.put(name, value);
                    changed = true;
                }
            }
        }
        return resolved;
    }

    private static String evaluateExpression(final String expression, final Map<String, String> resolved) {
        final StringBuilder value = new StringBuilder();
        int index = 0;
        boolean expectTerm = true;
        while (index < expression.length()) {
            final char c = expression.charAt(index);
            if (Character.isWhitespace(c)) {
                index++;
                continue;
            }
            if (c == '+') {
                if (expectTerm) {
                    return null;
                }
                expectTerm = true;
                index++;
                continue;
            }
            if (!expectTerm) {
                return null;
            }
            if (c == '"') {
                final int end = skipLiteral(expression, index);
                if (end > expression.length() || expression.charAt(end - 1) != '"') {
                    return null;
                }
                value.append(expression, index + 1, end - 1);
                index = end;
                expectTerm = false;
            } else if (Character.isJavaIdentifierStart(c)) {
                int end = index;
                while (end < expression.length() && Character.isJavaIdentifierPart(expression.charAt(end))) {
                    end++;
                }
                final String name = expression.substring(index, end);
                final String assigned = resolved.get(name);
                if (assigned == null) {
                    return null;
                }
                value.append(assigned);
                index = end;
                expectTerm = false;
            } else {
                return null;
            }
        }
        final String result = value.toString();
        return result.startsWith("essence.") ? result : null;
    }

    private static void scanToggleGates(final String code, final CheckScan scan) {
        final Matcher matcher = TOGGLE_GATE.matcher(code);
        while (matcher.find()) {
            addNode(matcher.group(1), scan);
        }
    }

    private static void scanFormatBases(final String code, final CheckScan scan) {
        final Matcher matcher = FORMAT_BASE_CALL.matcher(code);
        while (matcher.find()) {
            scan.formatBases.add(matcher.group(1));
        }
    }

    private static Map<String, Set<String>> boundedFamilies() {
        final Map<String, Set<String>> families = new LinkedHashMap<>();
        families.put("essence.warn.", slots("list", "clear"));
        families.put("essence.exp.", slots("set", "set.others", "give", "give.others", "take", "take.others",
            "reset", "reset.others"));
        families.put("essence.punishments.view.", slots("others", "all", "active", "expired", "permanent"));
        families.put("essence.reports.view.", slots("open", "claimed", "closed", "dismissed"));
        families.put("essence.tickets.view.", slots("open", "claimed", "closed"));
        families.put("essence.gamemode.", slots("survival", "creative", "adventure", "spectator", "others", "all"));
        return Collections.unmodifiableMap(families);
    }

    private static Set<String> slots(final String... suffixes) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(suffixes)));
    }

    private static void scanPrefixLiterals(final String code, final CheckScan scan) {
        final Matcher matcher = NODE_LITERAL.matcher(code);
        while (matcher.find()) {
            final String literal = matcher.group(1);
            if (!"essence.".equals(literal) && (literal.endsWith(".") || literal.endsWith("-"))) {
                scan.prefixes.add(literal);
            }
        }
    }

    private static void addLiterals(final String snippet, final CheckScan scan) {
        final Matcher matcher = NODE_LITERAL.matcher(snippet);
        while (matcher.find()) {
            addNode(matcher.group(1), scan);
        }
    }

    private static void addNode(final String node, final CheckScan scan) {
        if ("essence.".equals(node)) {
            // A bare "essence." prefix is the dispatcher building essence.<command>; the command
            // list above already adds each of those nodes, so a bare prefix must not swallow the
            // whole tree.
            return;
        }
        if (node.endsWith(".") || node.endsWith("-")) {
            scan.prefixes.add(node);
        } else if (node.length() > "essence.".length()) {
            scan.checked.add(node);
        }
    }

    @SuppressWarnings("unchecked")
    private static void scanShippedConfigPermissions(final CheckScan scan, final File mainRoot) throws IOException {
        final File resources = new File(mainRoot.getParentFile(), "resources");
        final File[] files = resources.listFiles();
        if (files == null) {
            return;
        }
        for (final File file : files) {
            if (!file.getName().endsWith(".yml") || "plugin.yml".equals(file.getName())) {
                continue;
            }
            final Object loaded;
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                loaded = new Yaml().load(reader);
            }
            collectConfigNodes(loaded, scan);
        }
    }

    @SuppressWarnings("unchecked")
    private static void collectConfigNodes(final Object value, final CheckScan scan) {
        if (value instanceof Map) {
            for (final Object child : ((Map<Object, Object>) value).values()) {
                collectConfigNodes(child, scan);
            }
        } else if (value instanceof List) {
            for (final Object child : (List<Object>) value) {
                collectConfigNodes(child, scan);
            }
        } else if (value instanceof String && NODE_TEMPLATE.matcher((String) value).matches()) {
            scan.checked.add((String) value);
        }
    }

    /** The nodes the scan proved the code gates, with the assembled families it saw alongside them. */
    private static final class CheckScan {

        private final Set<String> checked = new LinkedHashSet<>();

        private final Set<String> prefixes = new LinkedHashSet<>();

        private final Set<String> formatBases = new LinkedHashSet<>();

        private boolean isChecked(final String node) {
            if (this.checked.contains(node)) {
                return true;
            }
            if (isWildcard(node)) {
                return false;
            }
            for (final Map.Entry<String, Set<String>> family : BOUNDED_FAMILIES.entrySet()) {
                if (node.startsWith(family.getKey())) {
                    return this.prefixes.contains(family.getKey())
                        && family.getValue().contains(node.substring(family.getKey().length()));
                }
            }
            for (final String prefix : this.prefixes) {
                if (node.startsWith(prefix)) {
                    return true;
                }
            }
            for (final String base : this.formatBases) {
                if (node.startsWith(base + ".") && FORMAT_SLOTS.contains(node.substring(base.length() + 1))) {
                    return true;
                }
            }
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> pluginYmlRoot() throws IOException {
        final InputStream stream = DeclaredPermissionCheckAuditTest.class.getClassLoader()
            .getResourceAsStream("plugin.yml");
        assertNotNull(stream, "plugin.yml is missing from the test classpath");
        final Map<String, Object> root;
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            root = new Yaml().loadAs(reader, Map.class);
        }
        assertNotNull(root, "plugin.yml is empty");
        return root;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> declaredPermissionDeclarations() throws IOException {
        final Map<String, Object> permissions = (Map<String, Object>) pluginYmlRoot().get("permissions");
        assertNotNull(permissions, "plugin.yml has no permissions section");
        return permissions;
    }

    /**
     * Resolves {@code src/main/java}. Gradle runs tests with the module directory as the working
     * directory; the other candidates cover running from the repository root.
     */
    private static File mainSourceRoot() {
        for (final String candidate : new String[]{"src/main/java", "Essence/src/main/java",
            "../Essence/src/main/java"}) {
            final File root = new File(candidate);
            if (new File(root, "dev" + File.separator + "essence" + File.separator + "core").isDirectory()) {
                return root;
            }
        }
        throw new IllegalStateException("could not locate the core sources from " + new File(".").getAbsolutePath());
    }

    /** Blanks out comments while leaving string literals alone, so a commented-out check cannot trip the test. */
    private static String stripComments(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            final char c = source.charAt(i);
            if (source.startsWith("//", i)) {
                while (i < source.length() && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (source.startsWith("/*", i)) {
                i += 2;
                while (i < source.length() && !source.startsWith("*/", i)) {
                    i++;
                }
                i += 2;
            } else if (c == '"') {
                out.append(c);
                i++;
                while (i < source.length() && source.charAt(i) != '"') {
                    if (source.charAt(i) == '\\') {
                        out.append(source.charAt(i));
                        i++;
                    }
                    if (i < source.length()) {
                        out.append(source.charAt(i));
                        i++;
                    }
                }
                if (i < source.length()) {
                    out.append(source.charAt(i));
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
