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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /essence cleanup <days>} guards the day count with {@code NumberUtil.isInt}, which accepts a leading minus, so
 * {@code /essence cleanup -5} ran with a negative millisecond threshold: every dormant account holding no money and no
 * homes passed the filter and was erased, though the admin typed a number the command cannot mean.
 *
 * <p>A day count that is not a day count is refused with the usage line the command already prints for an argument it
 * cannot read, and the sweep does not start.</p>
 */
public class CleanupNegativeDaysTest {

    private static final long DAY = 24L * 60L * 60L * 1000L;
    private static final long INACTIVE_FOR = 40L * DAY;

    private static ServerMock server;
    private static Essence ess;
    private static CleanupCommand cleanup;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("cleanupNegativeDaysWorld");
        cleanup = new CleanupCommand();
        attachEssence();
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static void attachEssence() {
        try {
            final Field field = EssenceTreeNode.class.getDeclaredField("ess");
            field.setAccessible(true);
            field.set(cleanup, ess);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("EssenceTreeNode no longer holds its essence in an 'ess' field, so the cleanup "
                    + "sub-command cannot be driven from a test", ex);
        }
    }

    /** A player with nothing to lose who has not been seen for longer than any day scale offered. */
    private static UUID retiredPlayerWithNothing(final String name) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        final UUID id = player.getUniqueId();
        player.disconnect();
        TestTeardown.settleAsyncWork(server);

        final User user = loadUser(id);
        assertNotNull(user, "the fixture's user record for " + name + " is gone before the cleanup ran");
        user.setLastLogout(System.currentTimeMillis() - INACTIVE_FOR);
        TestTeardown.settleAsyncWork(server);
        return id;
    }

    private static User loadUser(final UUID id) {
        final User user = ess.getUser(id);
        return user != null ? user : ess.getUser(server.getOfflinePlayer(id));
    }

    @Test
    public void aNegativeDayCountErasesNothing() throws Exception {
        final UUID id = retiredPlayerWithNothing("cleanupNegativeDays");
        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());

        cleanup.run(sender, "essence", new String[] {"-5"});
        TestTeardown.settleAsyncWork(server);

        assertTrue(ess.getUsers().getAllUserUUIDs().contains(id),
                "the admin typed -5 days and the command ran with a negative millisecond threshold, so the record of "
                        + "a dormant account with nothing to lose was erased: /essence cleanup -5 is a day count the "
                        + "command cannot mean and nothing was to be deleted");
        assertFalse(sender.keys.contains("cleaning"),
                "the sender was told 'cleaning' for a day count that is not a day count, so a refused run still reads "
                        + "as a run in progress: they were told " + sender.keys);
    }

    /** A sender that keeps the keys it was told rather than the rendered text. */
    private static final class RecordingSource extends CommandSource {

        private final List<String> keys = new ArrayList<>();

        private RecordingSource(final Essence ess, final CommandSender base) {
            super(ess, base);
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.keys.add(tlKey);
        }

        @Override
        public void sendMessage(final String message) {
            this.keys.add(message);
        }
    }
}
