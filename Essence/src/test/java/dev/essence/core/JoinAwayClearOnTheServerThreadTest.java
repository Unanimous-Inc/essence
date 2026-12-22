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

import dev.essence.legacy.api.events.AfkStatusChangeEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the join flow's own away-clear is dispatched on the server thread.
 *
 * <p>{@code EssencePlayerListener} hands the whole join body to {@code runTaskAsynchronously}, and the bookkeeping that
 * clears a returning player's away flag — {@code updateActivity(false, Cause.JOIN)} → {@code setAfk(false)} — runs on
 * that worker. {@code AfkStatusChangeEvent} is cancellable and every listener of it, ours and any plugin's, then runs
 * off the primary thread; when it lands while {@code /afk} is deciding its answer, the command can report a refusal
 * that never happened.</p>
 *
 * <p>The case makes a record that is away when the join loads it, which is the only state in which the join flow
 * clears anything, and asserts that first: a run where nothing was cleared cannot say anything about the thread.</p>
 */
public class JoinAwayClearOnTheServerThreadTest {

    private static final String PLAYER_NAME = "afkJoinPlayer";

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("afkJoinWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** The join flow clears the away flag on the server thread. */
    @Test
    public void theJoinAwayClearRunsOnTheServerThread() {
        final String serverThread = Thread.currentThread().getName();
        final AfkRecorder recorder = new AfkRecorder();
        this.server.getPluginManager().registerEvents(recorder, this.ess);

        // First session: mark the player away, then leave, so the record the next join loads carries it.
        final PlayerMock first = this.server.addPlayer(PLAYER_NAME);
        final UUID playerId = first.getUniqueId();
        TestTeardown.awaitSettled(this.server, "the first join flow to finish");
        final User away = this.ess.getUser(first);
        away.setAfk(true);
        assertTrue(away.isAfk(),
                "the fixture could not mark " + PLAYER_NAME + " away, so the join flow has nothing to clear and this "
                        + "case could not tell the thread apart");
        TestTeardown.settleAsyncWork(this.server);
        first.disconnect();
        TestTeardown.settleAsyncWork(this.server);

        recorder.clear();
        final PlayerMock second = new PlayerMock(this.server, PLAYER_NAME, playerId);
        this.server.addPlayer(second);
        TestTeardown.awaitState(this.server, "the join flow to clear the away flag",
                () -> recorder.fired());

        assertTrue(recorder.fired(),
                "the join flow cleared nothing at all for " + PLAYER_NAME + ": the record it loaded was not away, so "
                        + "this case has no event whose thread it can judge");
        assertTrue(recorder.onThread(serverThread),
                "the join flow dispatched " + recorder.threads() + " rather than on the server thread '"
                        + serverThread + "': every listener of that event then runs off the primary thread, and the "
                        + "clear lands whenever the worker gets to it — which is how /afk came to answer a refusal that "
                        + "never happened");
        assertTrue(second.isOnline(), "the second join did not complete, so the case observed the wrong flow");
    }

    /**
     * Records the threads {@code AfkStatusChangeEvent} is dispatched on.
     */
    private static final class AfkRecorder implements Listener {

        private final List<String> threads = Collections.synchronizedList(new ArrayList<>());
        private final List<AfkStatusChangeEvent.Cause> causes = Collections.synchronizedList(new ArrayList<>());

        @EventHandler
        public void onAfkChange(final AfkStatusChangeEvent event) {
            this.causes.add(event.getCause());
            this.threads.add(Thread.currentThread().getName());
        }

        private void clear() {
            this.threads.clear();
            this.causes.clear();
        }

        private boolean fired() {
            return !this.threads.isEmpty();
        }

        private boolean onThread(final String name) {
            synchronized (this.threads) {
                for (final String thread : this.threads) {
                    if (!name.equals(thread)) {
                        return false;
                    }
                }
                return true;
            }
        }

        private List<String> threads() {
            return new ArrayList<>(this.threads);
        }
    }
}
