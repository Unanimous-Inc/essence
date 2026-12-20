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
package dev.essence.core.spawn;

import dev.essence.core.Essence;
import dev.essence.core.RandomTeleport;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a failed random-spawn lookup tells the server owner and the player: the throwable
 * reaches the console at WARNING and the player is told they are spawning at the default spawn
 * point, instead of the respawn silently landing there with no diagnostics.
 */
public class SpawnListenerTest {

    private static final String LOOKUP_FAILURE = "world is not loaded";

    private ServerMock server;
    private Essence ess;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.player = this.server.addPlayer("testPlayer");
        this.ess.getUser(this.player);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    /**
     * Replaces the plugin's random teleport with one whose named lookup fails, which is how an
     * unloaded world or an empty {@code tpr.yml} group presents itself to the listener.
     *
     * @param failure what the lookup future completes with
     */
    private void failEveryRandomLookup(final Throwable failure) {
        final RandomTeleport randomTeleport = Mockito.mock(RandomTeleport.class);
        Mockito.when(randomTeleport.hasLocation(Mockito.anyString())).thenReturn(true);

        final CompletableFuture<Location> failed = new CompletableFuture<>();
        failed.completeExceptionally(failure);
        Mockito.when(randomTeleport.getRandomLocation(Mockito.anyString())).thenReturn(failed);

        try {
            final Field field = Essence.class.getDeclaredField("randomTeleport");
            field.setAccessible(true);
            field.set(this.ess, randomTeleport);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its random teleport in a randomTeleport field", ex);
        }
    }

    @Test
    public void failedRandomRespawnLookupIsLoggedAndReportedToThePlayer() {
        this.failEveryRandomLookup(new IllegalStateException(LOOKUP_FAILURE));

        final List<LogRecord> records = new ArrayList<>();
        final Logger logger = Logger.getLogger(this.ess.getName());
        final Handler handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };

        final Location defaultSpawn = this.player.getWorld().getSpawnLocation();
        final PlayerRespawnEvent event = new PlayerRespawnEvent(this.player, defaultSpawn, false);
        logger.addHandler(handler);
        try {
            new SpawnListener(this.ess).onPlayerRespawn(event);
        } finally {
            logger.removeHandler(handler);
        }

        assertEquals(defaultSpawn, event.getRespawnLocation(),
                "a failed lookup must still leave the player a spawn point");

        final List<LogRecord> failures = new ArrayList<>();
        for (final LogRecord record : records) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue() && record.getThrown() != null) {
                failures.add(record);
            }
        }
        assertEquals(1, failures.size(), "the failure reaches the console once");
        final Throwable logged = failures.get(0).getThrown();
        assertNotNull(logged.getCause(), "the logged throwable keeps the lookup failure as its cause");
        assertEquals(LOOKUP_FAILURE, logged.getCause().getMessage());

        final String message = this.player.nextMessage();
        assertNotNull(message, "the player must be told the random spawn did not work");
        assertTrue(message.toLowerCase(Locale.ENGLISH).contains("default spawn point"), message);
        assertFalse(message.contains(LOOKUP_FAILURE), message);
        assertNull(this.player.nextMessage(), "the failure is reported to the player once");
    }
}
