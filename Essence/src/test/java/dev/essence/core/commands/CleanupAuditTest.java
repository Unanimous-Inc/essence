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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence cleanup} says what it erased and records the run.
 *
 * <p>The command deleted every dormant record it matched and then answered "cleaned" - a word that is true of a run
 * that erased nothing and of a run that erased four hundred accounts, and the only per-account record was a line that
 * {@code debug} had to be on to see. An operator could therefore not tell from the console what had just happened, and
 * the server log held nothing at all about who ran a mass deletion or how much it took.</p>
 *
 * <p>This case runs the command as the console over one dormant account and asserts both halves of the fix: the
 * completion line carries the number erased, and one INFO line names the sender and the same number.</p>
 */
public class CleanupAuditTest {

    /** How long the case waits for the command's own task to reach the console. */
    private static final long WAIT_MILLIS = TimeUnit.SECONDS.toMillis(20L);

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void cleanupSaysHowManyRecordsItErasedAndRecordsTheRun() throws Exception {
        final PlayerMock dormant = server.addPlayer("dormantAuditAccount");
        final User user = ess.getUser(dormant);
        // The quit writes the session's own logout time over whatever the record held, so the stale times are set
        // after that save has landed; set first, they are replaced by "now" and the account is not dormant at all.
        dormant.disconnect();
        TestTeardown.awaitSettled(server, "the quit's save of " + dormant.getName());
        final long stale = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(40L);
        user.setLastLogin(stale);
        user.setLastLogout(stale);
        user.save();
        EssenceConfiguration.flushPendingWrites();
        final File data = new File(new File(ess.getDataFolder(), "userdata"), dormant.getUniqueId() + ".yml");
        assertTrue(data.isFile(), "the fixture left no userdata file for the account under test: " + data);

        final List<LogRecord> logged = new ArrayList<>();
        final Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                logged.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        // MockBukkit's plugin logger forwards a record to the server's logger rather than through its own handlers,
        // so the handler that sees the line the command writes is the server logger's.
        ess.getLogger().addHandler(capture);
        server.getLogger().addHandler(capture);
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
        try {
            while (console.nextMessage() != null) {
                // Drop whatever the fixture queued, so the text read below is this command's.
            }
            assertTrue(server.dispatchCommand(console, "essence cleanup 30"),
                    "the server does not know /essence cleanup");

            final String said = ChatColor.stripColor(this.await("Dormant records erased",
                    "the end of the /essence cleanup scan"));
            assertTrue(said.contains("Dormant records erased: 1"),
                    "the completion line does not say how many records were erased: " + said);

            EssenceConfiguration.flushPendingWrites();
            assertFalse(data.isFile(), "the dormant account's file survived the scan: " + data);
            assertNotNull(this.auditLine(logged),
                    "nothing in the server log names the sender and the number of records erased, so a mass deletion "
                            + "left no record of itself: " + logged);
        } finally {
            ess.getLogger().removeHandler(capture);
            server.getLogger().removeHandler(capture);
        }
    }

    /** The one INFO line that records a cleanup run, or null when the log holds none. */
    private LogRecord auditLine(final List<LogRecord> logged) {
        for (final LogRecord record : logged) {
            final String message = record.getMessage();
            if (record.getLevel() == Level.INFO && message != null && message.contains("Cleanup by")
                    && message.contains("erased 1 dormant records")) {
                return record;
            }
        }
        return null;
    }

    private String await(final String fragment, final String what) {
        final StringBuilder read = new StringBuilder();
        final long deadline = System.currentTimeMillis() + WAIT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            String next = ((ConsoleCommandSenderMock) server.getConsoleSender()).nextMessage();
            while (next != null) {
                read.append(next).append('\n');
                next = ((ConsoleCommandSenderMock) server.getConsoleSender()).nextMessage();
            }
            if (read.indexOf(fragment) >= 0) {
                return read.toString();
            }
            server.getScheduler().performTicks(1L);
            try {
                Thread.sleep(50L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("waited for " + what + " and the console never read it: it read " + read);
    }
}
