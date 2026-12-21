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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@code /eco take} and {@code /eco give} move a balance once per matched account, and the move is a write to that
 * account's user file. A file the disk refuses raised out of {@code User#setMoney} as a bare
 * {@code IllegalStateException}, and nothing in the selector caught it: the run ended there, the dispatcher answered
 * "An internal error occurred", the sender was told nothing about which account was skipped, and every account after
 * the refused one in a {@code **} run was never moved — so a bulk adjustment stopped halfway through with no list of
 * what it had already charged.
 *
 * <p>The store already puts the balance back when it refuses the write, so the account is where it was and only the
 * answer is missing. Each case stands a directory where one player's user file goes and watches the account after it.</p>
 */
public class EcoBalanceRefusalTest {

    private static final BigDecimal START = new BigDecimal("100");
    private static final BigDecimal MOVE = new BigDecimal("10");

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("ecoRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aRefusedTakeLeavesThatAccountAndTheRestOfTheRunAlone() throws Throwable {
        final PlayerMock refusedPlayer = server.addPlayer("ecoTakeRefused");
        final PlayerMock nextPlayer = server.addPlayer("ecoTakeNext");
        final User refusedUser = ess.getUser(refusedPlayer);
        final User nextUser = ess.getUser(nextPlayer);
        TestTeardown.awaitSettled(server, "the join flows to finish");
        refusedUser.setMoney(START);
        nextUser.setMoney(START);
        EssenceConfiguration.flushPendingWrites();
        assertEquals(0, refusedUser.getMoney().compareTo(START), "the fixture's balance never reached the store");

        final File file = userFile(refusedUser);
        replaceWithDirectory(file);
        try {
            try {
                final Commandeco command = new Commandeco();
                command.setEssence(ess);
                command.run(server, new CommandSource(ess, server.getConsoleSender()), "eco",
                        new String[]{"take", "**", MOVE.toPlainString()});
            } catch (final IllegalStateException bare) {
                fail("a take whose balance write the file refused was raised as a bare "
                        + bare.getClass().getName() + ", so /eco answered 'An internal error occurred' instead of naming "
                        + "the account it skipped, and every account after it in the selector was never charged. It said: "
                        + bare.getMessage());
            }
        } finally {
            restoreFile(file);
        }

        assertEquals(0, refusedUser.getMoney().compareTo(START),
                "the account whose write was refused reads " + refusedUser.getMoney() + " instead of " + START
                        + ": the store serves a deduction its file never took");
        assertEquals(0, nextUser.getMoney().compareTo(START.subtract(MOVE)),
                "the account after the refused one reads " + nextUser.getMoney() + " instead of "
                        + START.subtract(MOVE) + ": one refused file ended the whole run, so the selector stopped "
                        + "charging what it was asked to charge");
    }

    @Test
    public void aRefusedGiveLeavesThatAccountAndTheRestOfTheRunAlone() throws Throwable {
        final PlayerMock refusedPlayer = server.addPlayer("ecoGiveRefused");
        final PlayerMock nextPlayer = server.addPlayer("ecoGiveNext");
        final User refusedUser = ess.getUser(refusedPlayer);
        final User nextUser = ess.getUser(nextPlayer);
        TestTeardown.awaitSettled(server, "the join flows to finish");
        refusedUser.setMoney(START);
        nextUser.setMoney(START);
        EssenceConfiguration.flushPendingWrites();
        assertEquals(0, refusedUser.getMoney().compareTo(START), "the fixture's balance never reached the store");

        final File file = userFile(refusedUser);
        replaceWithDirectory(file);
        try {
            try {
                final Commandeco command = new Commandeco();
                command.setEssence(ess);
                command.run(server, new CommandSource(ess, server.getConsoleSender()), "eco",
                        new String[]{"give", "**", MOVE.toPlainString()});
            } catch (final IllegalStateException bare) {
                fail("a give whose balance write the file refused was raised as a bare "
                        + bare.getClass().getName() + ", so /eco answered 'An internal error occurred' instead of naming "
                        + "the account it skipped, and every account after it in the selector was never paid. It said: "
                        + bare.getMessage());
            }
        } finally {
            restoreFile(file);
        }

        assertEquals(0, refusedUser.getMoney().compareTo(START),
                "the account whose write was refused reads " + refusedUser.getMoney() + " instead of " + START
                        + ": the store serves a credit its file never took");
        assertEquals(0, nextUser.getMoney().compareTo(START.add(MOVE)),
                "the account after the refused one reads " + nextUser.getMoney() + " instead of "
                        + START.add(MOVE) + ": one refused file ended the whole run, so the selector stopped paying "
                        + "what it was asked to pay");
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
