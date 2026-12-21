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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what each money door answers on a server whose economy is switched off with {@code disable-eco}.
 *
 * <p>The switch used to be honoured only by the readers that knew to ask it: {@code User#setMoneyRefusal} returns
 * {@code null} - the success answer - for a write it never made, so {@code /eco set Zed 100} answered the {@code $0}
 * the disabled read returns, {@code /eco give} reported no error at all, and a buy sign took its price and moved
 * nothing. One case per door, because a case that walks them together passes on the first refusal while the rest stay
 * silent: the four {@code /eco} subcommands, {@code /pay}, and the {@code Trade} charge and payout a buy or sell sign
 * calls, each answering the one sentence the refusal carries.</p>
 *
 * <p>A message is not the whole case: the door could say the right thing and still have written first, so
 * {@code aRefusedPayLeavesBothBalancesUntouched} reads both balances back with the economy switched on again, where
 * the numbers are real rather than the zero every disabled read returns.</p>
 */
public class EconomyDisabledRefusalTest {

    /** The sentence {@code ecoMoneyDisabled} carries, quoted so the case never derives its own expectation. */
    private static final String SENTENCE = "The economy is disabled on this server, so no balance was changed.";

    private static ServerMock server;
    private static Essence ess;
    private static Settings settings;
    private static File configFile;
    private static String originalConfig;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        settings = (Settings) ess.getSettings();
        configFile = settings.getConfigFile();
        assertTrue(configFile.exists(), "the file Settings reads disable-eco from does not exist: " + configFile);
        originalConfig = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreEconomy() throws Exception {
        resetEconomy();
        for (final PlayerMock online : server.getOnlinePlayers()) {
            online.disconnect();
        }
        EssenceConfiguration.flushPendingWrites();
    }

    @Test
    public void ecoGiveRefuses() throws Exception {
        server.addPlayer("ecoOffGive");
        disableEconomy();

        ecoRefusal("'/eco give ecoOffGive 100'", "give", "ecoOffGive", "100");
    }

    @Test
    public void ecoTakeRefuses() throws Exception {
        server.addPlayer("ecoOffTake");
        disableEconomy();

        ecoRefusal("'/eco take ecoOffTake 5'", "take", "ecoOffTake", "5");
    }

    @Test
    public void ecoSetRefuses() throws Exception {
        server.addPlayer("ecoOffSet");
        disableEconomy();

        ecoRefusal("'/eco set ecoOffSet 100'", "set", "ecoOffSet", "100");
    }

    @Test
    public void ecoResetRefuses() throws Exception {
        server.addPlayer("ecoOffReset");
        disableEconomy();

        ecoRefusal("'/eco reset ecoOffReset'", "reset", "ecoOffReset");
    }

    @Test
    public void payRefuses() throws Exception {
        final PlayerMock payer = server.addPlayer("ecoOffPayer");
        server.addPlayer("ecoOffPaid");
        final User payerUser = ess.getUser(payer);
        payerUser.setMoney(new BigDecimal("100"));
        disableEconomy();

        final Commandpay payCommand = new Commandpay();
        payCommand.setEssence(ess);
        final TranslatableException refusal = assertThrows(TranslatableException.class,
                () -> payCommand.run(server, payerUser, "pay", new String[]{"ecoOffPaid", "25"}),
                "'/pay' on a server with 'disable-eco' set ran to the end and answered nothing: the sender believes the "
                        + "payment was made");
        assertTrue(refusal.getMessage().contains(SENTENCE),
                "'/pay' refused with '" + refusal.getMessage() + "' instead of the sentence the other money doors "
                        + "answer, so one switch explains itself in two different ways");
    }

    @Test
    public void aRefusedPayLeavesBothBalancesUntouched() throws Exception {
        final PlayerMock payer = server.addPlayer("ecoOffPayerKeep");
        final PlayerMock paid = server.addPlayer("ecoOffPaidKeep");
        final User payerUser = ess.getUser(payer);
        final User paidUser = ess.getUser(paid);
        payerUser.setMoney(new BigDecimal("100"));
        EssenceConfiguration.flushPendingWrites();
        disableEconomy();

        final Commandpay payCommand = new Commandpay();
        payCommand.setEssence(ess);
        assertThrows(TranslatableException.class,
                () -> payCommand.run(server, payerUser, "pay", new String[]{"ecoOffPaidKeep", "25"}),
                "'/pay' on a server with 'disable-eco' set ran to the end, so this case cannot show what the refusal "
                        + "left behind");

        resetEconomy();
        assertEquals(0, new BigDecimal("100").compareTo(payerUser.getMoney()),
                "the payer's balance is " + payerUser.getMoney() + " after a refused '/pay' on a server with "
                        + "'disable-eco' set: the refusal was answered after the debit, which is the half a message "
                        + "alone would never catch");
        assertEquals(0, BigDecimal.ZERO.compareTo(paidUser.getMoney()),
                "the receiver's balance is " + paidUser.getMoney() + " after a refused '/pay': money moved that the "
                        + "refusal said it had not");
    }

    @Test
    public void aSignChargeRefuses() throws Exception {
        final PlayerMock buyer = server.addPlayer("ecoOffBuyer");
        final User buyerUser = ess.getUser(buyer);
        buyerUser.setMoney(new BigDecimal("100"));
        disableEconomy();

        final CompletableFuture<Boolean> charged = new CompletableFuture<>();
        new Trade(new BigDecimal("5"), ess).charge(buyerUser, charged);
        final ExecutionException refusal = assertThrows(ExecutionException.class, charged::get,
                "a buy or sell sign's charge completed successfully with 'disable-eco' set: the sign took its price in "
                        + "the customer's mind and the ledger never moved");
        assertTrue(refusal.getCause().getMessage().contains(SENTENCE),
                "the sign's charge refused with '" + refusal.getCause().getMessage() + "' instead of the sentence the "
                        + "money commands answer");
    }

    @Test
    public void aTradePayoutRefuses() throws Exception {
        final PlayerMock receiver = server.addPlayer("ecoOffReceiver");
        final User receiverUser = ess.getUser(receiver);

        disableEconomy();
        assertFalse(new Trade(new BigDecimal("5"), ess).pay(receiverUser),
                "a trade's payout reported success with 'disable-eco' set, so the receiver is told the money arrived "
                        + "while nothing was written");

        resetEconomy();
        assertEquals(0, BigDecimal.ZERO.compareTo(receiverUser.getMoney()),
                "the receiver's balance moved through a payout the economy was too disabled to make");
    }

    /**
     * Drives one {@code /eco} subcommand the way the dispatcher does and pins the refusal it answers.
     *
     * <p>Called by the console sender rather than through {@code server.dispatchCommand}, because the mock's
     * dispatcher drops whatever a command throws before it reaches the sender: the four subcommands share one entry
     * point, and that entry point is what this asks.</p>
     *
     * @param invocation how the case names the command it drove, quoted in every failure message
     * @param args the subcommand and its operands
     * @return the refusal the command answered with
     * @throws Exception when the fixture's own reload fails
     */
    private static TranslatableException ecoRefusal(final String invocation, final String... args) throws Exception {
        final Commandeco eco = new Commandeco();
        eco.setEssence(ess);
        final CommandSource source = new CommandSource(ess, server.getConsoleSender());
        final TranslatableException refusal = assertThrows(TranslatableException.class,
                () -> eco.run(server, source, "eco", args),
                invocation + " with 'disable-eco' set ran to the end and answered nothing: the sender reads a balance "
                        + "that looks settled and the ledger never moved");
        assertTrue(refusal.getMessage().contains(SENTENCE),
                invocation + " refused with '" + refusal.getMessage() + "' instead of the sentence the other money "
                        + "doors answer, so one switch explains itself in two different ways");
        return refusal;
    }

    private static void disableEconomy() throws Exception {
        writeEconomyDisabled(true);
        assertTrue(ess.getSettings().isEcoDisabled(),
                "the fixture did not switch the economy off, so this case proves nothing");
    }

    private static void resetEconomy() throws Exception {
        writeEconomyDisabled(false);
        Files.write(configFile.toPath(), originalConfig.getBytes(StandardCharsets.UTF_8));
        EssenceConfiguration.flushPendingWrites();
        settings.reloadConfig();
    }

    private static void writeEconomyDisabled(final boolean disabled) throws Exception {
        settings.getConfig().setProperty("disable-eco", disabled);
        settings.getConfig().writeNow();
        settings.reloadConfig();
    }
}
