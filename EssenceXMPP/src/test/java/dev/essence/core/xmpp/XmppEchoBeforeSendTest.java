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
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /xmpp} shows the sender when the message could not be sent.
 *
 * <p>{@code Commandxmpp} echoes {@code [sender>address] message} before it calls {@code sendMessage}, and only then
 * answers "Error sending message." when the send failed. With no XMPP link - the state a server is in whenever the
 * connection is down - the sender is left with a line that reads exactly like a delivered message, and the error line
 * underneath it. The echo claims the state before the state is known.</p>
 *
 * <p>No fixture is needed for the refusal: {@code XMPPManager#sendMessage} answers false for every address while no
 * chat is open, which is what a server with no XMPP connection has.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class XmppEchoBeforeSendTest {

    private static final String ADDRESS = "receiver@example.org";

    private Essence ess;
    private ServerMock server;

    @BeforeAll
    public void loadServerAndPlugins() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppEchoWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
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

    @Test
    public void aMessageThatWasNotSentIsNotEchoedAsSent() {
        final PlayerMock receiver = this.server.addPlayer("xmppEchoReceiver");
        this.ess.getUser(receiver);
        assertTrue(EssenceXMPP.getInstance().linkAddress(receiver, ADDRESS),
                "the harness could not link the receiver, so /xmpp would refuse before it ever tried to send");

        final PlayerMock sender = this.server.addPlayer("xmppEchoSender");
        this.ess.getUser(sender);
        sender.addAttachment(this.ess, "essence.xmpp", true);

        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(sender, "xmpp " + receiver.getName() + " meet me at spawn");
        } finally {
            Essence.TESTING = testing;
        }

        final String said = ChatColor.stripColor(messages(sender));
        assertTrue(said.contains("Error sending message."),
                "the harness could not produce a failed send, so this case cannot show what a sender is told. The"
                        + " sender was told: [" + said + "]");
        assertFalse(said.contains("xmppEchoSender>" + ADDRESS + "] meet me at spawn"),
                "the sender was shown their message as if it had been delivered - [sender>address] meet me at spawn -"
                        + " while the XMPP link refused it, so the only evidence of the failure is a second line saying"
                        + " so underneath a transcript that reads as sent. The sender was told: [" + said + "]");
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
