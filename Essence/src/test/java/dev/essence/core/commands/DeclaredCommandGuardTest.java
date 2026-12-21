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

import dev.essence.core.Essence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that every command declared in {@code plugin.yml} has a command class behind it.
 *
 * <p>Bukkit routes a declared label whether or not anything answers it: {@code Essence#onCommandEssence} resolves the
 * class named after the command ({@code dev.essence.core.commands.Command<label>}) at dispatch time, so a label whose
 * class is missing, renamed, or does not implement {@link IEssenceCommand} reaches the sender as
 * {@code commandNotLoaded} and a SEVERE log line - the command stays in the plugin's own list while nothing answers
 * it. Both halves of that door are checked here: the class must load through the plugin's own class loader, it must
 * be an {@code IEssenceCommand}, and it must have a public no-arg constructor, because that is what the loader calls.</p>
 */
public class DeclaredCommandGuardTest {

    private static final String COMMAND_PACKAGE = "dev.essence.core.commands.Command";

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void everyDeclaredCommandHasAClassThatCanLoad() {
        final List<String> labels = new ArrayList<>(this.ess.getDescription().getCommands().keySet());
        Collections.sort(labels);

        final List<String> broken = new ArrayList<>();
        for (final String label : labels) {
            final String path = COMMAND_PACKAGE + label;
            try {
                final Class<?> type = Class.forName(path, false, Essence.class.getClassLoader());
                if (!IEssenceCommand.class.isAssignableFrom(type)) {
                    broken.add("/" + label + ": " + path + " does not implement IEssenceCommand");
                    continue;
                }
                final Constructor<?> constructor = type.getDeclaredConstructor();
                if (!Modifier.isPublic(constructor.getModifiers())) {
                    broken.add("/" + label + ": " + path + " has no public no-arg constructor");
                }
            } catch (final ClassNotFoundException ex) {
                broken.add("/" + label + ": " + path + " does not exist");
            } catch (final NoSuchMethodException ex) {
                broken.add("/" + label + ": " + path + " has no no-arg constructor");
            }
        }

        assertTrue(broken.isEmpty(), "plugin.yml declares " + labels.size() + " commands and " + broken.size()
                + " of them cannot load, so a player typing one is answered commandNotLoaded while the command stays "
                + "in the plugin's list: " + broken);
    }
}
