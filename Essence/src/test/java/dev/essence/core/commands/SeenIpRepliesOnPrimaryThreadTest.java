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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.adventure.ComponentHolder;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /seen <ip>} answers on the server thread.
 *
 * <p>The account scan reads every user record, so it belongs on a worker; the answer it produces is written to the
 * sender's connection, which belongs to the server thread. The command already has the helper for this — the profile
 * path two methods above posts its reply back through {@code sendOnPrimaryThread} — and the ip search beside it did
 * not, so the reply to a slow scan arrived from whichever pool thread finished the walk.</p>
 *
 * <p>The observation is the thread, not a crash: every reply is recorded with the thread that sent it, so the case is
 * deterministic where any resulting fault would not be.</p>
 */
public class SeenIpRepliesOnPrimaryThreadTest {

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** Every reply the ip search sends comes from the caller's thread, where the scan's own thread is not it. */
    @Test
    public void theIpSearchRepliesOnTheServerThread() throws Throwable {
        final String serverThread = Thread.currentThread().getName();
        final RecordingSource source = new RecordingSource(this.ess, this.server.getConsoleSender(), serverThread);

        final Commandseen command = new Commandseen();
        command.setEssence(this.ess);
        command.run(this.server, source, "seen", new String[]{"203.0.113.7"});

        TestTeardown.awaitState(this.server, "the /seen ip search to answer",
                () -> source.answered("noMatchingPlayers") || source.answered("matchingIPAddress"));

        assertFalse(source.everything().isEmpty(),
                "the /seen ip search answered nothing at all, so this case has nothing to observe");
        assertTrue(source.offThread().isEmpty(),
                "the /seen ip search sent " + source.offThread() + " from a thread other than the server thread '"
                        + serverThread + "': walking the user records is what needs a worker, and a reply is written to "
                        + "the sender's connection, so it has to come back to the thread that owns it. Every reply it "
                        + "sent was " + source.everything());
    }

    /**
     * A source that records what was said and by which thread, without delivering it anywhere.
     *
     * <p>Nothing is sent to a real sender, so the case measures the command's ordering and not the delivery path.</p>
     */
    private static final class RecordingSource extends CommandSource {

        private final List<String> everything = Collections.synchronizedList(new ArrayList<>());
        private final List<String> offThread = Collections.synchronizedList(new ArrayList<>());
        private final String serverThread;

        RecordingSource(final Essence ess, final CommandSender base, final String serverThread) {
            super(ess, base);
            this.serverThread = serverThread;
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.record(tlKey);
        }

        @Override
        public void sendComponent(final ComponentHolder component) {
            this.record("component");
        }

        private void record(final String key) {
            this.everything.add(key);
            if (!this.serverThread.equals(Thread.currentThread().getName())) {
                this.offThread.add(key + " on " + Thread.currentThread().getName());
            }
        }

        private boolean answered(final String key) {
            return this.everything.contains(key);
        }

        private List<String> everything() {
            return this.everything;
        }

        private List<String> offThread() {
            return this.offThread;
        }
    }
}
