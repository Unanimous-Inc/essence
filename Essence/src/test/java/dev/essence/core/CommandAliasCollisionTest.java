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
package dev.essence.core;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that one command name or alias belongs to one command.
 *
 * <p>Bukkit registers every declared name and alias into one map, and the last registration wins: when two commands
 * claim the same name, one of them is simply unreachable through it and which one that is depends on the order the
 * lines appear in {@code plugin.yml} rather than on anyone's decision. A player typing the name gets the other command,
 * with its own permission and its own effect, and nothing logs a conflict.</p>
 */
public class CommandAliasCollisionTest {

    private static final Pattern COMMAND = Pattern.compile("^ {2}([A-Za-z0-9_~-]+): *$");
    private static final Pattern ALIASES = Pattern.compile("^ {4}aliases: *\\[(.*)] *$");

    @Test
    public void noCommandNameOrAliasIsClaimedByTwoCommands() throws IOException {
        final Map<String, String> owner = new LinkedHashMap<>();
        final List<String> collisions = new ArrayList<>();

        for (final Map.Entry<String, List<String>> command : readCommands().entrySet()) {
            for (final String name : command.getValue()) {
                final String previous = owner.put(name, command.getKey());
                if (previous != null && !previous.equals(command.getKey())) {
                    collisions.add(name + " is claimed by " + previous + " and " + command.getKey());
                }
            }
        }

        assertTrue(collisions.isEmpty(),
                "a command name or alias belongs to more than one command, so only the one Bukkit registers last can be "
                        + "reached through it and the other is unreachable by that name: " + collisions);
    }

    @Test
    public void noCommandListsItsOwnLabelAsAnAlias() throws IOException {
        final List<String> selfAliases = new ArrayList<>();
        for (final Map.Entry<String, List<String>> command : readCommands().entrySet()) {
            final List<String> aliases = command.getValue().subList(1, command.getValue().size());
            if (aliases.contains(command.getKey())) {
                selfAliases.add(command.getKey());
            }
        }

        assertTrue(selfAliases.isEmpty(),
                "a command repeats its own label among its aliases, which reads like a second name and registers a "
                        + "name that is already taken by the command itself: " + selfAliases);
    }

    /**
     * Reads the shipped {@code plugin.yml} the way the server does, from the classpath, and returns each command with
     * the names it answers to - its own label first, then its aliases.
     *
     * @return the declared commands in file order
     * @throws IOException when the plugin descriptor cannot be read
     */
    private static Map<String, List<String>> readCommands() throws IOException {
        final InputStream stream = Essence.class.getResourceAsStream("/plugin.yml");
        assertNotNull(stream, "the plugin descriptor is not on the classpath");
        final Map<String, List<String>> commands = new LinkedHashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            boolean insideCommands = false;
            String current = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.matches("^commands: *$")) {
                    insideCommands = true;
                    continue;
                }
                if (insideCommands && line.matches("^[A-Za-z].*")) {
                    break;
                }
                if (!insideCommands) {
                    continue;
                }
                final Matcher command = COMMAND.matcher(line);
                if (command.matches()) {
                    current = command.group(1);
                    final List<String> names = new ArrayList<>();
                    names.add(current);
                    commands.put(current, names);
                    continue;
                }
                final Matcher aliases = ALIASES.matcher(line);
                if (aliases.matches() && current != null) {
                    for (final String alias : aliases.group(1).split(",")) {
                        final String name = alias.trim();
                        if (!name.isEmpty()) {
                            commands.get(current).add(name);
                        }
                    }
                }
            }
        }
        return commands;
    }
}
