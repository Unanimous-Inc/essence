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
package dev.essence.core;

import dev.essence.api.v2.services.mail.MailSender;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code MailService#sendMail} is the door a plugin posts mail through, and a mailbox its file refused left the
 * recipient with no mail and the console with no word about it: the {@code IllegalStateException} from
 * {@code setMailList} travelled straight out of the service, so only the caller that caught it - and no operator -
 * knew a message had been lost.
 *
 * <p>Log-only, as ruled: the refusal still reaches the caller, because {@code /mail send} and {@code /mail sendall}
 * answer their sender from that very throw and give the sender's allowance back on it. What is added is one WARNING
 * per call naming the recipient, the size of the mailbox and the words "was not saved" - the phrase an operator greps
 * for. The disk is refused by standing a directory where the player's data file goes, the way
 * {@code UserDataIgnoreWriteTest} does it.</p>
 *
 * <p>The capture sits on {@code Logger.getLogger(ess.getName())} rather than on {@code Essence#getWrappedLogger()},
 * because {@code LoggerProvider#log} overrides the JUL methods and forwards every record to that parent: a handler on
 * the provider never sees a line, which is a harness that fails silently rather than a product that logs nothing.</p>
 */
public class MailTheFileRefusesIsReportedTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("mailRefusedWorld");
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
    public void mailTheFileRefusesIsNotDeliveredAndTheRefusalIsLogged() {
        final User recipient = newUser("mailRefusedRecipient");
        final File file = userFile(recipient);
        final List<LogRecord> records = new ArrayList<>();
        final Logger logger = Logger.getLogger(ess.getName());
        final Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        replaceWithDirectory(file);
        boolean refused = false;
        try {
            ess.getMail().sendMail(recipient, console(), "hold this", 0L);
        } catch (final IllegalStateException ex) {
            refused = true;
        } finally {
            restoreFile(file);
            logger.removeHandler(capture);
        }

        final String said = answeredWarning(records);
        assertNotNull(said, "the mailbox write was refused and no WARNING saying the mail was not saved reached the log,"
                + " so an operator reading the console cannot see that the message was lost");
        assertTrue(said.contains(recipient.getName()), "the warning does not name the recipient whose mail was lost: "
                + said);
        assertTrue(said.contains("1 message"), "the warning does not say how much of the mailbox was being written: "
                + said);
        assertTrue(refused, "the refused write was swallowed instead of reaching the caller: /mail send and /mail"
                + " sendall answer their sender from that throw and give back the allowance it spent");
        assertTrue(recipient.getMailMessages().isEmpty(), "the store is serving mail the file refused to write");
    }

    @Test
    public void aMailboxTheFileTakesStillGetsTheMail() {
        final User recipient = newUser("mailServedRecipient");

        ess.getMail().sendMail(recipient, console(), "hold this", 0L);

        assertEquals(1, recipient.getMailMessages().size(), "the message was not stored in a mailbox the file took");
        assertEquals("hold this", recipient.getMailMessages().get(0).getMessage(),
                "the mailbox is serving a different message than the one that was sent");
    }

    private static String answeredWarning(final List<LogRecord> records) {
        String said = null;
        for (final LogRecord record : records) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()
                    && String.valueOf(record.getMessage()).contains("was not saved")) {
                said = record.getMessage();
            }
        }
        return said;
    }

    private static MailSender console() {
        return new MailSender() {
            @Override
            public String getName() {
                return "console";
            }

            @Override
            public UUID getUUID() {
                return null;
            }
        };
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        return user;
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Stands a directory where the player's data file goes, so every write to it is refused. */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
    }
}
