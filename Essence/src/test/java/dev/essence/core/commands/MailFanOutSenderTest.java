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

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.Console;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins who a player's {@code /mail sendall} says it is from.
 *
 * <p>{@code Commandmail} built {@code SendAll} with the invoking player, and {@code SendAll} hands that recipient
 * straight to {@code User#sendMail} for every account, so a staff member's fan-out arrived as a personal message from
 * that staff member: every player on the server read their name as the author of a server-wide notice. The sender of
 * record is the server; the permission and the answer stay with the player who ran it.</p>
 *
 * <p>There is no reply door for mail in this tree — {@code plugin.yml}'s {@code mail} usage lists
 * {@code read|clear|clearall|send|sendtemp|sendall|sendtempall} and no reply subcommand, and no bundle holds a mail
 * reply sentence — so a recipient cannot answer this message in a way that lands anywhere, whatever name it carries.</p>
 */
public class MailFanOutSenderTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("mailFanOutWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * A staff player's {@code /mail sendall} reaches the recipient's mailbox as the server, and the player who ran it
     * still reads the answer.
     *
     * @throws Exception when the fixture itself fails: the case fails on its own assertions otherwise
     */
    @Test
    public void aPlayersFanOutArrivesAsTheServerAndThePlayerStillReadsTheAnswer() throws Exception {
        final PlayerMock staffPlayer = server.addPlayer("mailFanOutStaff");
        final User staff = ess.getUser(staffPlayer);
        final PlayerMock recipientPlayer = server.addPlayer("mailFanOutRecipient");
        final User recipient = ess.getUser(recipientPlayer);
        TestTeardown.awaitSettled(server, "the join flow of " + staff.getName() + " and " + recipient.getName());

        final PermissionAttachment sendAll = staffPlayer.addAttachment(ess, "essence.mail.sendall", true);
        try {
            Essence.TESTING = false;
            command().run(server, staff, "mail", new String[]{"sendall", "fan-out-body"});
        } finally {
            Essence.TESTING = true;
            sendAll.remove();
        }

        TestTeardown.awaitState(server, "the fan-out to reach the mailbox of " + recipient.getName(), () -> {
            for (final MailMessage message : recipient.getMailMessages()) {
                if ("fan-out-body".equals(message.getMessage())) {
                    return true;
                }
            }
            return false;
        });

        final MailMessage delivered = mailWithBody(recipient, "fan-out-body");
        assertNotNull(delivered, "the fan-out never reached the recipient's mailbox: " + recipient.getMailMessages());
        assertEquals(Console.getInstance().getName(), delivered.getSenderUsername(),
                "the recipient's mail names " + delivered.getSenderUsername() + " as its author, so a staff member's"
                        + " server-wide notice arrives as a personal message from that member instead of from the"
                        + " server");
        assertNull(delivered.getSenderUUID(),
                "the fan-out mail carries " + delivered.getSenderUUID() + " as its author's account, so a recipient"
                        + " reads a player where the sender of record must be the server");

        final List<String> said = new ArrayList<>();
        TestTeardown.awaitState(server, "the fan-out's answer to land for " + staff.getName(), () -> {
            String next = staffPlayer.nextMessage();
            while (next != null) {
                said.add(next);
                next = staffPlayer.nextMessage();
            }
            return !said.isEmpty();
        });
        assertTrue(said.toString().contains("Mail sent"),
                "the player who ran the fan-out was told nothing about it: " + said);
    }

    private static MailMessage mailWithBody(final User user, final String body) {
        for (final MailMessage message : user.getMailMessages()) {
            if (body.equals(message.getMessage())) {
                return message;
            }
        }
        return null;
    }

    private static Commandmail command() {
        final Commandmail command = new Commandmail();
        command.setEssence(ess);
        return command;
    }
}
