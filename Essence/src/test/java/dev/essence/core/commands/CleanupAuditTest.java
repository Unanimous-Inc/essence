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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence cleanup} says what it erased, keeps a bounded record of the run, and finishes even when
 * that record cannot be written.
 *
 * <p>The command deleted every dormant record it matched and then answered "cleaned" - a word that is true of a run
 * that erased nothing and of a run that erased four hundred accounts, and the only per-account trace was a line that
 * {@code debug} had to be on to see. An operator could not tell from the console what had just happened, and nothing
 * outlived the console: the server log is rotated, and a mass deletion left no record of who ran it or how much it
 * took.</p>
 *
 * <p>So the run now says the number and appends one line to {@code cleanup-audit.log}. This case also pins the two
 * things that make that file safe to depend on: it is rotated once it passes its size, so a nightly run cannot grow it
 * without bound, and a data folder that refuses the line does not turn a cleanup that already erased records into a
 * failure — the audit is a witness, not a participant.</p>
 */
public class CleanupAuditTest {

    /** How long the case waits for the command's own task to reach the console. */
    private static final long WAIT_MILLIS = TimeUnit.SECONDS.toMillis(20L);
    /** Bytes written to the audit file so the next run has to rotate it; the cap under test is 256 KiB. */
    private static final int OVERSIZED_AUDIT_BYTES = 300 * 1024;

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
    public void cleanupSaysHowManyRecordsItErasedAndKeepsABoundedRecordOfTheRun() throws Exception {
        final File audit = new File(ess.getDataFolder(), "cleanup-audit.log");
        final File rotated = new File(ess.getDataFolder(), "cleanup-audit.log.1");
        final File first = this.dormantAccount("dormantAuditAccount");

        final String said = this.cleanup();
        assertTrue(said.contains("Dormant records erased: 1"),
                "the completion line does not say how many records were erased: " + said);
        assertFalse(first.isFile(), "the dormant account's file survived the scan: " + first);
        assertTrue(audit.isFile(), "the run left no record at all: " + audit);
        final String recorded = new String(Files.readAllBytes(audit.toPath()), StandardCharsets.UTF_8);
        assertTrue(recorded.contains("cleanup by") && recorded.contains("erased 1 dormant records"),
                "the record does not name the sender and the number of records erased, so a mass deletion left no "
                        + "trace: " + recorded);

        Files.write(audit.toPath(), new byte[OVERSIZED_AUDIT_BYTES]);
        final String second = this.cleanup();
        assertTrue(second.contains("Dormant records erased: 0"),
                "a run with nothing to erase did not say so: " + second);
        assertTrue(rotated.isFile() && rotated.length() >= OVERSIZED_AUDIT_BYTES,
                "the audit file was not rotated at its cap, so a nightly run grows it without bound: "
                        + rotated.length());
        assertTrue(audit.length() < OVERSIZED_AUDIT_BYTES,
                "the audit file was not replaced by a fresh one after rotating: " + audit.length());

        assertTrue(audit.delete(), "the fixture could not clear the audit file for the failure case");
        assertTrue(audit.mkdir(), "the fixture could not put a directory where the audit file belongs");
        final File secondAccount = this.dormantAccount("dormantAuditUnwritable");
        final String third = this.cleanup();
        assertTrue(third.contains("Dormant records erased: 1"),
                "a cleanup whose audit line could not be written did not finish and say what it erased: " + third);
        assertFalse(secondAccount.isFile(), "an audit file the disk refused stopped the cleanup from erasing the "
                + "record it was asked to erase: " + secondAccount);
    }

    /**
     * Pins the two properties the audit file is depended on for across runs, not just within one.
     *
     * <p>{@code cleanup-audit.log} is the only per-run record of a deletion, so it has to be a log and not a snapshot:
     * a run that followed another one must add its line, and a run that has to rotate must leave its own line in the
     * fresh file while the generation it displaced stays readable beside it. Truncation would leave exactly one run's
     * record, and a rotation that wrote before moving would eat the newest line instead of the oldest - both leave a
     * mass deletion with a record that does not mention it.</p>
     */
    @Test
    public void aSecondRunAppendsAndRotationKeepsTheNewestLine() throws Exception {
        final File audit = new File(ess.getDataFolder(), "cleanup-audit.log");
        final File rotated = new File(ess.getDataFolder(), "cleanup-audit.log.1");
        Files.deleteIfExists(audit.toPath());
        Files.deleteIfExists(rotated.toPath());

        this.cleanup();
        final List<String> afterFirst = Files.readAllLines(audit.toPath(), StandardCharsets.UTF_8);
        assertEquals(1, afterFirst.size(), "the first run did not leave exactly one line: " + afterFirst);

        this.cleanup();
        final List<String> afterSecond = Files.readAllLines(audit.toPath(), StandardCharsets.UTF_8);
        assertEquals(2, afterSecond.size(), "the second run replaced the record instead of adding to it, so only the "
                + "last cleanup a server ever ran is on file: " + afterSecond);
        assertEquals(afterFirst.get(0), afterSecond.get(0),
                "the second run rewrote the first run's line: " + afterSecond);

        final String marker = "an older generation's line, which this run must not lose";
        final byte[] padding = new byte[OVERSIZED_AUDIT_BYTES];
        Files.write(audit.toPath(), padding, StandardOpenOption.APPEND);
        Files.write(audit.toPath(), (marker + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.APPEND);

        this.cleanup();
        final List<String> afterRotating = Files.readAllLines(audit.toPath(), StandardCharsets.UTF_8);
        assertEquals(1, afterRotating.size(), "the run that rotated did not start a fresh generation, so the file is "
                + "still over its cap: " + audit.length());
        assertTrue(afterRotating.get(0).startsWith("cleanup by "),
                "the line in the fresh file is not the run that just finished: " + afterRotating);
        assertTrue(new String(Files.readAllBytes(rotated.toPath()), StandardCharsets.UTF_8).contains(marker),
                "the generation the cap displaced is not the one that was there before this run: " + rotated);
    }

    /** Makes an offline, forty-days-dormant account with nothing in it, and answers its userdata file. */
    private File dormantAccount(final String name) throws Exception {
        final PlayerMock dormant = server.addPlayer(name);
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
        return data;
    }

    /** Runs the command as the console and answers everything it said. */
    private String cleanup() {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
        while (console.nextMessage() != null) {
            // Drop whatever the fixture queued, so the text read below is this command's.
        }
        assertTrue(server.dispatchCommand(console, "essence cleanup 30"), "the server does not know /essence cleanup");
        return ChatColor.stripColor(this.await("Dormant records erased", "the end of the /essence cleanup scan"));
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
