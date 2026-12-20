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
import dev.essence.core.User;
import org.jivesoftware.smack.Chat;
import org.jivesoftware.smack.XMPPConnection;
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
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what the server logs when an XMPP spy copy does not go out.
 *
 * <p>{@code XMPPManager#sendMessage} answers whether the copy left, and {@code EssenceXMPP#broadcastMessage} threw that
 * answer away: a spy whose chat is not open - no connection, a chat that could not be started, a send that failed -
 * simply never received the message and nothing said so. The spy operator has no reply to read, so the log is the only
 * place the loss can appear.</p>
 *
 * <p>The mirror matters as much as the defect: a copy that <em>does</em> go out must still relay and must log nothing,
 * so a fix that warns on every broadcast cannot pass. The delivered case plants an open chat and a connected
 * connection on the real manager, because a successful Smack send needs a server this suite does not have.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpyCopyDroppedTest {

    private static final String SENDER_ADDRESS = "sender@example.org";
    private static final String DROPPED_ADDRESS = "dropped@example.org";
    private static final String DELIVERED_ADDRESS = "delivered@example.org";

    private Essence ess;
    private ServerMock server;
    private Recorder recorder;
    private final List<PlayerMock> spies = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugins() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("spyWorld");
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
        // The addon's logger is a LoggerProvider whose log(Level, String) forwards to the JUL logger it was built
        // over, so a handler on the provider alone would never see a record. Both are attached: the guard case below
        // proves this harness can see an addon warning at all.
        EssenceXMPP.getWrappedLogger().addHandler(this.recorder);
        Logger.getLogger("EssenceXMPP").addHandler(this.recorder);
    }

    @AfterEach
    public void stopRecording() {
        EssenceXMPP.getWrappedLogger().removeHandler(this.recorder);
        Logger.getLogger("EssenceXMPP").removeHandler(this.recorder);
    }

    @Test
    public void theHarnessSeesAnAddonWarning() {
        EssenceXMPP.getWrappedLogger().log(Level.WARNING, "spy harness probe");

        assertTrue(this.recorder.said().contains("spy harness probe"),
                "this harness cannot see the addon's warnings, so every case below would pass or fail without reading"
                        + " the log at all. The recorder saw: [" + this.recorder.said() + "]");
    }

    @Test
    public void aDroppedCopyIsReported() {
        this.clearSpies();
        spy("spyDropped", DROPPED_ADDRESS);
        final User sender = this.ess.getUser(this.server.addPlayer("spySender"));

        EssenceXMPP.getInstance().broadcastMessage(sender, "hello from the server", SENDER_ADDRESS);

        final String said = this.recorder.said();
        assertTrue(said.contains(DROPPED_ADDRESS),
                "the spy copy never left and nothing says so: XMPPManager#sendMessage answered false - no chat is open"
                        + " for that address - and EssenceXMPP#broadcastMessage discards the answer, so the operator who"
                        + " ran /xmppspy believes the player's traffic is being copied to them. The log said: ["
                        + said + "]");
        assertTrue(said.contains(sender.getName()),
                "the warning does not name the player whose message was not copied, so an operator cannot tell which"
                        + " conversation was lost. The log said: [" + said + "]");
    }

    @Test
    public void aDeliveredCopyIsSilent() throws Exception {
        this.clearSpies();
        spy("spyDelivered", DELIVERED_ADDRESS);
        final List<String> delivered = new ArrayList<>();
        this.openChat(DELIVERED_ADDRESS, delivered);
        final User sender = this.ess.getUser(this.server.addPlayer("spyQuietSender"));

        EssenceXMPP.getInstance().broadcastMessage(sender, "hello again", SENDER_ADDRESS);

        assertEquals(1, delivered.size(),
                "the copy did not go out, so this case cannot show that a delivered copy stays quiet. Delivered: ["
                        + delivered + "]");
        assertFalse(this.recorder.said().contains(DELIVERED_ADDRESS),
                "a copy that reached its spy was reported as lost, so the warning above cannot be read as naming a real"
                        + " loss. The log said: [" + this.recorder.said() + "]");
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

    /**
     * Plants an open chat and a connected connection on the real manager, which is what a successful Smack send needs.
     */
    @SuppressWarnings("unchecked")
    private void openChat(final String address, final List<String> delivered) throws Exception {
        final Field xmppField = EssenceXMPP.class.getDeclaredField("xmpp");
        xmppField.setAccessible(true);
        final XMPPManager manager = (XMPPManager) xmppField.get(EssenceXMPP.getInstance());

        final Chat chat = mock(Chat.class);
        doAnswer(invocation -> {
            delivered.add((String) invocation.getArgument(0));
            return null;
        }).when(chat).sendMessage(anyString());

        final Field chatsField = XMPPManager.class.getDeclaredField("chats");
        chatsField.setAccessible(true);
        ((Map<String, Chat>) chatsField.get(manager)).put(address, chat);

        final XMPPConnection connection = mock(XMPPConnection.class);
        when(connection.isConnected()).thenReturn(true);
        final Field connectionField = XMPPManager.class.getDeclaredField("connection");
        connectionField.setAccessible(true);
        connectionField.set(manager, connection);
    }

    private static final class Recorder extends Handler {
        private final List<String> lines = Collections.synchronizedList(new ArrayList<>());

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
