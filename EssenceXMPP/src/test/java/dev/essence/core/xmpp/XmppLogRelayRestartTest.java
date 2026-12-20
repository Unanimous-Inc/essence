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
import org.jivesoftware.smack.Chat;
import org.jivesoftware.smack.XMPPConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that the console relay survives the restart a config reload gives it, and that the records it could not send
 * while it was down are sent when it comes back.
 *
 * <p>{@code /essence reload} runs {@code XMPPManager#reloadConfig}, which disconnects the relay thread and starts a new
 * one. The thread stopped when the old one was interrupted, and nothing ever set it running again, so the new thread
 * fell through its own loop on the first test and removed the handler. With {@code log-enabled: true} still in
 * {@code config.yml}, the handler was then re-attached and nothing took the records out again: the server relayed no
 * console line to XMPP until it was restarted, said nothing about having stopped, and collected a {@code LogRecord} for
 * every line the console produced for as long as it ran.</p>
 *
 * <p>The case runs the lifecycle a server has rather than reflecting into {@code reloadConfig}: the relay is started the
 * way enable starts it, then {@code disconnect()} is called the way a reload calls it, then
 * {@code startLoggerThread()} the way the reload does. A real {@code connect()} cannot be driven here - the shipped
 * {@code xmpp.server} is the {@code example.com} sentinel and a successful Smack connect needs a live server - so the
 * open chat and the connected connection are planted on the real manager, exactly as {@code SpyCopyDroppedTest} does
 * for its own send cases.</p>
 */
public class XmppLogRelayRestartTest {

    private static final String RECIPIENT = "relay@example.org";
    private static final long AWAIT_TIMEOUT_MS = 8000L;
    private static final long AWAIT_POLL_MS = 20L;

    private ServerMock server;
    private XMPPManager manager;
    private final List<String> delivered = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    public void loadServerAndPlugins() throws Exception {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppRelayWorld");
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        final File userdata = new File(ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            assertTrue(userdata.mkdirs(), "the fixture userdata folder could not be created");
        }
        MockBukkit.load(EssenceXMPP.class);
        this.manager = (XMPPManager) field(EssenceXMPP.class, "xmpp").get(EssenceXMPP.getInstance());
        assertNotNull(this.manager, "the addon did not build a manager, so nothing below could run");
        this.plant();
    }

    @AfterEach
    public void unloadServerAndPlugins() {
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aRelayRestartedByAReloadStillDeliversTheNextRecord() throws Exception {
        this.startRelay();
        this.stopRelayAsAReloadDoes();

        this.startRelay();
        this.manager.publish(record("the console line after the reload"));

        this.awaitDelivered();
        assertFalse(this.relayIsDead(),
                "the relay thread that the restart started is already gone, so the line this case published was never"
                        + " sent and nothing will be sent until the server restarts");
        assertTrue(this.queuedRecords().isEmpty(),
                "the relay is gone but is still holding " + this.queuedRecords().size() + " record(s): with log-enabled"
                        + " on, that set grows by one entry per console line for the life of the server");
    }

    @Test
    public void aRecordPublishedWhileTheRelayIsDownIsSentWhenItComesBack() throws Exception {
        this.startRelay();
        this.stopRelayAsAReloadDoes();
        this.manager.publish(record("the console line during the reload"));

        this.startRelay();

        this.awaitDelivered();
    }

    /**
     * Starts the relay the way {@code reloadConfig} does once the connection exists.
     */
    private void startRelay() throws Exception {
        final Method start = XMPPManager.class.getDeclaredMethod("startLoggerThread");
        start.setAccessible(true);
        start.invoke(this.manager);
    }

    /**
     * Stops the relay the way a reload does, and waits for the thread to be gone so the case measures the restart and
     * not a race between two threads.
     */
    private void stopRelayAsAReloadDoes() throws Exception {
        final Thread old = (Thread) field(XMPPManager.class, "loggerThread").get(this.manager);
        this.manager.disconnect();
        if (old == null) {
            return;
        }
        final long deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS;
        while (old.isAlive() && System.currentTimeMillis() < deadline) {
            Thread.sleep(AWAIT_POLL_MS);
        }
        assertFalse(old.isAlive(), "the relay thread a disconnect interrupts was still running after "
                + AWAIT_TIMEOUT_MS + " ms, so this case cannot tell a restart from the old thread");
    }

    private boolean relayIsDead() throws Exception {
        final Thread thread = (Thread) field(XMPPManager.class, "loggerThread").get(this.manager);
        return thread == null || !thread.isAlive();
    }

    @SuppressWarnings("unchecked")
    private Set<LogRecord> queuedRecords() throws Exception {
        return (Set<LogRecord>) field(XMPPManager.class, "logrecords").get(this.manager);
    }

    private void awaitDelivered() throws Exception {
        final long deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline && this.delivered.isEmpty()) {
            Thread.sleep(AWAIT_POLL_MS);
        }
        assertFalse(this.delivered.isEmpty(),
                "no console line reached the XMPP log user after the relay was restarted, so a server with log-enabled"
                        + " on stopped relaying its console on the first reload and says nothing about it. Delivered: ["
                        + this.delivered + "], still queued: " + this.queuedRecords().size() + " record(s)");
    }

    private static LogRecord record(final String message) {
        return new LogRecord(Level.INFO, message);
    }

    /**
     * Plants what a working relay needs on the real manager: an open chat that records what it is sent, a connection
     * that answers as connected, the user the records go to, and the level {@code publish} filters on.
     */
    @SuppressWarnings("unchecked")
    private void plant() throws Exception {
        final Chat chat = mock(Chat.class);
        doAnswer(invocation -> {
            this.delivered.add((String) invocation.getArgument(0));
            return null;
        }).when(chat).sendMessage(anyString());

        final XMPPConnection connection = mock(XMPPConnection.class);
        when(connection.isConnected()).thenReturn(true);

        field(XMPPManager.class, "connection").set(this.manager, connection);
        ((Map<String, Chat>) field(XMPPManager.class, "chats").get(this.manager)).put(RECIPIENT, chat);
        field(XMPPManager.class, "logUsers").set(this.manager,
                Collections.synchronizedList(new ArrayList<>(Arrays.asList(RECIPIENT))));
        field(XMPPManager.class, "logLevel").set(this.manager, Level.INFO);
    }

    private static Field field(final Class<?> owner, final String name) throws Exception {
        final Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
