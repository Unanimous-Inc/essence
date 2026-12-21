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

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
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
 * {@code /bounty} places the pool first and takes the money second — deliberately, so a {@code bounties.yml} the disk
 * refuses cannot leave the sender short. The debit that follows is a second write to a different file, and it was
 * unguarded: a sender whose user file refuses that write had the bounty posted **and kept their money**, so a killer
 * is paid out of a pool nobody funded and the economy mints it.
 *
 * <p>The gap is the point: the balance is read for an affordability check, the pool write lands, and only then is the
 * debit computed from a fresh read — so the reversal has to happen after the debit refuses, not before it. The disk is
 * refused by standing a directory where the sender's user file goes; {@code bounties.yml} still takes the pool, which
 * is what lets the case prove the pool was posted and not taken back.</p>
 */
public class BountyPoolFundingRefusalTest {

    private static final BigDecimal BALANCE = new BigDecimal("1000");
    private static final BigDecimal BOUNTY = new BigDecimal("500");
    private static final String TARGET = "bountyPoolTarget";
    private static final String RESTORE_TARGET = "bountyPoolRestoreTarget";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("bountyFundingWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPoolTheSendersFileRefusesToFundIsNotPosted() throws Throwable {
        final PlayerMock senderPlayer = server.addPlayer("bountyPoolSender");
        final PlayerMock targetPlayer = server.addPlayer(TARGET);
        final User senderUser = ess.getUser(senderPlayer);
        ess.getUser(targetPlayer);
        TestTeardown.awaitSettled(server, "the join flows to finish");
        senderUser.setMoney(BALANCE);
        EssenceConfiguration.flushPendingWrites();
        assertEquals(0, ess.getBounties().get(TARGET).compareTo(BigDecimal.ZERO),
                "the fixture's target already carries a pool, so this case could not tell the two apart");

        final File file = userFile(senderUser);
        replaceWithDirectory(file);
        try {
            try {
                final Commandbounty command = new Commandbounty();
                command.setEssence(ess);
                command.run(server, senderUser, "bounty", new String[]{TARGET, BOUNTY.toPlainString()});
                fail("a bounty whose funding write the file refused was neither refused nor answered, so nothing said "
                        + "the pool was posted on money that never left the sender");
            } catch (final IllegalStateException bare) {
                fail("a bounty whose funding write the file refused was raised as a bare "
                        + bare.getClass().getName() + ", so the dispatcher answers 'An internal error occurred' and the "
                        + "pool on " + TARGET + " stays posted with nobody's money behind it — the killer is paid out of "
                        + "an economy that minted it. It said: " + bare.getMessage());
            } catch (final TranslatableException answered) {
                assertEquals("errorWithMessage", answered.getTlKey(),
                        "the sender was answered with a key that renders no refusal: " + answered.getTlKey());
            }
        } finally {
            restoreFile(file);
        }

        assertEquals(0, ess.getBounties().get(TARGET).compareTo(BigDecimal.ZERO),
                "the pool on " + TARGET + " is still posted at " + ess.getBounties().get(TARGET)
                        + " although the sender's balance never left " + BALANCE + ", so a killer is paid out of money "
                        + "nobody put in");
        assertEquals(0, senderUser.getMoney().compareTo(BALANCE),
                "the store is serving a debit the sender's file refused: the balance is gone in memory and back at the "
                        + "next start");
    }

    @Test
    public void aPoolThatWasAlreadyThereIsRestoredNotDropped() throws Throwable {
        final PlayerMock senderPlayer = server.addPlayer("bountyPoolRestoreSender");
        final User senderUser = ess.getUser(senderPlayer);
        ess.getUser(server.addPlayer(RESTORE_TARGET));
        TestTeardown.awaitSettled(server, "the join flow to finish");
        senderUser.setMoney(BALANCE);
        ess.getBounties().add(RESTORE_TARGET, new BigDecimal("5"));
        EssenceConfiguration.flushPendingWrites();
        assertEquals(0, ess.getBounties().get(RESTORE_TARGET).compareTo(new BigDecimal("5")),
                "the fixture's existing pool never reached the store, so this case proves nothing");

        final File file = userFile(senderUser);
        replaceWithDirectory(file);
        try {
            try {
                final Commandbounty command = new Commandbounty();
                command.setEssence(ess);
                command.run(server, senderUser, "bounty", new String[]{RESTORE_TARGET, BOUNTY.toPlainString()});
                fail("a bounty whose funding write the file refused was neither refused nor answered");
            } catch (final IllegalStateException bare) {
                fail("a bounty whose funding write the file refused was raised as a bare "
                        + bare.getClass().getName() + ": " + bare.getMessage());
            } catch (final TranslatableException answered) {
                assertEquals("errorWithMessage", answered.getTlKey(),
                        "the sender was answered with a key that renders no refusal: " + answered.getTlKey());
            }
        } finally {
            restoreFile(file);
        }

        assertEquals(0, ess.getBounties().get(RESTORE_TARGET).compareTo(new BigDecimal("5")),
                "the 5 that was on " + RESTORE_TARGET + " before this attempt is not what the pool holds now (it holds "
                        + ess.getBounties().get(RESTORE_TARGET) + "): taking the attempt back must put back what was "
                        + "there, not the attempt's own amount and not nothing");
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
