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
import dev.essence.legacy.provider.Provider;
import dev.essence.legacy.provider.WorldInfoProvider;
import dev.essence.legacy.provider.providers.FixedHeightWorldInfoProvider;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.permissions.PermissionAttachment;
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
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins what a teleport future holds when the teleport did not happen, and that a refused teleport
 * costs nothing.
 *
 * <p>{@code AsyncTeleport} answers through the future it was handed: {@code true} once the teleport
 * happened, {@code false} when it was refused, and exceptionally with the cause when it failed and
 * left the player where they started. Three of the cases below pin that contract where it is easiest
 * to lose: a cooldown is reported as a refusal and not as an error, the same refusal answers the same
 * way for the location and the player overload, a teleport the server refused is not reported as a
 * success, and a target that can no longer be resolved reaches the future instead of being thrown at
 * the caller.</p>
 *
 * <p>The first two cases predate the contract: {@code teleport}, {@code teleportOther} and
 * {@code respawn} used to complete the future optimistically before the teleport had happened, so a
 * failure arriving afterwards was refused by the future; the fallback in
 * {@code AsyncTeleport#failTeleport} still has to report such a failure once for a caller that hands
 * in a completed future. The cancel case asserts a refusal is silent and free.</p>
 *
 * <p>The fixture installs a world-info provider and puts a standable pocket where the teleports send
 * the player: {@code Essence.TESTING} leaves providers unregistered and makes air read as unsafe, so
 * a destination with neither is refused before the branch a case is about.</p>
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

        this.installWorldInfoProvider();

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

        this.user.getAsyncTeleport().teleport(this.destination(), null, TeleportCause.COMMAND, future);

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

            this.user.getAsyncTeleport().teleport(this.destination(), trade, TeleportCause.COMMAND, future);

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

    @Test
    public void aCooldownRefusalCompletesFalseForBothOverloads() {
        this.setInt("teleport-cooldown", 5);
        this.user.setLastTeleportTimestamp(System.currentTimeMillis());

        final CompletableFuture<Boolean> byLocation = new CompletableFuture<>();
        this.user.getAsyncTeleport().now(this.destination(), true, TeleportCause.COMMAND, byLocation);

        final CompletableFuture<Boolean> byPlayer = new CompletableFuture<>();
        this.user.getAsyncTeleport().now(this.player, true, TeleportCause.COMMAND, byPlayer);

        assertTrue(byLocation.isDone(),
                "a cooldown refusal left the future unanswered, so a caller waits for a teleport that is never attempted");
        assertFalse(byLocation.isCompletedExceptionally(),
                "a cooldown is a normal refusal, not an error: completing the future exceptionally makes every caller report an internal error for telling a player to wait");
        assertEquals(Boolean.FALSE, byLocation.getNow(Boolean.TRUE),
                "a cooldown refusal must complete the future with false");

        assertEquals(byLocation.isDone(), byPlayer.isDone(),
                "the two now overloads answered the same cooldown refusal differently: one completed the future and the other did not");
        assertEquals(byLocation.isCompletedExceptionally(), byPlayer.isCompletedExceptionally(),
                "the two now overloads answered the same cooldown refusal differently: one reported an error and the other a refusal");
        assertEquals(byLocation.getNow(Boolean.TRUE), byPlayer.getNow(Boolean.TRUE),
                "the two now overloads answered the same cooldown refusal differently");

        final List<String> reported = this.drainMessages();
        assertEquals(2, reported.size(),
                "a cooldown refusal told the player " + reported.size() + " times instead of once per refused teleport: the wait before the next teleport is the one thing only the teleport can answer");
        for (final String message : reported) {
            assertTrue(message.contains("Time before next teleport"),
                    "a cooldown refusal did not name the wait it refuses for: " + message);
        }
    }

    @Test
    public void aTeleportTheServerRefusedIsNotReportedAsASuccess() {
        final CancelPlayerTeleport canceller = new CancelPlayerTeleport();
        this.server.getPluginManager().registerEvents(canceller, this.ess);
        try {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            this.user.getAsyncTeleport().now(this.destination(), false, TeleportCause.COMMAND, future);
            this.awaitCompletion(future);

            assertFalse(future.isCompletedExceptionally(),
                    "a teleport another plugin refused is a refusal, not an error");
            assertEquals(Boolean.FALSE, future.getNow(Boolean.TRUE),
                    "the future says the teleport happened although the server refused it: every caller then charges for it and announces a teleport that never moved the player");
        } finally {
            HandlerList.unregisterAll(canceller);
        }
    }

    @Test
    public void aTargetPlayerWhoLeftIsReportedThroughTheFuture() {
        final PlayerMock departed = this.server.addPlayer("departed");
        this.ess.getUser(departed);
        departed.disconnect();
        try {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            assertDoesNotThrow(() -> this.user.getAsyncTeleport().now(departed, false, TeleportCause.COMMAND, future),
                    "the player overload threw an unresolvable target at the caller: the location overload reports the same failure through the future, so this one has to answer the same way");
            this.awaitCompletion(future);
            assertTrue(future.isCompletedExceptionally(),
                    "a target the teleport could not resolve completed the future with an outcome: a player who is where they started is a failure, so a caller has to be able to log the cause");
        } finally {
            TestTeardown.settleAsyncWork(this.server);
        }
    }

    /**
     * A refused teleport must not spend the point {@code /back} would have returned the player to:
     * {@code nowAsync} writes the back point before the destination is resolved, so a teleport
     * another plugin cancels still replaces it with the place the player never left.
     */
    @Test
    public void aRefusedTeleportKeepsTheBackPointItFound() {
        final Location backPoint = this.standableAt(0.5, 64.0, 0.5);
        final Location standingOn = this.standableAt(6.5, 64.0, 6.5);
        final CancelPlayerTeleport canceller = new CancelPlayerTeleport();
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        final PermissionAttachment granted = this.player.addAttachment(this.ess, "essence.back.onteleport", true);
        try {
            this.player.teleport(standingOn);
            this.user.setLastLocation(backPoint);
            // Registered after the move above: the same listener would otherwise cancel it and leave the
            // player standing on their own back point, which is the state this case has to avoid.
            this.server.getPluginManager().registerEvents(canceller, this.ess);

            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            this.user.getAsyncTeleport().now(this.destination(), false, TeleportCause.COMMAND, future);
            this.awaitCompletion(future);

            assertEquals(Boolean.FALSE, future.getNow(Boolean.TRUE),
                    "the server refused this teleport, so the case never reached the branch it pins");
            final Location left = this.user.getLastLocation();
            assertTrue(Math.abs(left.getX() - backPoint.getX()) < 0.5
                            && Math.abs(left.getY() - backPoint.getY()) < 0.5
                            && Math.abs(left.getZ() - backPoint.getZ()) < 0.5,
                    "a refused teleport moved the player's back point from " + backPoint + " to " + left
                            + ": /back now returns them to where they already stand instead of the place they wanted to return to");
        } finally {
            this.player.removeAttachment(granted);
            Essence.TESTING = testing;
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
     * Where the cases send the player: a standable pocket, so a teleport is refused for the reason the
     * case is about rather than for an unsafe destination.
     *
     * @return the destination, centred on the block
     */
    private Location destination() {
        return this.standableAt(10.5, 64.0, -30.5);
    }

    /**
     * A destination the safe-destination lookup accepts: light to stand in and stone to stand on,
     * because every position over air reads as unsafe under {@code Essence.TESTING} and the lookup
     * then walks off to a hole in the floor.
     *
     * @param x the block x coordinate
     * @param y the block y coordinate the player stands on
     * @param z the block z coordinate
     * @return the location, centred on the block
     */
    private Location standableAt(final double x, final double y, final double z) {
        final int blockX = (int) Math.floor(x);
        final int blockY = (int) y;
        final int blockZ = (int) Math.floor(z);
        this.world.getBlockAt(blockX, blockY - 1, blockZ).setType(Material.STONE);
        this.world.getBlockAt(blockX, blockY, blockZ).setType(Material.LIGHT);
        this.world.getBlockAt(blockX, blockY + 1, blockZ).setType(Material.LIGHT);
        return new Location(this.world, blockX + 0.5, y, blockZ + 0.5);
    }

    /**
     * Installs the world-info provider {@code Essence} does not select under {@code Essence.TESTING}, so
     * the teleport fixtures and the safe-destination lookup have a height to work with.
     */
    private void installWorldInfoProvider() {
        try {
            final Field selected = ProviderFactory.class.getDeclaredField("providers");
            selected.setAccessible(true);
            @SuppressWarnings("unchecked")
            final Map<Class<? extends Provider>, Provider> providers =
                    (Map<Class<? extends Provider>, Provider>) selected.get(this.ess.getProviders());
            providers.put(WorldInfoProvider.class, new FixedHeightWorldInfoProvider());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("ProviderFactory no longer keeps its selected providers in a providers map, "
                    + "so this fixture cannot supply the world info provider the teleport lookup needs", ex);
        }
    }

    /**
     * Waits for a teleport to hand its outcome to the future, which happens once the chunk under the
     * destination is loaded.
     *
     * @param future the future the teleport was started with
     */
    private void awaitCompletion(final CompletableFuture<Boolean> future) {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            if (future.isDone()) {
                return;
            }
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the teleport outcome");
            }
        }
        fail("the teleport future never completed, so the caller never learns the outcome");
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
     * Refuses every teleport the way the server does when another plugin cancels the teleport event,
     * which {@code AsyncTeleport} answers with {@code false} rather than with success.
     */
    private static final class CancelPlayerTeleport implements Listener {
        @EventHandler(priority = EventPriority.NORMAL)
        public void onPlayerTeleport(final PlayerTeleportEvent event) {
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
