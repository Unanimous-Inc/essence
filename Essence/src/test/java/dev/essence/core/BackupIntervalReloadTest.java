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

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Pins that {@code /essence reload} applies a changed {@code backup.interval}.
 *
 * <p>The interval is handed to the scheduler once, when the backup task starts, so it is the one setting a reload
 * cannot pick up by re-reading the settings store: an operator who edits {@code backup.interval} in
 * {@code config.yml} and runs {@code /essence reload} kept the cadence the task was started with, and a server that
 * started with backups off never started them at all until the server restarted. {@code Backup#getTaskLock()} is the
 * observation: every run replaces it, so its identity says whether a backup ran.</p>
 */
public class BackupIntervalReloadTest {

    private static final long ONE_MINUTE_IN_TICKS = 1200L;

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
        this.ess.getBackup().stopTask();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aReloadStartsBackupsOnTheIntervalItReads() {
        writeBackupConfig(0);
        final PlayerMock player = this.server.addPlayer("operator");
        this.ess.reload();
        this.ess.getBackup().onPlayerJoin();
        this.server.getScheduler().performTicks(ONE_MINUTE_IN_TICKS + 100L);
        assertNull(this.ess.getBackup().getTaskLock(),
                "a precondition failed: backups are off in config.yml, so none should have run after a minute of ticks");

        writeBackupConfig(1);
        this.ess.reload();
        this.server.getScheduler().performTicks(ONE_MINUTE_IN_TICKS + 100L);

        assertNotNull(this.ess.getBackup().getTaskLock(),
                "an operator set backup.interval to 1 in config.yml, ran /essence reload, and " + player.getName()
                        + "'s server ran no backup in the minute that followed: the interval is handed to the scheduler "
                        + "once, when the task starts, and a reload never reads it again, so backups that were off stay "
                        + "off until the server restarts");
    }

    @Test
    public void aReloadStopsBackupsWhenTheIntervalIsTurnedOff() {
        writeBackupConfig(1);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("operator");
        this.ess.getBackup().onPlayerJoin();
        this.server.getScheduler().performTicks(ONE_MINUTE_IN_TICKS + 100L);
        final CompletableFuture<Object> firstRun = this.ess.getBackup().getTaskLock();
        assertNotNull(firstRun,
                "a precondition failed: backup.interval is 1 and a player is online, so a backup should have run");

        writeBackupConfig(0);
        this.ess.reload();
        this.server.getScheduler().performTicks(ONE_MINUTE_IN_TICKS + 100L);

        assertSame(firstRun, this.ess.getBackup().getTaskLock(),
                "an operator set backup.interval to 0, ran /essence reload, and " + player.getName()
                        + "'s server kept running backups on the interval the task was started with: the reloaded "
                        + "interval never reached the scheduler, so turning backups off needed a restart");
    }

    @Test
    public void aReloadThatLeavesTheIntervalAloneLeavesTheCountdownAlone() {
        writeBackupConfig(1);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("operator");
        this.ess.getBackup().onPlayerJoin();
        this.server.getScheduler().performTicks(ONE_MINUTE_IN_TICKS + 100L);
        final CompletableFuture<Object> firstRun = this.ess.getBackup().getTaskLock();
        assertNotNull(firstRun,
                "a precondition failed: backup.interval is 1 and a player is online, so a backup should have run");

        this.ess.reload();
        // The task the interval started fires again 1200 ticks after its last run; a task a reload restarted would not
        // fire until 1200 ticks after the reload. 1150 ticks past the reload separates the two.
        this.server.getScheduler().performTicks(ONE_MINUTE_IN_TICKS - 50L);

        assertNotSame(firstRun, this.ess.getBackup().getTaskLock(),
                "an operator ran /essence reload without touching backup.interval and " + player.getName()
                        + "'s server postponed its next backup instead of keeping the countdown it already had: a reload "
                        + "that restarts the task makes /reload a way to lose the elapsed interval");
    }

    /** Writes the interval into the config.yml the reload re-reads, the way an operator would. */
    private void writeBackupConfig(final int interval) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("backup.interval", interval);
        config.set("backup.command", "save-all");
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
