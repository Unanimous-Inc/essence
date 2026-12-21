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
package dev.essence.core.trade;

import dev.essence.core.ChargeException;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.Trade;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@code Trade#charge(user, future)} answers every refusal it knows about through its future — an unaffordable fee,
 * missing items, missing experience — so the caller reads one shape. The fee itself is a write to the payer's user
 * file, and {@code takeMoney} let the store's own {@code IllegalStateException} out of a method that promises to answer
 * through the future: the caller's {@code future.get()} was never reached, the refusal arrived as an unchecked throw,
 * and the command that asked for the charge answered "An internal error occurred" instead of naming the fee it could
 * not take.
 *
 * <p>The store puts the balance back when its file refuses the write, so nothing is lost here — the answer is what is
 * missing, and the future is where this class says answers live.</p>
 */
public class TradeChargeRefusalTest {

    private static final BigDecimal BALANCE = new BigDecimal("1000");
    private static final BigDecimal FEE = new BigDecimal("100");

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("tradeChargeWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aChargeWhoseFeeTheFileRefusedIsAnsweredThroughTheFuture() throws Throwable {
        final PlayerMock payer = server.addPlayer("tradeChargeRefused");
        final User payerUser = ess.getUser(payer);
        TestTeardown.awaitSettled(server, "the join flow to finish");
        payerUser.setMoney(BALANCE);
        EssenceConfiguration.flushPendingWrites();
        assertEquals(0, payerUser.getMoney().compareTo(BALANCE), "the fixture's balance never reached the store");

        final File file = userFile(payerUser);
        replaceWithDirectory(file);
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        try {
            try {
                new Trade(FEE, ess).charge(payerUser, future);
            } catch (final IllegalStateException bare) {
                fail("a charge whose fee write the file refused was raised as a bare " + bare.getClass().getName()
                        + " out of Trade#charge, which answers every other refusal through the future it was given, so "
                        + "the caller never reaches its own future.get() and the command answers 'An internal error "
                        + "occurred'. It said: " + bare.getMessage());
            }
        } finally {
            restoreFile(file);
        }

        assertTrue(future.isCompletedExceptionally(),
                "the future was never completed after a refused fee, so a caller waiting on it waits forever or reads a "
                        + "charge that did not happen as one that did");
        try {
            future.get();
            fail("the refused fee completed the future normally, so the caller reads a charge that never landed as a "
                    + "charge that did");
        } catch (final ExecutionException answered) {
            assertTrue(answered.getCause() instanceof ChargeException,
                    "the refusal reached the caller as " + answered.getCause().getClass().getName()
                            + " rather than a ChargeException, which is the shape every other refusal from this method "
                            + "arrives in: " + answered.getCause().getMessage());
        }
        assertEquals(0, payerUser.getMoney().compareTo(BALANCE),
                "the payer reads " + payerUser.getMoney() + " after a fee their file refused: the store serves a "
                        + "deduction it never wrote, and it is gone at the next start");
    }

    @Test
    public void aChargeThatLandsTakesTheFee() throws Throwable {
        final PlayerMock payer = server.addPlayer("tradeChargeTaken");
        final User payerUser = ess.getUser(payer);
        TestTeardown.awaitSettled(server, "the join flow to finish");
        payerUser.setMoney(BALANCE);
        EssenceConfiguration.flushPendingWrites();

        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        new Trade(FEE, ess).charge(payerUser, future);

        assertTrue(!future.isCompletedExceptionally(),
                "the control case charges 100 from 1000 with a writable file, and the future completed exceptionally, "
                        + "so the refusal case above would be answering the wrong question");
        assertEquals(0, payerUser.getMoney().compareTo(BALANCE.subtract(FEE)),
                "the control case is left with " + payerUser.getMoney() + " instead of " + BALANCE.subtract(FEE));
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
