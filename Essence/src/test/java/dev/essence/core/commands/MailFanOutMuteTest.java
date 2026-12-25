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
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a muted player cannot fan mail out to every mailbox.
 *
 * <p>{@code /mail send} and {@code /mail sendtemp} refuse a muted sender with the {@code voiceSilenced} family, but
 * {@code /mail sendall} and {@code /mail sendtempall} never asked {@code User#isMuted()} at all, so a muted staffer
 * still broadcast to every inbox on the server.</p>
 */
public class MailFanOutMuteTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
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

    @Test
    public void aMutedPlayerCannotSendAll() throws Exception {
        final User sender = this.mutedSender("mailMutedSendAll", "essence.mail.sendall");
        final User bystander = this.bystander("mailMutedSendAllWitness");
        final int before = mailCount(bystander);

        final String key = this.refusalKey(sender, new String[] {"sendall", "a notice for everyone"});
        TestTeardown.settleAsyncWork(server);

        assertTrue(key.startsWith("voiceSilenced"),
                "a muted sender was refused with " + key + " rather than the silence wording /mail send uses");
        assertEquals(before, mailCount(bystander),
                "a muted player holding essence.mail.sendall still put a notice in every mailbox: /mail sendall "
                        + "does not ask whether the sender is muted, unlike /mail send");
    }

    @Test
    public void aMutedPlayerCannotSendTempAll() throws Exception {
        final User sender = this.mutedSender("mailMutedSendTempAll", "essence.mail.sendtempall");
        final User bystander = this.bystander("mailMutedSendTempAllWitness");
        final int before = mailCount(bystander);

        final String key = this.refusalKey(sender,
                new String[] {"sendtempall", "1h", "a timed notice for everyone"});
        TestTeardown.settleAsyncWork(server);

        assertTrue(key.startsWith("voiceSilenced"),
                "a muted sender was refused with " + key + " rather than the silence wording /mail sendtemp uses");
        assertEquals(before, mailCount(bystander),
                "a muted player holding essence.mail.sendtempall still put a timed notice in every mailbox: "
                        + "/mail sendtempall does not ask whether the sender is muted, unlike /mail sendtemp");
    }

    private User mutedSender(final String name, final String permission) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        player.addAttachment(ess, permission, true);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        user.setMuted(true);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        return user;
    }

    private User bystander(final String name) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        user.setMailList(new ArrayList<>(Arrays.asList(new MailMessage(false, false, "Sender", UUID.randomUUID(),
                1_600_000_000_000L, 0L, "an old letter"))));
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        return user;
    }

    private String refusalKey(final User sender, final String[] args) throws Exception {
        Essence.TESTING = false;
        try {
            command().run(server, sender, "mail", args);
            return "no refusal";
        } catch (final TranslatableException refused) {
            return refused.getTlKey();
        } finally {
            Essence.TESTING = true;
        }
    }

    private static int mailCount(final User user) {
        final ArrayList<MailMessage> mail = user.getMailMessages();
        assertNotNull(mail, "the bystander's mailbox is unreadable, so the fan-out could not be checked");
        return mail.size();
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static Commandmail command() {
        final Commandmail command = new Commandmail();
        command.setEssence(ess);
        return command;
    }
}
