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

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the shipped usage strings to the subcommands the command actually registers.
 *
 * <p>{@code plugin.yml}'s {@code usage} and the unnumbered {@code <name>CommandUsage} keys in the three English
 * message bundles are what a player sees when a command is called with the wrong shape or without permission. A
 * string that omits a subcommand the command handles tells the player that form does not exist, and a name the
 * command never matches sends them to a refusal.</p>
 */
public class CommandUsageSubcommandTest {

    private static final List<String> ENGLISH_BUNDLES = Collections.unmodifiableList(Arrays.asList(
            "messages.properties", "messages_en.properties", "messages_en_GB.properties"));

    @Test
    public void usageStringsNameTheSubcommandsEachCommandRegisters() throws IOException {
        final Map<String, List<String>> registered = new LinkedHashMap<>();
        registered.put("npc", Commandnpc.subcommands());
        registered.put("spawner", Commandspawner.subcommands());

        final List<String> problems = new ArrayList<>();
        for (final Map.Entry<String, List<String>> command : registered.entrySet()) {
            final String name = command.getKey();
            final Set<String> expected = new LinkedHashSet<>(command.getValue());
            assertFalse(expected.isEmpty(), "the registered subcommand list for /" + name + " reads empty");

            final Map<String, String> usageStrings = new LinkedHashMap<>();
            usageStrings.put("plugin.yml", pluginUsage(name));
            for (final String bundle : ENGLISH_BUNDLES) {
                final String usage = readBundle(bundle).getProperty(name + "CommandUsage");
                assertNotNull(usage, bundle + " declares no " + name + "CommandUsage line");
                usageStrings.put(bundle, usage);
            }

            for (final Map.Entry<String, String> usage : usageStrings.entrySet()) {
                final Set<String> named = namedSubcommands(usage.getValue());
                final Set<String> missing = new LinkedHashSet<>(expected);
                missing.removeAll(named);
                final Set<String> unknown = new LinkedHashSet<>(named);
                unknown.removeAll(expected);
                if (!missing.isEmpty() || !unknown.isEmpty()) {
                    problems.add(usage.getKey() + " for /" + name + " names " + named + " but the command registers "
                            + expected
                            + (missing.isEmpty() ? "" : " (missing " + missing + ")")
                            + (unknown.isEmpty() ? "" : " (unknown " + unknown + ")"));
                }
            }
        }

        assertTrue(problems.isEmpty(), "a shipped usage string disagrees with the subcommands its command "
                + "registers: " + problems);
    }

    /**
     * Reads the subcommand names out of one usage string. The first whitespace-delimited token of each
     * pipe-separated form is the subcommand, except a form such as {@code <mob> [delay]} whose first token is an
     * argument placeholder rather than a literal subcommand.
     */
    private static Set<String> namedSubcommands(final String usage) {
        String rest = usage;
        final int command = rest.indexOf("<command>");
        if (command >= 0) {
            rest = rest.substring(command + "<command>".length());
        }
        final Set<String> named = new LinkedHashSet<>();
        for (final String alternative : rest.split("\\|")) {
            final String trimmed = alternative.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String first = trimmed.split("\\s+")[0];
            if (first.startsWith("<") && first.endsWith(">") && first.length() > 2) {
                continue;
            }
            first = first.replace("<", "").replace(">", "");
            if (first.matches("[a-z][a-z0-9]*")) {
                named.add(first);
            }
        }
        return named;
    }

    private static String pluginUsage(final String command) throws IOException {
        try (InputStream stream = CommandUsageSubcommandTest.class.getResourceAsStream("/plugin.yml")) {
            assertNotNull(stream, "the shipped plugin.yml is not on the test classpath");
            final Object loaded = new Yaml().load(stream);
            assertTrue(loaded instanceof Map, "the shipped plugin.yml is not a YAML mapping");
            final Object commands = ((Map<?, ?>) loaded).get("commands");
            assertTrue(commands instanceof Map, "the shipped plugin.yml declares no commands map");
            final Object definition = ((Map<?, ?>) commands).get(command);
            assertNotNull(definition, "the shipped plugin.yml declares no /" + command + " command");
            final Object usage = ((Map<?, ?>) definition).get("usage");
            assertNotNull(usage, "the shipped plugin.yml declares /" + command + " with no usage line");
            return String.valueOf(usage);
        }
    }

    private static Properties readBundle(final String bundle) throws IOException {
        try (InputStream stream = CommandUsageSubcommandTest.class.getResourceAsStream("/" + bundle)) {
            assertNotNull(stream, "message bundle " + bundle + " is not on the test classpath");
            final Properties properties = new Properties();
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            return properties;
        }
    }
}
