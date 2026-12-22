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
package dev.essence.core.messaging;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.commands.NoChargeException;
import dev.essence.legacy.api.events.PrivateMessagePreSendEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A whisper a plugin cancels in {@code PrivateMessagePreSendEvent} is answered to its sender as delivered: the
 * cancelled response falls through the same branch as a success, so the sender reads the {@code msgFormat} line for a
 * message that never left, and the social-spy line describes it as delivered too.
 *
 * <p>What the sender is owed is the sentence the rest of the plugin answers a plugin refusal with - "that did nothing:
 * another plugin refused it" - and no delivery line for a message nobody received.</p>
 */
public class MessageCancelledTellsTheSenderTest {

    private static final String MARKER = "whisperThatNeverLeft";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("msgCancelledWorld");
        server.getPluginManager().registerEvents(new Refuser(), ess);
    }

    @AfterAll
    public static void tearDown() {
        // TESTING stays set across the unmock: Essence#onDisable asks a provider for the server state unless TESTING
        // short-circuits it, and the provider is gone by then.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aWhisperAPluginCancelsSaysSoRatherThanClaimingDelivery() throws Exception {
        final PlayerMock sender = server.addPlayer("msgCancelledSender");
        final PlayerMock recipient = server.addPlayer("msgCancelledRecipient");
        final User senderUser = ess.getUser(sender);
        TestTeardown.awaitSettled(server, "the join flow's save of msgCancelledSender to land");
        drain(sender);
        drain(recipient);
        runMsg(senderUser, recipient.getName());

        final List<String> told = drain(sender);
        final String said = String.join(" | ", told);
        assertTrue(said.contains("another plugin refused it"), "the sender was not told the whisper was refused by a"
                + " plugin; what reached them was: " + said);
        assertFalse(said.contains(MARKER), "the sender was shown the delivery line for a message a plugin cancelled: "
                + said);
        assertTrue(drain(recipient).isEmpty(), "the recipient was shown a message a plugin cancelled");
    }

    /** Runs {@code /msg} through the charging overload every command is dispatched through, as a server would. */
    private static void runMsg(final User user, final String target) throws Exception {
        final IEssenceCommand command = (IEssenceCommand) Essence.class.getClassLoader()
                .loadClass("dev.essence.core.commands.Commandmsg").getDeclaredConstructor().newInstance();
        command.setEssence(ess);
        try {
            command.run(server, user, "msg", null, new String[]{target, MARKER});
        } catch (final NoChargeException declined) {
            // Nothing was delivered, so the command owed nothing: the assertions read what the sender was told.
        }
    }

    private static List<String> drain(final PlayerMock player) {
        final List<String> said = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            said.add(next);
            next = player.nextMessage();
        }
        return said;
    }

    /** Cancels the whisper the case is about, and lets every other message through. */
    public static class Refuser implements Listener {
        @EventHandler
        public void onPreSend(final PrivateMessagePreSendEvent event) {
            if (event.getMessage().contains(MARKER)) {
                event.setCancelled(true);
            }
        }
    }
}
