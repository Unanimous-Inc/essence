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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a leaving player's {@code User} is taken out of the player on the server thread.
 *
 * <p>{@code User.dispose()} hands {@code _dispose} to a worker, and that method's first act is
 * {@code this.base.isOnline()} — a read of a Bukkit object from a thread that does not own it — before it replaces
 * {@code base} with an offline stub, which every later reader of {@code getBase()} sees.</p>
 *
 * <p>The observation is the read itself: the joining player records the thread asking whether they are online, so the
 * case sees the thread the swap is decided on without racing it.</p>
 */
public class DisposeSwapsBaseOnTheServerThreadTest {

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("disposeWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** The read that decides whether the base is replaced happens on the server thread. */
    @Test
    public void theBaseSwapIsDecidedOnTheServerThread() {
        final String serverThread = Thread.currentThread().getName();
        final RecordingPlayer player = new RecordingPlayer(this.server, "Leaver", serverThread);
        this.server.addPlayer(player);

        // The join flow asks the player whether they are online from its own worker; that read belongs to the join's
        // unit, not this one, so it is settled before the recording starts.
        TestTeardown.awaitSettled(this.server, "the join flow to finish");
        final User user = this.ess.getUser(player);
        player.reset();
        user.dispose();
        TestTeardown.settleAsyncWork(this.server);

        assertTrue(player.count() >= 1,
                "dispose() asked nothing about the player, so this case has no read whose thread it can judge");
        assertTrue(player.offThread().isEmpty(),
                "dispose() asked the player " + player.offThread() + " from a thread other than the server thread '"
                        + serverThread + "': that read decides whether the player object is replaced under every "
                        + "later reader, and a player object belongs to the thread that owns the connection");
    }

    /**
     * A player that records which thread asked whether they were still online.
     */
    private static final class RecordingPlayer extends PlayerMock {

        private final List<String> offThread = Collections.synchronizedList(new ArrayList<>());
        private final String serverThread;
        private int count;

        RecordingPlayer(final ServerMock server, final String name, final String serverThread) {
            super(server, name);
            this.serverThread = serverThread;
        }

        @Override
        public boolean isOnline() {
            synchronized (this.offThread) {
                this.count++;
            }
            if (!this.serverThread.equals(Thread.currentThread().getName())) {
                this.offThread.add("online? on " + Thread.currentThread().getName());
            }
            return super.isOnline();
        }

        private void reset() {
            synchronized (this.offThread) {
                this.offThread.clear();
                this.count = 0;
            }
        }

        private int count() {
            synchronized (this.offThread) {
                return this.count;
            }
        }

        private List<String> offThread() {
            synchronized (this.offThread) {
                return new ArrayList<>(this.offThread);
            }
        }
    }
}
