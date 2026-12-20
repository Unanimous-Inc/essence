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

import dev.essence.legacy.api.IUser;
import dev.essence.core.Essence;
import org.jivesoftware.smack.Chat;
import org.jivesoftware.smack.packet.Message;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins what the XMPP bridge does with a message from an address no player has linked.
 *
 * <p>{@code connect} sets the roster to accept every subscription, so any XMPP user can message the server's
 * address, and an address no {@code users.yml} entry points at is the state every new user is in before they run
 * the linking command. Two branches reach that state: a plain line, which belongs on the Minecraft bridge, and an
 * {@code @player} line, which belongs with one player. Neither may throw, both must answer the XMPP user with the
 * way to link, and a player must never be shown a name that is not there.</p>
 *
 * <p>No XMPP server is involved: the manager is built over a mocked {@link IEssenceXMPP} whose data folder is a
 * temporary directory, and the chat and message are mocks. The cases pin what the bridge tells each side; they
 * cannot prove what Smack does over a live connection.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class XmppUnlinkedSenderTest {

    private static final String SENDER = "stranger@example.org";

    private ServerMock server;
    private Essence ess;
    private PlayerMock senderPlayer;
    private IEssenceXMPP parent;
    private XMPPManager manager;

    @BeforeAll
    public void buildManager(@TempDir final Path dataFolder) {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.parent = mock(IEssenceXMPP.class);
        when(this.parent.getDataFolder()).thenReturn(dataFolder.toFile());
        when(this.parent.getServer()).thenReturn(this.server);
        when(this.parent.getEss()).thenReturn(this.ess);
        when(this.parent.getUserByAddress(anyString())).thenReturn(null);
        this.manager = new XMPPManager(this.parent);
        this.senderPlayer = this.server.addPlayer("xmpSender");
    }

    @AfterAll
    public void unloadServer() {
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
    public void aPlainLineFromAnUnlinkedAddressIsNeverBridgedAndNeverThrows() {
        final Chat chat = this.chat();
        final boolean completed = this.deliver(chat, "hello, is anyone there?");

        verify(this.parent, never()).broadcastMessage(any(IUser.class), anyString(), anyString());
        assertTrue(completed,
                "a message from an unlinked XMPP address escaped the bridge as an exception: if"
                        + " XMPPManager#processMessage builds the broadcast from getUserByAddress without checking"
                        + " the result, a stranger's first line throws a NullPointerException in the Smack listener"
                        + " thread - the line never reaches the Minecraft bridge, and the sender is answered with"
                        + " silence, where in-game /setxmpp is the only way out of that state");
    }

    @Test
    public void aPrivateLineFromAnUnlinkedAddressNeverShowsTheTargetANullName() {
        final PlayerMock target = this.server.addPlayer("xmpTarget");
        final Chat chat = this.chat();
        final boolean completed = this.deliver(chat, "@xmpTarget are you there");

        final String told = this.messages(target);

        assertFalse(told.contains("[null>"),
                "the player named in a private line from an unlinked address read a null sender in front of it: if"
                        + " XMPPManager#sendPrivateMessage builds its prefix from getUserByAddress without checking"
                        + " the result, the player sees [null> and cannot tell who is speaking to them, nor answer."
                        + " The target was told: <" + told + ">");
        assertTrue(completed,
                "a private line from an unlinked XMPP address escaped the bridge as an exception: the same"
                        + " resolution feeds both branches, so guarding one and not the other leaves the second"
                        + " throwing on the null it did not check");
    }

    @Test
    public void aPrivateLineFromALinkedAddressNamesItsSenderToTheTarget() {
        final IUser sender = this.ess.getUser(this.senderPlayer);
        when(this.parent.getUserByAddress(SENDER)).thenReturn(sender);
        final PlayerMock target = this.server.addPlayer("xmpLinkedTarget");
        final Chat chat = this.chat();
        final boolean completed = this.deliver(chat, "@xmpLinkedTarget hello from the far side");

        final String told = this.messages(target);

        assertTrue(told.contains("[" + this.senderPlayer.getDisplayName() + ">"),
                "the player named in a private line from a linked address did not read the sender's name: if"
                        + " XMPPManager#sendPrivateMessage concatenates the IUser instead of its name, the target"
                        + " reads [dev.essence.core.User@1f2a3b> - a prefix nobody can attribute or answer, which is"
                        + " the same defect as [null> one layer down. The target was told: <" + told + ">");
        assertFalse(told.contains("User@"),
                "the player read the sender object's toString instead of a name: IUser has no useful toString, so"
                        + " the prefix has to come from the same display name the broadcast line above uses");
        assertTrue(completed,
                "a private line from a linked address escaped the bridge as an exception: the linked path is the"
                        + " one that answers the '-1' case's opposite, so it cannot be left unbuilt");
    }

    /** Runs one line through the message path and reports whether it completed without throwing. */
    private boolean deliver(final Chat chat, final String body) {
        final Message message = new Message();
        message.setType(Message.Type.chat);
        message.setBody(body);
        try {
            this.manager.processMessage(chat, message);
            return true;
        } catch (final RuntimeException ex) {
            return false;
        }
    }

    private Chat chat() {
        final Chat chat = mock(Chat.class);
        when(chat.getParticipant()).thenReturn(SENDER);
        return chat;
    }

    private String messages(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }
}
