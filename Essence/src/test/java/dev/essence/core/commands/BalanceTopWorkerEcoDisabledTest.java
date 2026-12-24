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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the ranking's worker says to the sender when the economy is switched off after the command already told
 * them to wait.
 *
 * <p>{@code Commandbalancetop#run} checks {@code disable-eco} and then prints {@code orderBalances} before handing a
 * {@code Viewer} to the async pool. If the config is switched off in between, the worker's own guard returns without a
 * word, so the sender waits forever for a list that will never arrive. The case invokes the worker directly after
 * switching the economy off, so the window is real rather than raced through.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BalanceTopWorkerEcoDisabledTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void theWorkerSaysWhyWhenTheEconomyWasDisabledAfterTheOrder() throws Exception {
        final Settings settings = (Settings) this.ess.getSettings();
        final File configFile = settings.getConfigFile();
        assertTrue(configFile.exists(), "the file Settings reads disable-eco from does not exist: " + configFile);
        final String original = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
        try {
            settings.getConfig().setProperty("disable-eco", true);
            settings.getConfig().writeNow();
            settings.reloadConfig();
            assertTrue(this.ess.getSettings().isEcoDisabled(),
                    "the fixture did not switch the economy off, so this case proves nothing");
            this.drain();

            final Commandbalancetop command = new Commandbalancetop();
            command.setEssence(this.ess);
            final CommandSource sender = new CommandSource(this.ess, this.server.getConsoleSender());
            final Runnable viewer = this.viewer(command, sender);

            viewer.run();
            this.server.getScheduler().performTicks(1L);

            final String said = this.drain();
            assertTrue(said.contains("economy is disabled"),
                    "/baltop told the sender to wait for the ranking and then the worker returned silently because "
                            + "the economy was switched off, so the sender waits forever for a list that will never "
                            + "arrive: [" + said + "]");
        } finally {
            EssenceConfiguration.flushPendingWrites();
            Files.write(configFile.toPath(), original.getBytes(StandardCharsets.UTF_8));
            EssenceConfiguration.flushPendingWrites();
            settings.reloadConfig();
        }
    }

    private Runnable viewer(final Commandbalancetop command, final CommandSource sender) throws Exception {
        final Class<?> viewerClass = Class.forName("dev.essence.core.commands.Commandbalancetop$Viewer");
        final Constructor<?> constructor = viewerClass.getDeclaredConstructor(
                Commandbalancetop.class, CommandSource.class, int.class, boolean.class);
        constructor.setAccessible(true);
        return (Runnable) constructor.newInstance(command, sender, 0, false);
    }

    private String drain() {
        final MessageTarget target = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = target.nextMessage();
        }
        return said.toString();
    }
}
