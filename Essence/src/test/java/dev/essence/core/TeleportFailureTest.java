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
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.AfterAll;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a teleport that never happened leaves behind: the failure behind it reaches the player
 * exactly once, and a refused teleport costs nothing.
 *
 * <p>{@code AsyncTeleport#nowAsync} reports its failures through the future it was handed, but the
 * callers that spread that future ({@code teleport}, {@code teleportOther}, {@code respawn})
 * complete it optimistically before the teleport has happened. A failure that arrives after that
 * completion is refused by the future, so without a fallback the player is told the teleport is
 * starting and nothing else ever happens: no message, no {@code showError}, no log. The first case
 * completes the future the way those callers do and asserts the failure still surfaces, once. The
 * second cancels the teleport through {@link PreTeleportEvent} and asserts a cancellation is silent
 * and free.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TeleportFailureTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private PlayerMock player;
    private User user;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.world = this.server.addSimpleWorld("teleportWorld");
        this.player = this.server.addPlayer("teleporter");
        this.user = this.ess.getUser(this.player);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetTeleportState() {
        Essence.TESTING = true;
        this.setInt("teleport-delay", 0);
        this.setInt("teleport-cooldown", 0);
        this.user.setLastTeleportTimestamp(0);
        this.player.teleport(this.at(0.5, 64.0, 0.5));
        this.player.eject();
        this.drainMessages();
    }

    @Test
    public void aFailureTheCompletedFutureRefusesIsReportedOnce() {
        this.setBoolean("teleport-passenger-dismount", false);
        assertTrue(this.player.addPassenger(this.world.spawn(this.at(0.5, 64.0, 0.5), ArmorStand.class)),
                "the passenger was never mounted, so the teleport does not reach the branch this case pins");

        // teleport() completes the future it was handed as soon as the teleport is under way, which is
        // the state a failure that arrives afterwards finds it in.
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        future.complete(Boolean.TRUE);

        this.user.getAsyncTeleport().teleport(this.at(10.5, 64.0, -30.5), null, TeleportCause.COMMAND, future);

        final List<String> reported = this.drainMessages();
        assertEquals(1, reported.size(),
                "a teleport that failed once its future was already completed reported " + reported.size()
                        + " messages: if nowAsync drops the failure because completeExceptionally was refused, the player is told the teleport is starting and never hears the outcome");
        assertEquals(this.reportOf(new TranslatableException("passengerTeleportFail")), reported.get(0),
                "the refused passenger teleport did not report the message showError sends for that failure");
    }

    @Test
    public void aCancelledTeleportIsSilentAndFree() {
        final CancelPreTeleport canceller = new CancelPreTeleport();
        this.server.getPluginManager().registerEvents(canceller, this.ess);
        try {
            final CountingTrade trade = new CountingTrade(this.ess);
            final CompletableFuture<Boolean> future = new CompletableFuture<>();

            this.user.getAsyncTeleport().teleport(this.at(10.5, 64.0, -30.5), trade, TeleportCause.COMMAND, future);

            assertEquals(0, trade.charges(),
                    "a teleport another plugin cancelled charged the player " + trade.charges()
                            + " times: a cancel is not a teleport, so nothing may be taken for it");
            assertTrue(future.isDone(), "the future never completed, so the caller waits for a teleport that was cancelled");
            assertFalse(future.isCompletedExceptionally(), "a cancelled teleport is not an error and must not complete the future exceptionally");
            assertFalse(future.getNow(Boolean.TRUE), "a cancelled teleport must complete the future with false");
            assertTrue(this.drainMessages().isEmpty(),
                    "a cancelled teleport is not an error, so it must not tell the player anything");
        } finally {
            HandlerList.unregisterAll(canceller);
        }
    }

    /**
     * The message {@code Essence#showError} sends for a failure, so an assertion names what was
     * reported rather than the wording the message bundle happens to carry.
     *
     * @param throwable the failure to report
     * @return the single message the player receives for it
     */
    private String reportOf(final Throwable throwable) {
        this.drainMessages();
        this.ess.showError(this.user.getSource(), throwable, "\\ teleport");
        final List<String> messages = this.drainMessages();
        assertEquals(1, messages.size(), "showError answered a failure with " + messages.size() + " messages instead of one");
        return messages.get(0);
    }

    private List<String> drainMessages() {
        final List<String> messages = new ArrayList<>();
        String message = this.player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = this.player.nextMessage();
        }
        return messages;
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    /**
     * Sets one of the teleport settings {@code Settings} reads from its live configuration, so a case
     * does not depend on what the shipped {@code config.yml} happens to carry.
     *
     * @param path the configuration path to write
     * @param value the value to write
     */
    private void setInt(final String path, final int value) {
        this.configuration().setProperty(path, value);
    }

    private void setBoolean(final String path, final boolean value) {
        this.configuration().setProperty(path, value);
    }

    private EssenceConfiguration configuration() {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            return (EssenceConfiguration) field.get(this.ess.getSettings());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so the teleport settings cannot be set for the test", ex);
        }
    }

    /**
     * Cancels every teleport the way another plugin would, which {@code nowAsync} reads as the
     * ordinary {@code false} outcome rather than an error.
     */
    private static final class CancelPreTeleport implements Listener {
        @EventHandler(priority = EventPriority.NORMAL)
        public void onPreTeleport(final PreTeleportEvent event) {
            event.setCancelled(true);
        }
    }

    /**
     * Counts the charges a teleport makes, so a case can assert that a refused teleport takes
     * nothing without standing up an economy.
     */
    private static final class CountingTrade extends Trade {
        private int charges;

        CountingTrade(final IEssence ess) {
            super("teleport-failure-test", ess);
        }

        @Override
        public void isAffordableFor(final IUser user, final CompletableFuture<Boolean> future) {
            // The case is about what a refused teleport charges, not about affording it.
        }

        @Override
        public void charge(final IUser user, final CompletableFuture<Boolean> future) {
            this.charges++;
        }

        int charges() {
            return this.charges;
        }
    }
}
