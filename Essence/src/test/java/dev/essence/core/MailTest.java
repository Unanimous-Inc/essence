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

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.commands.Commandmail;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins when mail stops counting and when {@code /mail read} lets it go.
 *
 * <p>The counters in {@link UserData} filter expired messages out instead of deleting them, so the stored list
 * keeps growing until someone reads it. That split is what these tests hold down: an expired message is invisible
 * to both counters but is still on disk, and only {@code /mail read} prunes it.</p>
 *
 * <p>The plugin is loaded once for the whole class, as in {@link StorageTest}, because a per-test MockBukkit load
 * costs more memory than the CI worker has.</p>
 */
public class MailTest {
    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
    }

    private static MailMessage mail(final boolean read, final long expireAt) {
        return new MailMessage(read, false, "Sender", UUID.randomUUID(), 1_600_000_000_000L, expireAt, "body");
    }

    /**
     * A user holding exactly these messages, in this order, already written to disk.
     */
    private static User userWithMail(final String name, final MailMessage... messages) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        awaitJoinSettled(user);
        user.cleanup();
        user.setMailList(new ArrayList<>(Arrays.asList(messages)));
        return user;
    }

    /**
     * The join flow ends a paused save transaction on an asynchronous scheduler thread. Mutating the record before
     * that lands would be swallowed by the transaction, so wait until the written file has stopped changing.
     */
    private static void awaitJoinSettled(final User user) {
        final File file = userFile(user);
        final long deadline = System.currentTimeMillis() + 5000L;
        String last = null;
        long stableSince = 0L;
        while (System.currentTimeMillis() < deadline) {
            // The join flow finishes its save on the primary thread, so the record only appears once the
            // scheduler has run that task: tick here exactly as a running server would.
            server.getScheduler().performTicks(1L);
            final String current = readFile(file);
            final boolean idle = server.getScheduler().getNumberOfQueuedAsyncTasks() == 0
                    && server.getScheduler().getActiveWorkers().isEmpty();
            if (idle && current != null && current.equals(last)) {
                if (stableSince == 0L) {
                    stableSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stableSince >= 100L) {
                    return;
                }
            } else {
                stableSince = 0L;
            }
            last = current;
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the join flow to settle");
            }
        }
        fail("the user record never settled on disk: " + file);
    }

    private static User reloadFromDisk(final User user) {
        final PlayerMock base = (PlayerMock) user.getBase();
        user.cleanup();
        ess.getUsers().invalidate(base.getUniqueId());
        return ess.getUser(base);
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static String readFile(final File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    @Test
    public void expiredMailCountsInNeitherTotalNorUnread() {
        final long now = System.currentTimeMillis();
        final User user = userWithMail("expiredCountPlayer",
                mail(false, now - 60_000L),
                mail(false, now + 3_600_000L));

        assertEquals(1, user.getMailAmount(), "an expired message must not count towards the total");
        assertEquals(1, user.getUnreadMailAmount(), "an expired unread message must not count as unread");
        assertEquals(2, user.getMailMessages().size(), "the expired message is still stored, only its count is hidden");
    }

    /**
     * {@link MailMessage#isExpired()} compares with {@code >=}, so a message whose expiry is the instant it is
     * checked is already gone. Without a clock seam the test cannot isolate the exact millisecond equality, so what
     * it pins is the observable form: the expiry sampled now is already expired, and an expiry a minute out is not.
     * A strict {@code >} implementation fails this whenever the check lands in the same millisecond as the sample.
     */
    @Test
    public void anExpiryAtTheCurrentInstantIsAlreadyExpired() {
        final long now = System.currentTimeMillis();
        final MailMessage boundary = mail(false, now);

        assertTrue(boundary.isExpired(), "an expiry equal to the current instant counts as expired");
        assertFalse(mail(false, now + 60_000L).isExpired(), "an expiry in the future does not");

        final User user = userWithMail("boundaryPlayer", boundary, mail(false, now + 60_000L));

        assertEquals(1, user.getMailAmount(), "only the message that has not expired counts towards the total");
        assertEquals(1, user.getUnreadMailAmount(), "only the message that has not expired counts as unread");
    }

    @Test
    public void anExpiryOfZeroNeverExpires() {
        final MailMessage permanent = mail(false, 0L);

        assertFalse(permanent.isExpired(), "a zero expiry is the sentinel for mail that never expires");

        final User user = userWithMail("permanentPlayer", permanent);

        assertEquals(1, user.getMailAmount(), "permanent mail counts towards the total");
        assertEquals(1, user.getUnreadMailAmount(), "permanent mail counts as unread");
    }

    @Test
    public void readMailIsNotUnreadButStillCounts() {
        final long now = System.currentTimeMillis();
        final User user = userWithMail("readPlayer", mail(true, now + 3_600_000L));

        assertEquals(1, user.getMailAmount(), "a read message still counts towards the total");
        assertEquals(0, user.getUnreadMailAmount(), "a read message must not count as unread");
    }

    @Test
    public void readingMailDropsExpiredEntriesFromStorage() throws Exception {
        final long now = System.currentTimeMillis();
        User user = userWithMail("readDropPlayer", mail(false, now - 60_000L), mail(false, now + 3_600_000L));

        final Commandmail command = new Commandmail();
        command.setEssence(ess);
        command.run(server, user, "mail", new String[] {"read"});

        final List<MailMessage> remaining = user.getMailMessages();
        assertEquals(1, remaining.size(), "/mail read must drop the expired message instead of leaving it stored");
        assertTrue(remaining.get(0).isRead(), "the message that was shown must be stored as read");
        assertEquals(0, user.getUnreadMailAmount(), "nothing is left unread once the live message was shown");

        user = reloadFromDisk(user);

        final List<MailMessage> reloaded = user.getMailMessages();
        assertEquals(1, reloaded.size(), "the drop must survive the write to disk, not just the in-memory list");
        assertTrue(reloaded.get(0).isRead(), "the read flag must survive the write to disk");
        assertEquals(1, user.getMailAmount(), "only the surviving message counts towards the total");
        assertEquals(0, user.getUnreadMailAmount(), "the surviving message was read");
    }
}
