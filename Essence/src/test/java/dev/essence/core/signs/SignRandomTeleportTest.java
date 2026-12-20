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
package dev.essence.core.signs;

import dev.essence.core.AsyncTeleport;
import dev.essence.core.CommandSource;
import dev.essence.core.RandomTeleport;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pins that a {@code [RandomTeleport]} sign says so when the teleport it asked for did not happen.
 *
 * <p>The sign handed the async teleport a bare future and attached nothing to the location future, so
 * both ways a random teleport can fail were silent: a refused teleport completes the future with
 * {@code false}, and a failed one completes it exceptionally, and neither reached the player, so a
 * right-click on the sign did nothing at all. Each case below pins one outcome, so a green run means
 * the sign reports every one of them.</p>
 *
 * <p>A server is mocked because {@code RandomTeleport} reads the server's version when the class
 * initialises, but no plugin is loaded, which keeps this class out of the suite's plugin-load
 * budget.</p>
 */
public class SignRandomTeleportTest {

    private static final String LOCATION = "plains";

    private static final String LABEL = "\\ sign: RandomTeleport";

    private IEssence ess;
    private RandomTeleport randomTeleport;
    private AsyncTeleport asyncTeleport;
    private User player;
    private CommandSource source;
    private SignRandomTeleport sign;

    @BeforeAll
    public static void mockServer() {
        MockBukkit.mock();
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(MockBukkit.getMock());
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() {
        this.ess = mock(IEssence.class);
        this.randomTeleport = mock(RandomTeleport.class);
        when(this.ess.getRandomTeleport()).thenReturn(this.randomTeleport);
        this.source = mock(CommandSource.class);
        this.asyncTeleport = mock(AsyncTeleport.class);
        this.player = mock(User.class);
        when(this.player.getSource()).thenReturn(this.source);
        when(this.player.getAsyncTeleport()).thenReturn(this.asyncTeleport);
        this.sign = new SignRandomTeleport();
    }

    @Test
    public void aRefusedTeleportTellsThePlayerItDidNotHappen() throws Exception {
        this.givenLocation();
        this.teleportCompletes(false);

        this.interact();

        verify(this.player).sendTl("tprSignFailed");
        verify(this.player, never()).sendTl("tprSuccess");
        verify(this.ess, never()).showError(any(CommandSource.class), any(Throwable.class), anyString());
    }

    @Test
    public void aTeleportThatFailsTellsThePlayerItDidNotHappen() throws Exception {
        this.givenLocation();
        final TranslatableException failure = new TranslatableException("passengerTeleportFail");
        this.teleportFailsWith(failure);

        this.interact();

        verify(this.ess).showError(same(this.source), same(failure), eq(LABEL));
        verify(this.player, never()).sendTl("tprSuccess");
    }

    @Test
    public void aLocationLookupThatFailsTellsThePlayerItDidNotHappen() throws Exception {
        final TranslatableException failure = new TranslatableException("tprWorldNotLoaded", LOCATION);
        when(this.randomTeleport.getRandomLocation(LOCATION)).thenReturn(failedWith(failure));

        this.interact();

        verify(this.ess).showError(same(this.source), same(failure), eq(LABEL));
        verifyNoInteractions(this.asyncTeleport);
    }

    @Test
    public void aTeleportThatHappenedStillSaysTeleporting() throws Exception {
        this.givenLocation();
        this.teleportCompletes(true);

        this.interact();

        verify(this.player).sendTl("tprSuccess");
        verify(this.player, never()).sendTl("tprSignFailed");
        verify(this.ess, never()).showError(any(CommandSource.class), any(Throwable.class), anyString());
    }

    private void interact() throws Exception {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(1)).thenReturn(LOCATION);
        assertTrue(this.sign.onSignInteract(sign, this.player, "tester", this.ess),
                "a sign that started a teleport reports the interaction as handled");
    }

    private void givenLocation() {
        when(this.randomTeleport.getRandomLocation(LOCATION))
                .thenReturn(CompletableFuture.completedFuture(new Location(mock(World.class), 100.0, 64.0, 100.0)));
    }

    private void teleportCompletes(final boolean success) {
        doAnswer(invocation -> {
            final CompletableFuture<Boolean> future = invocation.getArgument(3);
            future.complete(success);
            return null;
        }).when(this.asyncTeleport).now(any(Location.class), eq(false), any(TeleportCause.class), any());
    }

    private void teleportFailsWith(final Throwable failure) {
        doAnswer(invocation -> {
            final CompletableFuture<Boolean> future = invocation.getArgument(3);
            future.completeExceptionally(failure);
            return null;
        }).when(this.asyncTeleport).now(any(Location.class), eq(false), any(TeleportCause.class), any());
    }

    private static CompletableFuture<Location> failedWith(final Throwable failure) {
        final CompletableFuture<Location> future = new CompletableFuture<>();
        future.completeExceptionally(failure);
        return future;
    }
}
