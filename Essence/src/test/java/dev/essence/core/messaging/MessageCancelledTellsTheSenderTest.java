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
import dev.essence.legacy.api.events.PrivateMessagePreSendEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A private message a plugin cancels in {@code PrivateMessagePreSendEvent} answers
 * {@code MessageResponse.EVENT_CANCELLED}, and that value has no branch of its own in
 * {@code SimpleMessageRecipient#sendMessage}: it falls into the success branch, so the sender is shown the
 * {@code msgFormat} delivery line for a message that never left and the social-spy line marks it delivered.
 *
 * <p>What the sender is owed is the sentence the rest of the plugin answers a plugin refusal with - "that did
 * nothing: another plugin refused it" - and no delivery line for a message nobody received.</p>
 *
 * <p>Both ends are recording stubs rather than players, so the case reads the words the class chose instead of
 * depending on how a component reaches a mock player's queue.</p>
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
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aWhisperAPluginCancelsSaysSoRatherThanClaimingDelivery() {
        final Recording sender = new Recording("sender");
        final Recording recipient = new Recording("recipient");

        final IMessageRecipient.MessageResponse response =
                new SimpleMessageRecipient(ess, sender).sendMessage(recipient, MARKER);

        assertEquals(IMessageRecipient.MessageResponse.EVENT_CANCELLED, response,
                "the fixture's listener did not cancel the whisper, so this case cannot say what the sender is told");
        assertTrue(sender.lines.toString().contains("cancelledByAPlugin"),
                "the sender was not told the whisper was refused by a plugin; what reached them was: "
                        + sender.lines);
        assertFalse(sender.lines.toString().contains("msgFormat"),
                "the sender was shown the delivery line for a message a plugin cancelled: " + sender.lines);
        assertFalse(sender.lines.toString().contains(MARKER),
                "the sender was shown the cancelled message as though it had been delivered: " + sender.lines);
        assertTrue(recipient.lines.isEmpty(), "the recipient was shown a message a plugin cancelled: "
                + recipient.lines);
    }

    /** Records what a recipient is told, so a case reads the words rather than a mock player's queue. */
    private static final class Recording implements IMessageRecipient {
        private final String name;
        private final List<String> lines = new ArrayList<>();

        private Recording(final String name) {
            this.name = name;
        }

        @Override
        public void sendMessage(final String message) {
            this.lines.add(message);
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.lines.add(args.length == 0 ? tlKey : tlKey + Arrays.toString(args));
        }

        @Override
        public String tlSender(final String tlKey, final Object... args) {
            return tlKey;
        }

        @Override
        public IMessageRecipient.MessageResponse sendMessage(final IMessageRecipient other, final String message) {
            this.lines.add(message);
            return IMessageRecipient.MessageResponse.SUCCESS;
        }

        @Override
        public IMessageRecipient.MessageResponse onReceiveMessage(final IMessageRecipient sender, final String message) {
            this.lines.add(message);
            return IMessageRecipient.MessageResponse.SUCCESS;
        }

        @Override
        public String getName() {
            return this.name;
        }

        @Override
        public UUID getUUID() {
            return new UUID(0L, (long) this.name.hashCode());
        }

        @Override
        public String getDisplayName() {
            return this.name;
        }

        @Override
        public boolean isReachable() {
            return true;
        }

        @Override
        public IMessageRecipient getReplyRecipient() {
            return null;
        }

        @Override
        public void setReplyRecipient(final IMessageRecipient recipient) {
        }

        @Override
        public boolean isHiddenFrom(final Player player) {
            return false;
        }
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
