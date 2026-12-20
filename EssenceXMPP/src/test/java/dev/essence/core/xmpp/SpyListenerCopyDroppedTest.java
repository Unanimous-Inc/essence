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
package dev.essence.core.xmpp;

import dev.essence.core.Essence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a join, quit or chat copy an XMPP spy never received is reported.
 *
 * <p>{@code EssenceXMPPPlayerListener#sendMessageToSpyUsers} schedules one send per spy and throws away the answer
 * {@code XMPPManager#sendMessage} gives, inside a {@code catch (Exception ignored)}: a server whose XMPP link is down
 * drops every join, quit and chat copy with no line anywhere, while the same copy on the player-message path
 * ({@code EssenceXMPP#broadcastMessage}) is reported. The operator who ran {@code /xmppspy} has no reply to read, so
 * the log is the only place the loss can appear.</p>
 *
 * <p>The mirror is pinned too: with no spy linked, a join must log nothing, so a warning on every event cannot pass.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpyListenerCopyDroppedTest {

    private static final String DROPPED_ADDRESS = "listener-spy@example.org";
    private static final String THROWING_ADDRESS = "listener-throwing@example.org";
    private static final String REFUSED_ADDRESS = "listener-refused@example.org";

    private Essence ess;
    private ServerMock server;
    private Recorder recorder;
    private final List<PlayerMock> spies = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugins() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("spyListenerWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final java.io.File userdata = new java.io.File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        MockBukkit.load(EssenceXMPP.class);
    }

    @AfterAll
    public void unloadServerAndPlugins() {
        Essence.TESTING = true;
        try {
            XmppTestTeardown.settleAsyncWork(this.server);
        } finally {
            // Unmock even when the settle fails: a class that leaked work has to fail for itself, and an
            // unmock skipped here leaves the mock standing so the next class dies on "Already mocking" and
            // blames a class that did nothing wrong.
            MockBukkit.unmock();
        }
        Essence.TESTING = false;
    }

    @BeforeEach
    public void recordWarnings() {
        this.recorder = new Recorder();
        EssenceXMPP.getWrappedLogger().addHandler(this.recorder);
        Logger.getLogger("EssenceXMPP").addHandler(this.recorder);
    }

    @AfterEach
    public void stopRecording() {
        EssenceXMPP.getWrappedLogger().removeHandler(this.recorder);
        Logger.getLogger("EssenceXMPP").removeHandler(this.recorder);
    }

    @Test
    public void aJoinCopyTheSpyNeverReceivedIsReported() {
        this.clearSpies();
        spy("spyListener", DROPPED_ADDRESS);

        final PlayerMock joiner = this.server.addPlayer("spyListenerJoiner");
        this.ess.getUser(joiner);
        this.server.getScheduler().performTicks(4L);

        final String said = this.recorder.said();
        assertTrue(said.contains(DROPPED_ADDRESS),
                "the join copy never left and nothing says so: EssenceXMPPPlayerListener#sendMessageToSpyUsers schedules"
                        + " one XMPPManager#sendMessage per spy and discards the answer, so a server whose XMPP link is"
                        + " down loses every join, quit and chat copy with no line anywhere while the operator who ran"
                        + " /xmppspy believes the traffic is being copied. The log said: [" + said + "]");
        assertTrue(said.contains(joiner.getName()),
                "the warning does not name the player whose join was not copied, so an operator cannot tell what was"
                        + " lost. The log said: [" + said + "]");
    }

    @Test
    public void aThrowingAddressIsReportedAlongsideOneThatRefuses() throws Exception {
        this.clearSpies();
        spy("spyThrower", THROWING_ADDRESS);
        spy("spyRefuser", REFUSED_ADDRESS);

        final XMPPManager manager = mock(XMPPManager.class);
        when(manager.sendMessage(THROWING_ADDRESS, "anything")).thenThrow(new IllegalStateException("transport down"));
        when(manager.sendMessage(REFUSED_ADDRESS, "anything")).thenReturn(false);
        this.plantManager(manager);

        final PlayerMock joiner = this.server.addPlayer("spyThrowingJoiner");
        this.ess.getUser(joiner);
        this.server.getScheduler().performTicks(4L);

        final String said = this.recorder.said();
        assertTrue(said.contains(THROWING_ADDRESS),
                "the address whose send threw was dropped silently: a throw ends the loop, so the copy for that spy is"
                        + " lost like any other and has to be named with the rest. The log said: [" + said + "]");
        assertTrue(said.contains(REFUSED_ADDRESS),
                "the address after the throwing one was never attempted, which is the loop ending on the throw rather"
                        + " than on the list. The log said: [" + said + "]");
    }

    @Test
    public void aJoinWithNoSpyLinkedIsSilent() {
        this.clearSpies();

        final PlayerMock joiner = this.server.addPlayer("spyListenerQuietJoiner");
        this.ess.getUser(joiner);
        this.server.getScheduler().performTicks(4L);

        assertEquals("", this.recorder.said(),
                "a join with no spy linked was reported as a lost copy, so the warning above cannot be read as naming a"
                        + " real loss");
    }

    @SuppressWarnings("unchecked")
    private void plantManager(final XMPPManager manager) throws Exception {
        final Field xmppField = EssenceXMPP.class.getDeclaredField("xmpp");
        xmppField.setAccessible(true);
        xmppField.set(EssenceXMPP.getInstance(), manager);
    }

    private void spy(final String name, final String address) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        assertTrue(EssenceXMPP.getInstance().linkAddress(player, address),
                "the harness could not link " + address + ", so no spy exists for this case to speak about");
        assertEquals(Boolean.TRUE, EssenceXMPP.getInstance().toggleSpyAndConfirm(player),
                "the harness could not turn spy on for " + name + ", so this case would prove nothing");
        this.spies.add(player);
    }

    private void clearSpies() {
        for (final PlayerMock player : this.spies) {
            final String address = EssenceXMPP.getInstance().getAddress(player);
            if (address != null && EssenceXMPP.getInstance().getSpyUsers().contains(address)) {
                EssenceXMPP.getInstance().toggleSpyAndConfirm(player);
            }
        }
        this.spies.clear();
    }

    private static final class Recorder extends Handler {
        private final List<String> lines = Collections.synchronizedList(new ArrayList<String>());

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
