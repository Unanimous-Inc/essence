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
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /mail clearall} and {@code /mail sendall} say when one mailbox's file refuses the write.
 *
 * <p>Both fan out over every user file on the asynchronous pool and answered before the sweep had written anything:
 * {@code mailClearedAll} - "Mail cleared for all players!" - and {@code mailSent} went out on the command's own thread
 * while the sweep was still to run, and a file that refused was only logged. The operator was told a full clear while
 * a mailbox still held its mail, and the player found it again after a restart.</p>
 *
 * <p>The clean sweep has to keep saying exactly what it says today, so the second case pins the sentence for a server
 * where nothing refused.</p>
 */
public class MailFanOutRefusalTest {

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
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aClearAllOneFileRefusedIsNotAnnouncedAsAFullClear() throws Exception {
        final User healthy = userWithMail("mailFanOutHealthy");
        final User refused = userWithMail("mailFanOutRefused");
        final File refusedFile = userFile(refused);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(refusedFile.isFile(), "the file under test was never written, so refusing it below is impossible");
        assertTrue(refusedFile.setWritable(false),
                "the file under test could not be made unwritable, so the sweep would go through: " + refusedFile);

        final ReplyRecorder recorder = new ReplyRecorder();
        try {
            command().run(server, new RecordingSource(ess, server.getConsoleSender(), recorder), "mail",
                    new String[] {"clearall"});
            TestTeardown.settleAsyncWork(server);
            TestTeardown.awaitState(server, "the clearall sweep to empty the healthy mailbox", () -> healthy
                    .getMailMessages().isEmpty());

            assertFalse(refused.getMailMessages().isEmpty(),
                    "the fixture did not keep the refused mailbox, so the sweep below proves nothing");
            assertTrue(recorder.recorded("mailFanOutRefused"),
                    "the sweep refused one mailbox and the sender was not told how many: the operator is the only"
                            + " reader of that count. Reported: " + recorder.keys());
            assertFalse(recorder.recorded("mailClearedAll"),
                    "the run announced \"Mail cleared for all players!\" while one mailbox's file had refused the"
                            + " write and still held its mail: the operator is the only reader of that sentence and"
                            + " the player finds the mail again after a restart. Reported: " + recorder.keys());
        } finally {
            refusedFile.setWritable(true);
        }
    }

    @Test
    public void aClearAllThatWroteEveryMailboxSaysSoInTheWordsItAlwaysDid() throws Exception {
        final User healthy = userWithMail("mailFanOutClean");
        EssenceConfiguration.flushPendingWrites();

        final ReplyRecorder recorder = new ReplyRecorder();
        command().run(server, new RecordingSource(ess, server.getConsoleSender(), recorder), "mail",
                new String[] {"clearall"});
        TestTeardown.settleAsyncWork(server);
        TestTeardown.awaitState(server, "the clearall sweep to empty the mailbox", () -> healthy.getMailMessages()
                .isEmpty());

        assertTrue(recorder.recorded("mailClearedAll"),
                "a clearall where every mailbox was written no longer says \"Mail cleared for all players!\": the"
                        + " clean case has to read exactly as it did. Reported: " + recorder.keys());
    }

    @Test
    public void aSendAllOneFileRefusedIsNotAnnouncedAsSent() throws Exception {
        final User healthy = userWithMail("mailSendAllHealthy");
        final User refused = userWithMail("mailSendAllRefused");
        final File refusedFile = userFile(refused);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(refusedFile.setWritable(false),
                "the file under test could not be made unwritable, so the sweep would go through: " + refusedFile);

        final ReplyRecorder recorder = new ReplyRecorder();
        try {
            command().run(server, new RecordingSource(ess, server.getConsoleSender(), recorder), "mail",
                    new String[] {"sendall", "a message for everyone"});
            TestTeardown.settleAsyncWork(server);
            TestTeardown.awaitState(server, "the sendall sweep to write the healthy mailbox", () -> healthy
                    .getMailMessages().size() > 1);

            assertTrue(recorder.recorded("mailFanOutRefused"),
                    "the sendall sweep refused one mailbox and the sender was not told how many: the operator is the"
                            + " only reader of that count. Reported: " + recorder.keys());
            assertFalse(recorder.recorded("mailSent"),
                    "the run announced \"Mail sent\" while one mailbox's file had refused the write: the operator was"
                            + " told every player had the mail. Reported: " + recorder.keys());
        } finally {
            refusedFile.setWritable(true);
        }
    }

    private static Commandmail command() {
        final Commandmail command = new Commandmail();
        command.setEssence(ess);
        return command;
    }

    private static User userWithMail(final String name) {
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

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** The translation keys a run sent, in order, taken where every sender passes through. */
    private static final class ReplyRecorder {
        private final List<String> keys = Collections.synchronizedList(new ArrayList<String>());

        void record(final String key) {
            this.keys.add(key);
        }

        List<String> keys() {
            synchronized (this.keys) {
                return new ArrayList<>(this.keys);
            }
        }

        boolean recorded(final String key) {
            return keys().contains(key);
        }
    }

    private static final class RecordingSource extends CommandSource {
        private final ReplyRecorder recorder;

        RecordingSource(final Essence ess, final CommandSender sender, final ReplyRecorder recorder) {
            super(ess, sender);
            this.recorder = recorder;
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.recorder.record(tlKey);
            super.sendTl(tlKey, args);
        }
    }
}
