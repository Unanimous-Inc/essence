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

import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The teleport cooldown stamp is a limit, not a payment: when the file will not take it the player still teleports and
 * the stamp still applies for the rest of the session — losing a paid teleport to a disk fault would be the wrong trade.
 *
 * <p>What a refused stamp must not do is pass in silence. {@code setLastTeleportTimestamp} ended with
 * {@code config.save()}, the queued write that only logs a refusal of its own, so a cooldown that lives only in memory
 * until the next restart left no trace anyone could act on. The case asserts the stamp survives the refusal in the
 * store <em>and</em> that a WARNING named the player.</p>
 */
public class UserDataTeleportStampWriteTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("stampWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aTeleportStampTheFileRefusesIsKeptAndWarnedAbout() {
        final User user = newUser("stampRefused");
        final CapturingHandler handler = new CapturingHandler();
        // A logger drops records below its level before any handler sees them, and this server's log is configured
        // above WARNING, so the probe opens both sinks it could reach for the length of the case.
        final Level pluginLevel = ess.getLogger().getLevel();
        final Level serverLevel = server.getLogger().getLevel();
        ess.getLogger().setLevel(Level.ALL);
        server.getLogger().setLevel(Level.ALL);
        ess.getLogger().addHandler(handler);
        server.getLogger().addHandler(handler);
        final File file = userFile(user);
        final long stamp = System.currentTimeMillis();
        replaceWithDirectory(file);
        try {
            user.setLastTeleportTimestamp(stamp);
        } finally {
            restoreFile(file);
            ess.getLogger().removeHandler(handler);
            server.getLogger().removeHandler(handler);
            ess.getLogger().setLevel(pluginLevel);
            server.getLogger().setLevel(serverLevel);
        }

        assertEquals(stamp, user.getLastTeleportTimestamp(),
                "a stamp the file refused was dropped, so the cooldown this session should honour resets under the "
                        + "player's feet");
        assertTrue(handler.warnedAbout(user.getName()),
                "the cooldown stamp could not be written and nothing at WARNING named the player, so a cooldown that "
                        + "lives only in memory until the next restart passed in silence: the log held " + handler.records);
    }

    /** Keeps the WARNING lines the store logs, so a case can assert the failure was reported rather than swallowed. */
    private static final class CapturingHandler extends Handler {

        private final List<String> records = new ArrayList<>();

        @Override
        public void publish(final LogRecord record) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                this.records.add(record.getLevel() + ": " + record.getMessage());
            }
        }

        private boolean warnedAbout(final String name) {
            for (final String record : this.records) {
                if (record.contains(name)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        user.cleanup();
        return user;
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
    }
}
