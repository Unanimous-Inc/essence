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

import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the server says when the spawn-on-join teleport is refused.
 *
 * <p>{@code SpawnListener#delayedJoin} hands the teleport a future and reads only its failures
 * ({@code future.exceptionally(...)}). A refusal is not a failure: {@code AsyncTeleport} answers a cancelled
 * {@code PlayerTeleportEvent} with {@code false}, so the player stays where they joined and nothing is logged. The
 * same file reads both halves of the answer where it handles a random spawn - {@code failure != null ||
 * !Boolean.TRUE.equals(success)} - so the join path was the one place that trusted an exception to cover a refusal.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnOnJoinRefusalTest {

    private Essence ess;
    private ServerMock server;
    private Recorder recorder;
    private SpawnListener listener;
    private Logger logger;
    private Location spawn;
    private CancelTeleports cancelTeleports;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("spawnJoinWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.listener = new SpawnListener(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void recordWarningsAndAskForSpawnOnJoin() throws Exception {
        this.recorder = new Recorder();
        this.logger = Logger.getLogger(this.ess.getName());
        this.logger.addHandler(this.recorder);

        this.spawn = new Location(this.server.getWorld("spawnJoinWorld"), 10.5, 64.0, 20.5);
        this.ess.getWarps().setWarp("spawn", this.spawn);
        this.spawnOnJoinForEveryone();
    }

    @AfterEach
    public void stopRecording() {
        this.logger.removeHandler(this.recorder);
        if (this.cancelTeleports != null) {
            org.bukkit.event.HandlerList.unregisterAll(this.cancelTeleports);
        }
    }

    @Test
    public void aDeliveredSpawnOnJoinMovesThePlayerAndIsQuiet() {
        final User user = this.joiningPlayer("spawnJoinDelivered");

        this.join(user);

        this.assertMovedToSpawn(user, "the harness could not move a joining player to the spawn warp at all, so the"
                + " refusal case below would prove nothing about a refused teleport");
        assertFalse(this.recorder.said().contains("was refused"),
                "a spawn-on-join teleport that happened was reported as refused: [" + this.recorder.said() + "]");
    }

    @Test
    public void aRefusedSpawnOnJoinIsReported() {
        final User user = this.joiningPlayer("spawnJoinRefused");
        final Location joined = user.getBase().getLocation().clone();

        this.cancelTeleports = new CancelTeleports();
        this.server.getPluginManager().registerEvents(this.cancelTeleports, this.ess);
        this.join(user);

        this.assertSameBlock(joined, user.getBase().getLocation(),
                "the harness did not refuse the teleport, so this case cannot be read as one about a refusal: the"
                        + " player moved anyway");
        final String said = this.recorder.said();
        assertTrue(said.contains("spawnJoinRefused"),
                "the spawn-on-join teleport was refused and nothing says so: SpawnListener#delayedJoin reads only the"
                        + " future's failures, while AsyncTeleport answers a cancelled PlayerTeleportEvent with false —"
                        + " so the player stays where they logged in and neither the player nor the console learns that"
                        + " spawn-on-join did not happen. The log said: [" + said + "]");
    }

    @Test
    public void aRefusedFirstJoinIsReported() {
        final User user = this.joiningPlayer("spawnFirstJoinRefused");
        final Location joined = user.getBase().getLocation().clone();

        this.cancelTeleports = new CancelTeleports();
        this.server.getPluginManager().registerEvents(this.cancelTeleports, this.ess);
        this.firstJoin(user);

        this.assertSameBlock(joined, user.getBase().getLocation(),
                "the harness did not refuse the first-join teleport, so this case cannot be read as one about a"
                        + " refusal: the player moved anyway");
        final String said = this.recorder.said();
        assertTrue(said.contains("spawnFirstJoinRefused"),
                "the first-join teleport was refused and nothing says so: SpawnListener$NewPlayerTeleport reads only"
                        + " the future's failures, so a new player who is refused their spawn stays on the server's own"
                        + " join point with no line in the log for the owner to find. The log said: [" + said + "]");
    }

    private User joiningPlayer(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        return this.ess.getUser(player);
    }

    private void join(final User user) {
        this.listener.onUserDataLoad(new AsyncUserDataLoadEvent(user, "", false));
        this.server.getScheduler().performTicks(4);
    }

    private void firstJoin(final User user) {
        this.listener.onUserDataLoad(new AsyncUserDataLoadEvent(user, "", true));
        this.server.getScheduler().performTicks(4);
    }

    private void assertMovedToSpawn(final User user, final String message) {
        this.assertSameBlock(this.spawn, user.getBase().getLocation(), message);
    }

    private void assertSameBlock(final Location expected, final Location actual, final String message) {
        assertTrue(this.sameBlock(expected, actual), message + " (expected " + expected + ", was " + actual + ')');
    }

    private boolean sameBlock(final Location expected, final Location actual) {
        return actual != null && actual.getWorld() == expected.getWorld()
                && actual.getBlockX() == expected.getBlockX()
                && actual.getBlockY() == expected.getBlockY()
                && actual.getBlockZ() == expected.getBlockZ();
    }

    /** Turns {@code spawn-on-join} on for every group by filling the cached list, which is read per join. */
    private void spawnOnJoinForEveryone() {
        try {
            final Field field = Settings.class.getDeclaredField("spawnOnJoinGroups");
            field.setAccessible(true);
            field.set(this.ess.getSettings(), Collections.singletonList("*"));
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer caches spawn-on-join groups in a spawnOnJoinGroups field", ex);
        }
    }

    private static final class CancelTeleports implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onTeleport(final PlayerTeleportEvent event) {
            event.setCancelled(true);
        }
    }

    private static final class Recorder extends Handler {
        private final List<String> lines = new ArrayList<>();

        @Override
        public void publish(final LogRecord record) {
            if (record.getLevel() == Level.WARNING) {
                this.lines.add(record.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        String said() {
            return String.join(" | ", this.lines);
        }
    }
}
