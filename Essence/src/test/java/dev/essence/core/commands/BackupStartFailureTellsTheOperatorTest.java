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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /backup} tells the operator when the configured script cannot be launched.
 *
 * <p>{@code Backup#run} answers {@code backupStarted} before the child process exists, and the start happens on a
 * worker where an {@code IOException} is only logged: a script that cannot exec leaves the operator with
 * "Backup started." in chat and nothing saying that no backup is running.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BackupStartFailureTellsTheOperatorTest {

    private static final long WAIT_MILLIS = 5000L;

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
    public void aScriptThatCannotStartIsReportedToTheOperatorAsNoBackupRunning() throws Exception {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        this.command.run(this.server, console, "backup", new String[0]);
        final String first = this.drainConsole();
        assertTrue(first.contains("Backup started."),
                "the /backup did not tell the operator it had started, so this case cannot show what the failed"
                        + " launch says: [" + first + "]");

        final String after = this.drainConsoleUntil("no backup is running", WAIT_MILLIS);
        assertTrue(after.contains("no backup is running"),
                "the backup script could not be launched and the operator was told nothing after \"Backup started.\","
                        + " so they believe a backup is running when none is: [" + after + "]");
    }

    private void writeBackupCommand() {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("backup.command", "/nonexistent/essence-backup-script");
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write backup.command into config.yml for the case", ex);
        }
    }

    private String drainConsole() {
        final StringBuilder said = new StringBuilder();
        this.appendMessages(said);
        return said.toString();
    }

    private String drainConsoleUntil(final String expected, final long waitMillis) throws InterruptedException {
        final StringBuilder said = new StringBuilder();
        final long deadline = System.currentTimeMillis() + waitMillis;
        while (System.currentTimeMillis() < deadline) {
            this.server.getScheduler().performTicks(1L);
            this.appendMessages(said);
            if (said.indexOf(expected) >= 0) {
                break;
            }
            Thread.sleep(20L);
        }
        return said.toString();
    }

    private void appendMessages(final StringBuilder said) {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = console.nextMessage();
        }
    }
}
