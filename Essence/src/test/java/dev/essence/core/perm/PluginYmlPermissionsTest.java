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
import java.util.Collections;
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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards {@code plugin.yml} against drift: every permission node the core code checks with a
 * literal string argument must also be declared there.
 *
 * <p>Bukkit has no default policy for a node it does not know about, so an undeclared node
 * silently falls back to "operators only" and never shows up in permission listings. Only
 * literal arguments are inspected by the main scan, so a node that is assembled at runtime is
 * out of scope there; the per-command scan below covers the potion command's assembled node.</p>
 */
public class PluginYmlPermissionsTest {

    /**
     * Nodes that are checked in code but deliberately left undeclared. Add an entry here only
     * with a comment on the same lines explaining why the node must stay out of plugin.yml.
     */
    private static final Set<String> EXEMPT = Collections.emptySet();

    /** Selector nodes whose default decides whether a stock server exposes @a/@p/@r/@s at all. */
    private static final String[] SELECTOR_NODES = {"essence.selectors.use", "essence.selectors.all",
        "essence.selectors.random", "essence.selectors.closest", "essence.selectors.self"};

    /**
     * The two per-command teleport cooldown bypasses. Their siblings
     * ({@code essence.teleport.cooldown.bypass}, {@code essence.feed.cooldown.bypass},
     * {@code essence.heal.cooldown.bypass}, {@code essence.commandcooldowns.bypass}) carry no
     * {@code default:} line, i.e. op; these two are the exception and must match the family.
     */
    private static final String[] TELEPORT_COOLDOWN_BYPASS_NODES = {"essence.teleport.cooldown.bypass.back", "essence.teleport.cooldown.bypass.tpa"};

    /**
     * The two gates the core assembles from a value the server owns - a world name and a configured random-teleport
     * location - so no literal scan and no per-command listing saw them. {@code /time} checks
     * {@code essence.time.world.<world>} (Commandtime) and {@code /tpr} checks {@code essence.tpr.location.<location>}
     * (Commandtpr).
     */
    private static final String[] ASSEMBLED_FAMILY_TEMPLATES = {"essence.time.world.<world-name>", "essence.tpr.location.<location>"};

    private static final Pattern CHECK = Pattern.compile(
        "(?:isAuthorized|isAuthorizedCached|isAuthorizedExact|isPermissionSet|isOfflinePermissionSet|hasPermission)"
            + "\\s*\\(\\s*\"(essence\\.[^\"]*)\"");
    private static final Pattern TOGGLE = Pattern.compile("super\\(\\s*\"[^\"]*\"\\s*,\\s*\"(essence\\.[^\"]*)\"");
    private static final Pattern ASSEMBLED_PREFIX = Pattern.compile("\"(essence\\.[A-Za-z0-9_.]*\\.)\"\\s*\\+");

    @Test
    public void everyCheckedPermissionIsDeclared() throws IOException {
        final Set<String> declared = declaredPermissions();
        final File root = coreSourceRoot();
        final Set<String> checked = new TreeSet<>();
        final List<Path> sources;

        try (Stream<Path> walk = Files.walk(root.toPath())) {
            sources = walk.filter(path -> path.getFileName().toString().endsWith(".java"))
                .collect(Collectors.toList());
        }

        for (final Path source : sources) {
            final String code = stripComments(new String(Files.readAllBytes(source), StandardCharsets.UTF_8));
            collect(CHECK, code, checked);
            collect(TOGGLE, code, checked);
        }

        final Set<String> missing = new LinkedHashSet<>(checked);
        missing.removeAll(declared);
        missing.removeAll(EXEMPT);

        assertTrue(checked.size() > 100, "expected to find the permission checks in " + root + ", found " + checked.size());
        assertTrue(missing.isEmpty(),
            "these permissions are checked in code but not declared in plugin.yml: " + missing);
    }

    /**
     * The per-potion node is assembled ({@code "essence.potion." + potionName}), so the literal scan
     * above skips it. This pins the other half of that contract: every prefix the potion command
     * assembles must have a wildcard child in plugin.yml, so changing one without the other fails
     * here instead of leaving a declared node no code checks or a checked node no manifest declares.
     */
    @Test
    public void potionCommandAssembledNodesAreDeclared() throws IOException {
        final Set<String> declared = declaredPermissions();
        final File source = new File(new File(coreSourceRoot(), "commands"), "Commandpotion.java");
        assertTrue(source.isFile(), "missing " + source);
        final String code = stripComments(new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        final Set<String> prefixes = new TreeSet<>();
        final Matcher matcher = ASSEMBLED_PREFIX.matcher(code);
        while (matcher.find()) {
            prefixes.add(matcher.group(1));
        }

        assertTrue(prefixes.contains("essence.potion."),
            "expected Commandpotion to check the per-potion node as essence.potion.<potion-name>, found " + prefixes);

        final Set<String> undeclared = new TreeSet<>();
        for (final String prefix : prefixes) {
            boolean wildcardDeclared = false;
            for (final String node : declared) {
                if (node.startsWith(prefix) && node.endsWith(">")) {
                    wildcardDeclared = true;
                    break;
                }
            }
            if (!wildcardDeclared) {
                undeclared.add(prefix + "<...>");
            }
        }
        assertTrue(undeclared.isEmpty(),
            "Commandpotion assembles these permissions but plugin.yml declares no wildcard child for them: " + undeclared);
    }

    /**
     * Bukkit applies these defaults to every player, so {@code default: true} would hand the
     * selector to anyone on a stock server. Staff-only means {@code default: op}; a permission
     * plugin can still grant each node by name.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void selectorNodesAreStaffOnlyByDefault() throws IOException {
        final Map<String, Object> permissions = declaredPermissionDeclarations();
        final Map<String, String> free = new TreeMap<>();
        for (final String node : SELECTOR_NODES) {
            final Map<String, Object> declaration = (Map<String, Object>) permissions.get(node);
            assertNotNull(declaration, node + " is not declared in plugin.yml");
            final Object declaredDefault = declaration.get("default");
            if (!"op".equals(String.valueOf(declaredDefault))) {
                free.put(node, String.valueOf(declaredDefault));
            }
        }

        assertTrue(free.isEmpty(), "these selector permissions must default to op: " + free);
    }

    /**
     * The two per-command teleport cooldown bypasses must read as op by default, the same as the rest of the bypass
     * family, so a stock server has the teleport cooldown on. A node with no {@code default:} line is op; only an
     * explicit {@code default: true} (or any non-op value) is a failure. The parent bypass node is the control that
     * shows the expectation came from the family rather than from this test.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void teleportCooldownBypassIsOpByDefault() throws IOException {
        final Map<String, Object> permissions = declaredPermissionDeclarations();
        final Map<String, Object> parent = (Map<String, Object>) permissions.get("essence.teleport.cooldown.bypass");
        assertNotNull(parent, "essence.teleport.cooldown.bypass is not declared in plugin.yml");
        assertTrue(parent.get("default") == null || "op".equals(String.valueOf(parent.get("default"))),
            "the parent bypass must default to op as the family control, but it declares default: "
                + parent.get("default"));

        final Map<String, String> free = new TreeMap<>();
        for (final String node : TELEPORT_COOLDOWN_BYPASS_NODES) {
            final Map<String, Object> declaration = (Map<String, Object>) permissions.get(node);
            assertNotNull(declaration, node + " is not declared in plugin.yml");
            final Object declaredDefault = declaration.get("default");
            // Absent (op) and explicit "op" both pass; a non-null value that is not op is the defect.
            if (declaredDefault != null && !"op".equals(String.valueOf(declaredDefault))) {
                free.put(node, String.valueOf(declaredDefault));
            }
        }

        assertTrue(free.isEmpty(),
            "these teleport cooldown bypass nodes still default to a value a stock player holds, so the cooldown is "
                + "off by default; they must read op like the rest of the bypass family: " + free);
    }

    /**
     * A node the plugin assembles from a world or location name is invisible to both scans above, so an operator
     * reading {@code plugin.yml} never learns the gate exists and the plugin's own permission listings never show it.
     * Each family needs a declared template, and that template must grant nothing: the default is {@code false}
     * because the code decides the gate, and an operator already resolves the node through {@code essence.*}, so
     * {@code default: op} here would describe an access the code never gave.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void assembledWorldAndLocationGatesAreDeclaredAndGrantNothing() throws IOException {
        final Map<String, Object> permissions = declaredPermissionDeclarations();
        final Map<String, String> wrong = new TreeMap<>();
        for (final String node : ASSEMBLED_FAMILY_TEMPLATES) {
            final Map<String, Object> declaration = (Map<String, Object>) permissions.get(node);
            if (declaration == null) {
                wrong.put(node, "not declared");
                continue;
            }
            final Object declaredDefault = declaration.get("default");
            if (!"false".equals(String.valueOf(declaredDefault))) {
                wrong.put(node, "default: " + declaredDefault);
            }
        }
        assertTrue(wrong.isEmpty(),
            "Commandtime gates /time per world on essence.time.world.<world> and Commandtpr gates /tpr per location on "
                + "essence.tpr.location.<location>. Both names are assembled, so no literal scan sees them, and each "
                + "must be declared with default: false so the declaration documents the gate without granting it: "
                + wrong);
    }

    /**
     * {@code MetaItemStack} assembles its meta gate as {@code "essence.itemspawn.meta-" + metaPerm} and the
     * potion multiple-effect gate as {@code "essence.potions.multiple"}, so the literal scan above cannot see
     * those nodes. Every literal gate the method passes must still be declared in {@code plugin.yml}.
     */
    @Test
    public void itemSpawnMetaNodesAreDeclared() throws IOException {
        final Set<String> declared = declaredPermissions();
        final File source = new File(coreSourceRoot(), "MetaItemStack.java");
        assertTrue(source.isFile(), "missing " + source);
        final String code = stripComments(new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));

        final Set<String> assembled = new TreeSet<>();
        final Matcher itemSpawn = Pattern.compile(
                "hasMetaPermission\\s*\\(\\s*sender\\s*,\\s*\"([A-Za-z0-9-]+)\"\\s*,[^,]+,\\s*true\\s*,\\s*ess\\s*\\)")
                .matcher(code);
        while (itemSpawn.find()) {
            assembled.add("essence.itemspawn.meta-" + itemSpawn.group(1));
        }
        final Matcher base = Pattern.compile(
                "hasMetaPermission\\s*\\(\\s*sender\\s*,\\s*\"([A-Za-z0-9.]+)\"\\s*,[^,]+,\\s*false\\s*,\\s*ess\\s*\\)")
                .matcher(code);
        while (base.find()) {
            assembled.add("essence." + base.group(1));
        }

        assertTrue(assembled.contains("essence.itemspawn.meta-vanilla"),
                "expected MetaItemStack to gate vanilla meta on essence.itemspawn.meta-vanilla, found " + assembled);
        final Set<String> undeclared = new TreeSet<>();
        for (final String node : assembled) {
            if (!declared.contains(node)) {
                undeclared.add(node);
            }
        }
        assertTrue(undeclared.isEmpty(),
                "MetaItemStack gates these assembled permissions but plugin.yml does not declare them: " + undeclared);
    }

    private static void collect(final Pattern pattern, final String code, final Set<String> into) {
        final Matcher matcher = pattern.matcher(code);
        while (matcher.find()) {
            final String node = matcher.group(1);
            // A trailing "." or "-" is an assembled prefix such as "essence.kits." + name, not a node.
            if (!node.endsWith(".") && !node.endsWith("-") && node.length() > "essence.".length()) {
                into.add(node);
            }
        }
    }

    private static Set<String> declaredPermissions() throws IOException {
        return new LinkedHashSet<>(declaredPermissionDeclarations().keySet());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> declaredPermissionDeclarations() throws IOException {
        final InputStream stream = PluginYmlPermissionsTest.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertNotNull(stream, "plugin.yml is missing from the test classpath");
        final Map<String, Object> permissions;
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            final Map<String, Object> root = new Yaml().loadAs(reader, Map.class);
            assertNotNull(root, "plugin.yml is empty");
            permissions = (Map<String, Object>) root.get("permissions");
        }
        assertNotNull(permissions, "plugin.yml has no permissions section");
        return permissions;
    }

    /**
     * Resolves {@code dev/essence/core}. Gradle runs tests with the module directory as the working
     * directory; the other candidates cover running from the repository root.
     */
    private static File coreSourceRoot() {
        final String relative = "dev" + File.separator + "essence" + File.separator + "core";
        for (final String candidate : new String[]{"src/main/java", "Essence/src/main/java", "../Essence/src/main/java"}) {
            final File core = new File(new File(candidate), relative);
            if (core.isDirectory()) {
                return core;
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
