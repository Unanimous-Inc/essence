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
package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@code /essence reload homes}: each online player's userdata file is read as a candidate and swapped in only when it
 * parses, so a file an admin edited by hand comes live without a restart and a file that no longer parses costs the
 * player neither their record nor their bytes.
 *
 * <p>Three risks, one case each: a home added out of band appears live; a truncated file is refused with the running
 * record untouched, the file byte for byte as it was and no {@code .corrupt} copy beside it; and a file edited for a
 * player who is offline is picked up on their next login.</p>
 */
public class HomesReloadTest {

    /** How long a case waits for the join flow's own save to put the record on disk. */
    private static final long RECORD_WAIT_MS = 10000L;
    /** Consecutive idle readings of the scheduler's async pool that mean the join save has finished. */
    private static final int IDLE_READINGS = 2;

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world_a");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aHomeAddedOutOfBandIsLiveAfterTheReload() throws Exception {
        final PlayerMock player = server.addPlayer("Homed");
        final User user = ess.getUser(player);
        user.setHome("base", new Location(world, 1.0, 64.0, 1.0));
        EssenceConfiguration.flushPendingWrites();

        final File file = awaitRecord(user, "aHomeAddedOutOfBandIsLiveAfterTheReload");
        assertTrue(file.isFile(), "the fixture player has no userdata file to edit: " + file);
        write(file, withExtraHome(read(file), "base", "garage"));
        assertFalse(user.getHomes().contains("garage"),
                "the fixture already holds the home it is about to add, so this case proves nothing");

        reloadHomes();

        assertTrue(user.getHomes().contains("garage"),
                "the home written to the file is not live after the reload: " + user.getHomes());
        assertTrue(user.getHomes().contains("base"), "the reload dropped a home the player had: " + user.getHomes());
    }

    @Test
    public void aFileThatDoesNotParseLeavesTheRecordAndTheFileAsTheyWere() throws Exception {
        final PlayerMock player = server.addPlayer("Truncated");
        final User user = ess.getUser(player);
        // No setHome here on purpose: this case is about a *quiet* record. A save still queued when the reload asks
        // for the file would run first (that is what waiting for queued writes means) and the file measured would be
        // the plugin's own write, not the one the case made.
        settled();

        final File file = awaitRecord(user, "aFileThatDoesNotParseLeavesTheRecordAndTheFileAsTheyWere");
        assertTrue(read(file).contains("homes:") || read(file).length() > 0,
                "the fixture player has no record on disk to truncate: " + file);
        write(file, "homes: [base\n");
        final byte[] before = Files.readAllBytes(file.toPath());
        final List<String> homesBefore = new ArrayList<>(user.getHomes());
        final double moneyBefore = user.getMoney().doubleValue();

        final List<String> statuses = new ArrayList<>();
        ess.getConfigReload().reload(Collections.singletonList("homes"),
                results -> results.forEach(result -> statuses.add(result.status().name())));
        // The reader has run by the time reload() returns, so the bytes read here are the bytes the reload left.
        final byte[] after = Files.readAllBytes(file.toPath());
        server.getScheduler().performTicks(2L);

        assertEquals(homesBefore, user.getHomes(),
                "a file that does not parse changed the record the player is running on");
        assertEquals(moneyBefore, user.getMoney().doubleValue(),
                "a file that does not parse changed the balance the player is running on");
        assertArrayEqualsOnDisk(before, after);
        assertFalse(corruptCopies(file).length > 0,
                "a reload refused a file and still set it aside, which is the startup path's behaviour, not a read's");
        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the homes target, so nothing here proves how a refused file is handled: "
                        + statuses);
    }

    @Test
    public void aFileEditedWhileThePlayerIsAwayIsReadWhenTheirRecordIsNextRead() throws Exception {
        final PlayerMock player = server.addPlayer("Away");
        final User user = ess.getUser(player);
        user.setHome("base", new Location(world, 3.0, 64.0, 3.0));
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        server.getScheduler().performTicks(2L);
        final File file = awaitRecord(user, "aFileEditedWhileThePlayerIsAwayIsReadWhenTheirRecordIsNextRead");

        // Away: the record's last write lands and the cache lets go of it, then the file changes while nobody holds
        // the record -- which is what an admin editing a logged-out player's file looks like from here.
        user.cleanup();
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        server.getScheduler().performTicks(2L);
        write(file, withExtraHome(read(file), "base", "den"));

        ess.getUsers().invalidate(user.getConfigUUID());
        final User returning = ess.getUser(player);

        assertTrue(returning.getHomes().contains("den"),
                "the file edited while the player was away was not read at their next login: " + returning.getHomes());
    }

    /** Drains the record's own writes and lets the scheduler run what they queued, so the next file read is quiet. */
    private static void settled() {
        for (int round = 0; round < 4; round++) {
            EssenceConfiguration.flushPendingWrites();
            server.getScheduler().performTicks(10L);
        }
        EssenceConfiguration.flushPendingWrites();
    }

    /**
     * The record file of a player who has just joined, once the join flow's own save has landed.
     *
     * <p>A join hands {@code delayedJoin} to the scheduler's async pool and that thread writes the record, so the file
     * exists only after the scheduler has run the task and the write queue has drained. Reading it straight after
     * {@code addPlayer} outran that save: the same class then failed on two different cases on two different trees,
     * which is a race in the fixture, not a server defect.</p>
     *
     * <p>Bounded, and it names what it waited for when the bound runs out, so a red reads "the join flow never wrote
     * the record" instead of a bare timeout.</p>
     *
     * @param user     the player whose record is awaited
     * @param testCase the case waiting, so the failure names its owner
     * @return the record file, present on disk
     */
    private static File awaitRecord(final User user, final String testCase) {
        final File file = userFile(user);
        final long deadline = System.currentTimeMillis() + RECORD_WAIT_MS;
        int idleReadings = 0;
        while (System.currentTimeMillis() < deadline) {
            EssenceConfiguration.flushPendingWrites();
            server.getScheduler().performTicks(1L);
            if (server.getScheduler().getNumberOfQueuedAsyncTasks() == 0
                    && server.getScheduler().getActiveWorkers().isEmpty()) {
                idleReadings++;
            } else {
                idleReadings = 0;
            }
            if (idleReadings >= IDLE_READINGS && file.isFile()) {
                return file;
            }
            try {
                Thread.sleep(20L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the join flow to write " + file);
            }
        }
        fail(testCase + " waited " + RECORD_WAIT_MS + " ms for the join flow to write the record of "
                + user.getName() + " and the write queue never produced it: " + file
                + " exists=" + file.exists() + ", its folder holds "
                + (file.getParentFile().list() == null ? "no readable entries" : file.getParentFile().list().length + " entries"));
        return file;
    }

    private static void reloadHomes() {
        final List<String> statuses = new ArrayList<>();
        ess.getConfigReload().reload(Collections.singletonList("homes"), results -> results.forEach(result ->
                statuses.add(result.status().name())));
        server.getScheduler().performTicks(2L);
        assertTrue(statuses.contains("QUEUED"),
                "the reload did not accept the homes target at all, so nothing here proves how a candidate is read: "
                        + statuses);
    }

    /** The same file with one more home, copied from the block the plugin wrote for an existing one. */
    private static String withExtraHome(final String text, final String existing, final String added) throws Exception {
        final List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        final int start = lines.indexOf("  " + existing + ":");
        assertTrue(start >= 0, "the fixture file does not hold a home named " + existing + ":\n" + text);
        final List<String> block = new ArrayList<>();
        block.add("  " + added + ":");
        for (int index = start + 1; index < lines.size() && lines.get(index).startsWith("    "); index++) {
            block.add(lines.get(index));
        }
        assertTrue(block.size() > 1, "the fixture home was written without a body, so there is nothing to copy:\n" + text);
        // Right after the block it copies, not at the end: a file may hold other top-level keys below homes.
        lines.addAll(start + block.size(), block);
        return String.join("\n", lines);
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static String read(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(final File file, final String text) throws IOException {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static File[] corruptCopies(final File file) {
        final File[] copies = file.getParentFile().listFiles((dir, name) -> name.startsWith(file.getName() + ".corrupt"));
        return copies == null ? new File[0] : copies;
    }

    private static void assertArrayEqualsOnDisk(final byte[] expected, final byte[] actual) {
        assertEquals(new String(expected, StandardCharsets.UTF_8), new String(actual, StandardCharsets.UTF_8),
                "a reload refused the file and rewrote it anyway");
    }
}
