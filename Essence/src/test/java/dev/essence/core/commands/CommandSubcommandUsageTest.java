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
package dev.essence.core.commands;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Holds every declared subcommand against the help a player can read.
 *
 * <p>A command that dispatches on its first argument declares those subcommands through
 * {@link EssenceCommand#getSubcommands()}. The set has to appear in the {@code plugin.yml} usage line and in the
 * message packs' usage lines, and no help line may still name a word the command no longer dispatches. The numbered
 * help lines also have to carry the argument placeholders the command declares, in that order, because a swapped
 * pair reads as a command that takes the opposite arguments.</p>
 *
 * <p>The slice audited here is the command families with the most subcommands: the auction house ({@code /ah}),
 * the player market ({@code /market}), crates, quests, the mob-stack spawner commands ({@code /spawner}), the NPC
 * manager ({@code /npc}) and the {@code /essence} tree. Admin commands outside the slice still declare nothing and
 * are skipped.</p>
 */
public class CommandSubcommandUsageTest {

    private static final List<String> BUNDLES = Collections.unmodifiableList(Arrays.asList(
            "messages.properties", "messages_en.properties", "messages_en_GB.properties"));

    private static final List<String> AUDITED_COMMANDS = Collections.unmodifiableList(Arrays.asList(
            "ah", "market", "crates", "quests", "spawner", "npc", "essence"));

    private static final Pattern COMMAND_LABEL = Pattern.compile("/<command>|/[A-Za-z][A-Za-z0-9_-]*");

    private static final Pattern ACTION_WORD = Pattern.compile("[a-z][a-z0-9-]*");

    @Test
    public void testWalkedCommandsDeclareSubcommands() throws Exception {
        final Map<String, EssenceCommand> commands = loadCommands();
        final Set<String> declared = new LinkedHashSet<>();
        for (final Map.Entry<String, EssenceCommand> entry : commands.entrySet()) {
            if (!entry.getValue().getSubcommands().isEmpty()) {
                declared.add(entry.getKey());
            }
        }
        assertTrue(declared.containsAll(AUDITED_COMMANDS),
                "the subcommand walk stopped finding a command in the audited slice: " + declared);
    }

    @Test
    public void testUsageNamesEveryDeclaredSubcommandAndNoStaleOne() throws Exception {
        final Map<String, String> pluginUsages = readPluginUsages();
        final Map<String, Properties> bundleMap = readBundleMap();
        final List<String> failures = new ArrayList<>();

        for (final Map.Entry<String, EssenceCommand> entry : loadCommands().entrySet()) {
            final String name = entry.getKey();
            final Map<String, String> subcommands = entry.getValue().getSubcommands();
            if (subcommands.isEmpty()) {
                continue;
            }

            final String pluginUsage = pluginUsages.get(name);
            if (pluginUsage == null) {
                failures.add(name + ": plugin.yml declares no usage line");
            } else {
                checkUsageWords(name + " plugin.yml usage", pluginUsage, subcommands.keySet(), failures);
            }

            for (final String bundle : BUNDLES) {
                final Properties properties = bundleMap.get(bundle);
                final String summary = properties.getProperty(name + "CommandUsage");
                if (summary == null) {
                    failures.add(name + ": " + bundle + " has no " + name + "CommandUsage");
                } else {
                    checkUsageWords(name + " " + bundle + " summary", summary, subcommands.keySet(), failures);
                }

                final List<List<String>> numbered = numberedLines(properties, name);
                if (numbered.isEmpty()) {
                    failures.add(name + ": " + bundle + " has no numbered help lines");
                    continue;
                }
                final Set<String> described = new LinkedHashSet<>();
                for (final List<String> line : numbered) {
                    if (line.isEmpty()) {
                        continue;
                    }
                    final String first = line.get(0);
                    if (ACTION_WORD.matcher(first).matches()) {
                        if (subcommands.containsKey(first)) {
                            described.add(first);
                        } else {
                            failures.add(name + ": " + bundle + " help line names stale subcommand '" + first
                                    + "' in " + join(line));
                        }
                    }
                }
                final Set<String> allWords = new LinkedHashSet<>();
                allWords.addAll(described);
                if (summary != null) {
                    allWords.addAll(actionWords(summary));
                }
                for (final String subcommand : subcommands.keySet()) {
                    if (!allWords.contains(subcommand)) {
                        failures.add(name + ": " + bundle + " names no help line for subcommand '" + subcommand + "'");
                    }
                    if (!described.contains(subcommand)) {
                        failures.add(name + ": " + bundle + " has no numbered help line starting with '"
                                + subcommand + "'");
                    }
                }
            }
        }

        assertTrue(failures.isEmpty(), "help text is out of step with the registered subcommands: "
                + String.join("\n  - ", failures));
    }

    @Test
    public void testNumberedHelpLinesMatchDeclaredArgumentOrder() throws Exception {
        final Map<String, Properties> bundleMap = readBundleMap();
        final List<String> failures = new ArrayList<>();
        for (final Map.Entry<String, EssenceCommand> entry : loadCommands().entrySet()) {
            final String name = entry.getKey();
            final Map<String, String> subcommands = entry.getValue().getSubcommands();
            if (subcommands.isEmpty()) {
                continue;
            }
            for (final String bundle : BUNDLES) {
                final Properties properties = bundleMap.get(bundle);
                for (final List<String> line : numberedLines(properties, name)) {
                    if (line.isEmpty() || !subcommands.containsKey(line.get(0))) {
                        continue;
                    }
                    final String subcommand = line.get(0);
                    final List<String> expected = signatureTokens(subcommands.get(subcommand));
                    final List<String> actual = line.subList(1, line.size());
                    if (!expected.equals(actual)) {
                        failures.add(name + ": " + bundle + " /" + name + " " + subcommand + " documents "
                                + join(actual) + " but declares " + join(expected));
                    }
                }
            }
        }
        assertTrue(failures.isEmpty(), "the help lines show the wrong arguments for these subcommands: "
                + String.join("\n  - ", failures));
    }

    private static void checkUsageWords(final String where, final String usage, final Set<String> declared,
                                        final List<String> failures) {
        final Set<String> words = actionWords(usage);
        for (final String expected : declared) {
            if (!words.contains(expected)) {
                failures.add(where + " does not name subcommand '" + expected + "': " + usage);
            }
        }
        for (final String word : words) {
            if (!declared.contains(word)) {
                failures.add(where + " names stale subcommand '" + word + "': " + usage);
            }
        }
    }

    private static Map<String, EssenceCommand> loadCommands() throws Exception {
        final URL location = EssenceCommand.class.getResource("EssenceCommand.class");
        assertNotNull(location, "the Essence classes are not on the test classpath");
        final List<String> classNames = new ArrayList<>();
        if ("file".equals(location.getProtocol())) {
            final Path packagePath = Paths.get(location.toURI()).getParent();
            try (Stream<Path> paths = Files.walk(packagePath)) {
                final List<Path> classes = new ArrayList<>();
                paths.filter(path -> path.toString().endsWith(".class")).forEach(classes::add);
                Collections.sort(classes);
                for (final Path path : classes) {
                    final String relative = packagePath.relativize(path).toString();
                    if (relative.indexOf('$') < 0) {
                        classNames.add("dev.essence.core.commands."
                                + relative.substring(0, relative.length() - ".class".length())
                                .replace('/', '.').replace('\\', '.'));
                    }
                }
            }
        } else if ("jar".equals(location.getProtocol())) {
            final JarURLConnection connection = (JarURLConnection) location.openConnection();
            try (JarFile jar = connection.getJarFile()) {
                final String prefix = "dev/essence/core/commands/";
                final List<String> entries = new ArrayList<>();
                final Enumeration<JarEntry> jarEntries = jar.entries();
                while (jarEntries.hasMoreElements()) {
                    final JarEntry entry = jarEntries.nextElement();
                    final String name = entry.getName();
                    if (entry.isDirectory() || !name.startsWith(prefix) || !name.endsWith(".class")
                            || name.indexOf('$') >= 0) {
                        continue;
                    }
                    entries.add(name);
                }
                Collections.sort(entries);
                for (final String name : entries) {
                    classNames.add(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
                }
            }
        } else {
            fail("the Essence classes are in an unsupported location: " + location);
        }

        final Map<String, EssenceCommand> commands = new TreeMap<>();
        for (final String className : classNames) {
            final Class<?> type = Class.forName(className, false, EssenceCommand.class.getClassLoader());
            if (!EssenceCommand.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())) {
                continue;
            }
            try {
                if (type.getMethod("getSubcommands").getDeclaringClass() == EssenceCommand.class) {
                    continue;
                }
            } catch (final NoSuchMethodException notADeclaredSubcommandCommand) {
                continue;
            }
            final Constructor<?> constructor;
            try {
                constructor = type.getDeclaredConstructor();
            } catch (final NoSuchMethodException noNoArgConstructor) {
                continue;
            }
            final EssenceCommand command = (EssenceCommand) constructor.newInstance();
            commands.put(command.getName(), command);
        }
        return commands;
    }

    private static Map<String, String> readPluginUsages() throws Exception {
        final InputStream stream = EssenceCommand.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertNotNull(stream, "plugin.yml is not on the test classpath");
        final Map<String, String> usages = new TreeMap<>();
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            final Object loaded = new Yaml().load(reader);
            assertTrue(loaded instanceof Map, "plugin.yml did not parse as a mapping");
            final Object commands = ((Map<?, ?>) loaded).get("commands");
            assertTrue(commands instanceof Map, "plugin.yml declares no commands section");
            for (final Map.Entry<?, ?> entry : ((Map<?, ?>) commands).entrySet()) {
                if (!(entry.getValue() instanceof Map)) {
                    continue;
                }
                final Object usage = ((Map<?, ?>) entry.getValue()).get("usage");
                if (usage != null) {
                    usages.put(String.valueOf(entry.getKey()), String.valueOf(usage));
                }
            }
        }
        return usages;
    }

    private static Map<String, Properties> readBundleMap() throws Exception {
        final Map<String, Properties> bundles = new LinkedHashMap<>();
        for (final String bundle : BUNDLES) {
            final InputStream stream = EssenceCommand.class.getClassLoader().getResourceAsStream(bundle);
            assertNotNull(stream, "message bundle " + bundle + " is not on the test classpath");
            final Properties properties = new Properties();
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            bundles.put(bundle, properties);
        }
        return bundles;
    }

    private static List<List<String>> numberedLines(final Properties properties, final String command) {
        final Map<Integer, String> ordered = new TreeMap<>();
        final String prefix = command + "CommandUsage";
        for (final String key : properties.stringPropertyNames()) {
            if (!key.startsWith(prefix) || key.length() == prefix.length()) {
                continue;
            }
            final String suffix = key.substring(prefix.length());
            if (!suffix.matches("\\d+")) {
                continue;
            }
            ordered.put(Integer.valueOf(suffix), properties.getProperty(key));
        }
        final List<List<String>> lines = new ArrayList<>();
        for (final Map.Entry<Integer, String> entry : ordered.entrySet()) {
            lines.add(usageTokens(entry.getValue()));
        }
        return lines;
    }

    /** The tokens of a usage line that are command arguments, with bracketed placeholders kept whole. */
    private static List<String> usageTokens(final String usage) {
        final String stripped = COMMAND_LABEL.matcher(usage).replaceAll(" ");
        final List<String> tokens = new ArrayList<>();
        int index = 0;
        while (index < stripped.length()) {
            final char current = stripped.charAt(index);
            if (Character.isWhitespace(current) || current == '|') {
                index++;
                continue;
            }
            if (current == '<' || current == '[') {
                final int end = closingBracket(stripped, index);
                tokens.add(stripped.substring(index, end + 1));
                index = end + 1;
                continue;
            }
            int end = index;
            while (end < stripped.length() && !Character.isWhitespace(stripped.charAt(end))
                    && stripped.charAt(end) != '|') {
                end++;
            }
            tokens.add(stripped.substring(index, end));
            index = end;
        }
        return tokens;
    }

    /** The sign-off words in a usage line: bare lowercase words, including alternates inside a bracket group. */
    private static Set<String> actionWords(final String usage) {
        final String stripped = COMMAND_LABEL.matcher(usage).replaceAll(" ");
        final Set<String> words = new LinkedHashSet<>();
        int index = 0;
        while (index < stripped.length()) {
            final char current = stripped.charAt(index);
            if (Character.isWhitespace(current) || current == '|') {
                index++;
                continue;
            }
            if (current == '<' || current == '[') {
                final int end = closingBracket(stripped, index);
                final String inside = stripped.substring(index + 1, end);
                final List<String> parts = splitTopLevel(inside);
                for (final String part : parts) {
                    final String trimmed = part.trim();
                    if (trimmed.isEmpty()) {
                        continue;
                    }
                    if (parts.size() == 1 && trimmed.indexOf(' ') < 0
                            && trimmed.indexOf('<') < 0 && trimmed.indexOf('[') < 0) {
                        continue;
                    }
                    if (ACTION_WORD.matcher(trimmed).matches()) {
                        words.add(trimmed);
                    } else {
                        words.addAll(actionWords(trimmed));
                    }
                }
                index = end + 1;
                continue;
            }
            int end = index;
            while (end < stripped.length() && !Character.isWhitespace(stripped.charAt(end))
                    && stripped.charAt(end) != '|') {
                end++;
            }
            final String word = stripped.substring(index, end);
            if (ACTION_WORD.matcher(word).matches()) {
                words.add(word);
            }
            index = end;
        }
        return words;
    }

    private static List<String> actionWords(final List<String> tokens) {
        final Set<String> words = new LinkedHashSet<>();
        for (final String token : tokens) {
            words.addAll(actionWords(token));
        }
        return new ArrayList<>(words);
    }

    private static int closingBracket(final String text, final int open) {
        int depth = 0;
        for (int index = open; index < text.length(); index++) {
            final char current = text.charAt(index);
            if (current == '<' || current == '[') {
                depth++;
            } else if (current == '>' || current == ']') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        return text.length() - 1;
    }

    private static List<String> splitTopLevel(final String inside) {
        final List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int index = 0; index < inside.length(); index++) {
            final char current = inside.charAt(index);
            if (current == '<' || current == '[') {
                depth++;
            } else if (current == '>' || current == ']') {
                depth--;
            } else if (current == '|' && depth == 0) {
                parts.add(inside.substring(start, index));
                start = index + 1;
            }
        }
        parts.add(inside.substring(start));
        return parts;
    }

    private static List<String> signatureTokens(final String signature) {
        if (signature == null || signature.trim().isEmpty()) {
            return Collections.emptyList();
        }
        return usageTokens(signature);
    }

    private static String join(final List<String> tokens) {
        return tokens.isEmpty() ? "(none)" : String.join(" ", tokens);
    }
}
