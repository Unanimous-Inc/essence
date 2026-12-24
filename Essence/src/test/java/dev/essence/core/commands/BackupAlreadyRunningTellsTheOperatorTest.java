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
import dev.essence.core.TestTeardown;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /backup} tells the operator when a backup is already running.
 *
 * <p>{@code Backup#run} returns at its {@code active} guard without starting anything, and {@code Commandbackup}
 * sends {@code backupStarted} whatever the call did: a second {@code /backup} during a running backup reads
 * "Backup started." in chat while no second backup exists. The operator should read that one is already running -
 * something to wait for - and only a backup that really began says it started.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BackupAlreadyRunningTellsTheOperatorTest {

    private ServerMock server;
    private Essence ess;
    private Commandbackup command;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.writeBackupCommand();
        this.ess.reload();
        this.command = new Commandbackup();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.drainConsole();
    }

    @Test
    public void aSecondBackupWhileOneIsRunningIsNotToldItStarted() throws Exception {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        this.command.run(this.server, console, "backup", new String[0]);
        final String first = this.drainConsole();
        assertTrue(first.contains("Backup started."),
                "the first /backup did not tell the operator it had started, so this case cannot show what the second"
                        + " one says: [" + first + "]");

        this.command.run(this.server, console, "backup", new String[0]);
        final String second = this.drainConsole();
        assertFalse(second.contains("Backup started."),
                "the operator ran /backup while a backup was still running and was told a second one started, so they"
                        + " believe there are two when only the first is running: [" + second + "]");
        assertTrue(second.contains("already running"),
                "the operator ran /backup while a backup was still running and was not told one is already running, so"
                        + " they have nothing to say they should wait: [" + second + "]");
    }

    private void writeBackupCommand() {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("backup.command", "true");
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write backup.command into config.yml for the case", ex);
        }
    }

    private String drainConsole() {
        final StringBuilder said = new StringBuilder();
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = console.nextMessage();
        }
        return said.toString();
    }
}
