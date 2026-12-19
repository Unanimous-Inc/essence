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
import dev.essence.legacy.api.TranslatableException;
import dev.essence.core.commands.EssenceTreeNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /cleanup <days> [money] [homes]} removes an inactive account only when it holds no more than the money
 * threshold, so the threshold is the filter that decides whose data goes. The argument reached the parser through
 * {@code replaceAll("[^0-9.]", "")}, which strips a sign like any other decoration: {@code /cleanup 30 -50} ran with a
 * threshold of 50 and deleted every inactive account holding up to 50, and the run answered "cleaning" and "cleaned"
 * without ever naming the filter it had used. The tab completion offers {@code -1} for that argument, so the typo is
 * one the command invites. These cases read who is still on disk after the run.
 */
public class CleanupMoneyThresholdTest {

    private static final long DAY = 24L * 60L * 60L * 1000L;
    private static final long INACTIVE_FOR = 40L * DAY;
    private static final BigDecimal HOLDS = new BigDecimal("40");

    private static ServerMock server;
    private static Essence ess;
    private static CleanupCommand cleanup;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("cleanupWorld");
        cleanup = new CleanupCommand();
        attachEssence();
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * {@code /essence}'s sub-commands take their essence through a protected setter on the tree node, so a test in this
     * package reaches the field the wiring sets.
     */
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

    /** A player who joined once, holds the given balance, and has not been seen for longer than the day threshold. */
    private static UUID retiredPlayerHolding(final String name, final BigDecimal money) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        final UUID id = player.getUniqueId();
        ess.getUser(player).setMoney(money);
        player.disconnect();
        TestTeardown.settleAsyncWork(server);

        final User user = loadUser(id);
        assertNotNull(user, "the fixture's user record for " + name + " is gone before the cleanup ran");
        user.setLastLogout(System.currentTimeMillis() - INACTIVE_FOR);
        user.setMoney(money);
        TestTeardown.settleAsyncWork(server);
        return id;
    }

    private static User loadUser(final UUID id) {
        final User user = ess.getUser(id);
        return user != null ? user : ess.getUser(server.getOfflinePlayer(id));
    }

    private static void clean(final String... args) throws Exception {
        cleanup.run(new CommandSource(ess, server.getConsoleSender()), "essence", args);
        TestTeardown.settleAsyncWork(server);
    }

    @Test
    public void aNegativeThresholdKeepsTheAccountsItSaysItKeeps() throws Exception {
        final UUID id = retiredPlayerHolding("cleanupNegative", HOLDS);

        clean("30", "-50");

        assertTrue(ess.getUsers().getAllUserUUIDs().contains(id),
                "the admin typed -50 as the money a player may hold before they are cleaned, so a player holding "
                        + HOLDS + " was to be kept: the threshold reached the run as 50 and took the record with it");
    }

    @Test
    public void anArgumentThatIsNotANumberIsRefusedBeforeTheRunIsAnnounced() throws Exception {
        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());

        String refusal = "none";
        try {
            cleanup.run(sender, "essence", new String[]{"30", "50x"});
        } catch (final TranslatableException refused) {
            refusal = refused.getTlKey();
        }

        assertEquals("invalidNumber", refusal,
                "the sender typed 50x as the money threshold and the run was not refused: the sweep went ahead with "
                        + "the digits the argument happened to contain, and the sender was told " + sender.keys);
        assertFalse(sender.keys.contains("cleaning"),
                "the sender was told 'cleaning' before the threshold was read, so a refused run still looks like a run "
                        + "in progress in their chat: they were told " + sender.keys);
    }

    /** The control: at a threshold this account exceeds, the same run does remove it. */
    @Test
    public void aThresholdTheAccountExceedsRemovesIt() throws Exception {
        final UUID id = retiredPlayerHolding("cleanupWithin", HOLDS);

        clean("30", "50");

        assertFalse(ess.getUsers().getAllUserUUIDs().contains(id),
                "a player holding " + HOLDS + " was not cleaned at a threshold of 50, so this fixture's record is not "
                        + "a cleanup candidate and the case above proves nothing");
    }

    /**
     * A sender that keeps the keys it was told rather than the rendered text, so a case can assert what was said and,
     * as importantly, what was never said.
     */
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
