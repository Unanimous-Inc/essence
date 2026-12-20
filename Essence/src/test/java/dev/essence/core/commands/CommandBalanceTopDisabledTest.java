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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /baltop} answers on a server whose economy is switched off.
 *
 * <p>The ranking is built on a worker thread and that thread returns as soon as it sees {@code disable-eco}, before it
 * sends anything: the sender reads no line at all, which is what a command that never ran looks like. A server with the
 * economy off has nothing to rank, so the silence is close to the truth - the answer is saying why, on the calling
 * thread, before the ranking is scheduled.</p>
 */
public class CommandBalanceTopDisabledTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** With the economy off, the sender is told why there is no ranking. */
    @Test
    public void aBalanceTopWithTheEconomyOffSaysSo() throws Exception {
        final Settings settings = (Settings) ess.getSettings();
        final File configFile = settings.getConfigFile();
        assertTrue(configFile.exists(), "the file Settings reads disable-eco from does not exist: " + configFile);
        final String original = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
        try {
            settings.getConfig().setProperty("disable-eco", true);
            settings.getConfig().writeNow();
            settings.reloadConfig();
            assertTrue(ess.getSettings().isEcoDisabled(),
                "the fixture did not switch the economy off, so this case proves nothing");
            drainConsole();

            assertTrue(server.dispatchCommand(server.getConsoleSender(), "balancetop"),
                "/baltop did not dispatch to the plugin at all, so this case proves nothing");

            final List<String> told = console();
            assertFalse(told.isEmpty(),
                "the sender is told nothing at all after '/baltop' on a server with disable-eco set: no ranking can be "
                    + "shown and no line says why, which is what a command that never ran looks like - the config key "
                    + "and the log line are all the operator has to go on");
        } finally {
            EssenceConfiguration.flushPendingWrites();
            Files.write(configFile.toPath(), original.getBytes(StandardCharsets.UTF_8));
            EssenceConfiguration.flushPendingWrites();
            settings.reloadConfig();
        }
    }

    /** Empties what the plugin announced at load, so the case reads only what its own command sent. */
    private static void drainConsole() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        while (target.nextMessage() != null) {
            continue;
        }
    }

    private static List<String> console() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        final List<String> messages = new ArrayList<>();
        String next = target.nextMessage();
        while (next != null) {
            messages.add(next);
            next = target.nextMessage();
        }
        return messages;
    }
}
