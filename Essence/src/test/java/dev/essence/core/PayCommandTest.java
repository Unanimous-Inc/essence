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

import dev.essence.core.commands.Commandpay;
import dev.essence.core.commands.InvalidModifierException;
import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.core.commands.PlayerNotFoundException;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code /pay} path: who the command refuses to pay, and that every refusal leaves both balances
 * where they were.
 *
 * <p>{@link EconomyTest} asserts a negative amount by catching any exception and only comparing the message
 * inside the catch block, so it passes whether or not the command throws. The negative case here states the
 * exception and the unchanged balances outright.</p>
 *
 * <p>{@code Essence.TESTING} denies every node, which is the state the offline and vanish guards are written
 * for: {@code essence.pay.offline} is not held, so the command has to refuse rather than pay into the void.
 * No test here ops a player, so no {@code default: op} node can change the numbers.</p>
 *
 * <p>The plugin is loaded once for the class, as in {@link dev.essence.core.commands.CommandWeatherTest},
 * because a per-test MockBukkit load costs more memory than the CI worker has.</p>
 */
public class PayCommandTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // /pay logs a trade with user.getLocation(), and an entity added with no world has a null-world location
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        drainMessages(player);
        return user;
    }

    private static void pay(final User sender, final String... args) throws Exception {
        final Commandpay command = new Commandpay();
        command.setEssence(ess);
        command.run(server, sender, "pay", args);
    }

    private static File userDataFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** The configuration a user writes through, so a case can refuse one of its writes without a file system race. */
    private static EssenceConfiguration configOf(final User user) throws ReflectiveOperationException {
        final Field config = UserData.class.getDeclaredField("config");
        config.setAccessible(true);
        return (EssenceConfiguration) config.get(user);
    }

    private static User reloaded(final User user) {
        final PlayerMock base = (PlayerMock) user.getBase();
        user.cleanup();
        ess.getUsers().invalidate(base.getUniqueId());
        return ess.getUser(base);
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
    }

    /** What the sender was told, drained from its queue: a refusal is answered where the sender reads, not thrown. */
    private static List<String> messages(final User user) {
        final List<String> told = new ArrayList<>();
        final PlayerMock base = (PlayerMock) user.getBase();
        String next = base.nextMessage();
        while (next != null) {
            told.add(next);
            next = base.nextMessage();
        }
        return told;
    }

    @Test
    public void payingYourselfByAtSignKeepsTheBalance() throws Exception {
        final User user = newUser("steve1");
        user.setMoney(new BigDecimal("100"));

        pay(user, "@s", "5");

        assertEquals(0, user.getMoney().compareTo(new BigDecimal("100")),
                "User.payUser debits the sender and then credits the receiver, and here both are the same user, so the "
                        + "debit is added straight back; crediting the receiver before the debit turns this red");
        assertNotNull(((PlayerMock) user.getBase()).nextMessage(), "the sender is still told the money went out");
    }

    @Test
    public void payingYourselfByNameKeepsTheBalance() throws Exception {
        final User user = newUser("steve2");
        user.setMoney(new BigDecimal("100"));

        pay(user, user.getName(), "5");

        assertEquals(0, user.getMoney().compareTo(new BigDecimal("100")),
                "naming yourself resolves through Essence.matchUser instead of the '@s' shortcut and lands on the same "
                        + "debit-then-credit pair, so the balance is unchanged either way");
    }

    @Test
    public void payingAVanishedPlayerIsRefusedWithoutMovingMoney() throws Exception {
        final User sender = newUser("steve3");
        final User receiver = newUser("alex3");
        sender.setMoney(new BigDecimal("100"));
        receiver.setMoney(new BigDecimal("50"));
        receiver.setHidden(true);

        pay(sender, receiver.getName(), "5");

        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")),
                "the receiver is hidden from the sender and essence.pay.offline is not held, so Commandpay returns before "
                        + "payUser debits anything; removing the isHidden half of that guard turns this red");
        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("50")),
                "the hidden receiver is never credited");
        assertNotNull(((PlayerMock) sender.getBase()).nextMessage(), "the sender is told why the payment did not happen");
        assertNull(((PlayerMock) receiver.getBase()).nextMessage(), "the receiver hears nothing about a payment it never got");
    }

    @Test
    public void payingMoreThanYouHaveIsRefused() throws Exception {
        final User sender = newUser("steve4");
        final User receiver = newUser("alex4");
        sender.setMoney(new BigDecimal("10"));

        pay(sender, receiver.getName(), "50");

        final String told = messages(sender).toString();
        assertTrue(told.contains("sufficient funds"),
                "User.payUser raises notEnoughMoney when canAfford fails, before the debit, and Commandpay answers the "
                        + "sender with that refusal; accepting an unaffordable payment, or answering with anything else, "
                        + "turns this red. The sender read: " + told);
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("10")), "the sender keeps the ten");
        assertEquals(0, receiver.getMoney().compareTo(BigDecimal.ZERO), "the receiver is never paid");
    }

    @Test
    public void aNegativeAmountIsRefusedBeforeAnyLookup() throws Exception {
        final User sender = newUser("steve5");
        final User receiver = newUser("alex5");
        sender.setMoney(new BigDecimal("100"));

        assertThrows(TranslatableException.class, () -> pay(sender, receiver.getName(), "-5"),
                "Commandpay rejects any amount containing a minus sign before it parses one, so a negative payment "
                        + "never reaches payUser; removing that check turns this red");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")), "the sender keeps the hundred");
        assertEquals(0, receiver.getMoney().compareTo(BigDecimal.ZERO), "the receiver is not paid");
    }

    /**
     * A payment is two writes, and the second one can be refused. The payer's balance is written first, so a receiver
     * whose file refuses the credit used to leave the amount gone from the payer and never added to the receiver.
     *
     * <p>The refusal is real rather than stubbed: the receiver's own data file is replaced by a directory, so no writer
     * can put bytes at that path, and the payer's file is left alone. Both balances are then read back from the files,
     * not from the objects the command touched, because a balance the store serves and the file does not hold is the
     * defect itself.</p>
     */
    @Test
    public void aPaymentTheReceiversFileRefusesLeavesBothBalancesWhereTheyWere() throws Exception {
        final User sender = newUser("payerRefused");
        final User receiver = newUser("payeeRefused");
        sender.setMoney(new BigDecimal("100"));
        receiver.setMoney(new BigDecimal("50"));

        final File receiverFile = userDataFile(receiver);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!receiverFile.exists() || receiverFile.delete(),
                "the receiver's data file could not be cleared to stand a directory in for it: " + receiverFile);
        assertTrue(receiverFile.mkdirs(), "a directory could not be created where the file was: " + receiverFile);
        try {
            pay(sender, receiver.getName(), "5");
        } finally {
            assertTrue(receiverFile.delete(),
                    "the directory standing in for the receiver's file could not be removed, so the rest of the class "
                            + "would run on a file it cannot write: " + receiverFile);
        }
        EssenceConfiguration.flushPendingWrites();

        final String told = messages(sender).toString();
        assertTrue(told.contains("still yours"),
                "the sender was not told the payment did not complete: an operator whose disk refused the credit has to "
                        + "know the money is theirs. The sender read: " + told);
        final User senderAfterRestart = reloaded(sender);
        final User receiverAfterRestart = reloaded(receiver);
        assertEquals(0, senderAfterRestart.getMoney().compareTo(new BigDecimal("100")),
                "the payer's file holds a debit for a payment the receiver never received, so the money is gone after a "
                        + "restart: a refused credit has to be followed by a credit back to the payer");
        assertEquals(0, receiverAfterRestart.getMoney().compareTo(new BigDecimal("50")),
                "the receiver's balance moved for a credit their file never took");
    }

    @Test
    public void anAmountBelowTheMinimumIsRefused() throws Exception {
        final User sender = newUser("steve6");
        final User receiver = newUser("alex6");
        sender.setMoney(new BigDecimal("100"));

        assertThrows(TranslatableException.class, () -> pay(sender, receiver.getName(), "0.0001"),
                "minimum-pay-amount defaults to 0.001 and Commandpay refuses anything under it before payUser runs; "
                        + "dropping the minimum comparison turns this red");
        assertEquals(0, receiver.getMoney().compareTo(BigDecimal.ZERO), "the receiver is not paid");
    }

    @Test
    public void aSuffixAmountIsReadAsThousands() throws Exception {
        final User sender = newUser("steve7");
        final User receiver = newUser("alex7");
        sender.setMoney(new BigDecimal("5000"));

        pay(sender, receiver.getName(), "1k");

        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("1000")),
                "NumberUtil.parseStringToBDecimal reads the trailing k as a thousand and Commandpay hands that BigDecimal "
                        + "to payUser; paying the digits alone would leave a zero here");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("4000")), "the sender is debited the same thousand");
    }

    @Test
    public void aSecondSeparatorIsRefusedInsteadOfPayingItsPrefix() throws Exception {
        final User sender = newUser("steve9");
        final User receiver = newUser("alex9");
        sender.setMoney(new BigDecimal("100"));

        assertThrows(NotEnoughArgumentsException.class, () -> pay(sender, receiver.getName(), "1.2.3"),
                "NumberFormat.parse stops at the second dot and returns 1.2, which the command used to pay while dropping "
                        + "the rest; the strict parse keeps the whole-argument reading, so this is the usage line instead");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")), "the sender keeps the hundred");
        assertEquals(0, receiver.getMoney().compareTo(BigDecimal.ZERO), "the receiver is not paid a truncated 1.2");
    }

    @Test
    public void trailingJunkIsAUsageErrorRatherThanAnEscapedException() throws Exception {
        final User sender = newUser("steve10");
        final User receiver = newUser("alex10");
        sender.setMoney(new BigDecimal("100"));

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> pay(sender, receiver.getName(), "5abc"),
                "'5abc' used to reach the modifier switch and throw InvalidModifierException out of the command, which the "
                        + "framework reports as an internal error; Commandpay now wraps it in its own usage error");
        assertEquals(InvalidModifierException.class, thrown.getCause().getClass(),
                "the refused suffix stays the cause, so the internal error is translated rather than reproduced");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")), "the sender keeps the hundred");
        assertEquals(0, receiver.getMoney().compareTo(BigDecimal.ZERO), "the receiver is not paid the five");
    }

    @Test
    public void aDecimalAmountStillTransfers() throws Exception {
        final User sender = newUser("steve11");
        final User receiver = newUser("alex11");
        sender.setMoney(new BigDecimal("100"));

        pay(sender, receiver.getName(), "2.5");

        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("2.5")),
                "money is decimal in this economy, so the strict parse has to keep accepting one separator; "
                        + "refusing every dot would turn this red");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("97.5")), "the sender is debited the same 2.5");
    }

    @Test
    public void anUnknownRecipientIsNotFound() throws Exception {
        final User sender = newUser("steve8");
        sender.setMoney(new BigDecimal("100"));

        assertThrows(PlayerNotFoundException.class, () -> pay(sender, "ghost", "5"),
                "a name that matches no online user or stored file raises PlayerNotFoundException before payUser, so a "
                        + "mistyped name cannot move money");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")), "the sender keeps the hundred");
    }

    /**
     * A payment both files keep is in both files, not only in the two objects the command touched.
     *
     * <p>This is the sibling that makes the loss case below readable: without it, "the payer's balance moved" could be
     * true of a suite where no write ever lands, and the loss case would pass on a balance that never left memory.</p>
     */
    @Test
    public void aCompletedPaymentIsInBothFiles() throws Exception {
        final User sender = newUser("payerDurable");
        final User receiver = newUser("payeeDurable");
        sender.setMoney(new BigDecimal("100"));
        receiver.setMoney(new BigDecimal("50"));

        pay(sender, receiver.getName(), "5");

        assertNotNull(((PlayerMock) sender.getBase()).nextMessage(), "the sender is told the payment went out");
        assertNotNull(((PlayerMock) receiver.getBase()).nextMessage(), "the receiver is told the payment arrived");
        final User senderAfterRestart = reloaded(sender);
        final User receiverAfterRestart = reloaded(receiver);
        assertEquals(0, senderAfterRestart.getMoney().compareTo(new BigDecimal("95")),
                "the payer was told the money went out, so their own file has to hold the debit: " + senderAfterRestart.getMoney());
        assertEquals(0, receiverAfterRestart.getMoney().compareTo(new BigDecimal("55")),
                "the receiver was told the money arrived, so their own file has to hold the credit: " + receiverAfterRestart.getMoney());
    }

    /**
     * A payment the payer's debit landed for, whose credit and whose reversal are both refused, is money gone: the
     * payer's file holds the debit, nobody holds the credit, and the payer has to be told that rather than promised
     * the money is safe.
     *
     * <p>Both refusals are real, and neither is a race. The receiver's file is a directory before the payment starts,
     * so the credit cannot be written. The payer's reversal is refused by a save hook installed on the payer's own
     * configuration at the moment the credit is raised for the receiver - the only point between the debit having
     * landed and the reversal being attempted - and a hook runs inside the file's monitor before the node is copied,
     * so it refuses that write on the calling thread exactly where a refused disk would. Turning the payer's file
     * into a directory instead made the refusal a race against the code under test: the conversion could land after
     * the reversal had already opened the file, the reversal went through, and the case read as a product defect.</p>
     */
    @Test
    public void aPaymentNeitherFileKeepsIsReportedAsMoneyLost() throws Exception {
        final User sender = newUser("payerLost");
        final User receiver = newUser("payeeLost");
        sender.setMoney(new BigDecimal("100"));
        receiver.setMoney(new BigDecimal("50"));

        final File payeeFile = userDataFile(receiver);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!payeeFile.exists() || payeeFile.delete(),
                "the receiver's data file could not be cleared to stand a directory in for it: " + payeeFile);
        assertTrue(payeeFile.mkdirs(), "a directory could not be created where the receiver's file was: " + payeeFile);

        final List<LogRecord> records = new ArrayList<>();
        final Logger logger = Logger.getLogger(ess.getName());
        final Handler handler = new Handler() {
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
        final PayerWriteRefusedOnCredit refusePayerWrite =
                new PayerWriteRefusedOnCredit(receiver.getConfigUUID(), configOf(sender));

        logger.addHandler(handler);
        server.getPluginManager().registerEvents(refusePayerWrite, ess);
        try {
            pay(sender, receiver.getName(), "5");
        } finally {
            HandlerList.unregisterAll(refusePayerWrite);
            refusePayerWrite.restore();
            logger.removeHandler(handler);
            assertTrue(!payeeFile.exists() || payeeFile.delete(),
                    "the directory standing in for the receiver's file could not be removed: " + payeeFile);
        }
        EssenceConfiguration.flushPendingWrites();

        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("95")),
                "the payer's file took the debit and the reversal was refused, so the money left the payer and nobody "
                        + "holds it: " + sender.getMoney());
        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("50")),
                "the receiver's file never took the credit: " + receiver.getMoney());

        final String told = messages(sender).toString();
        assertTrue(told.contains("could not be given back"),
                "the payer has to be told that the money left their balance and did not arrive, not handed an internal "
                        + "error about a write: " + told);
        assertTrue(told.contains("administrator"),
                "a loss of a named amount needs somewhere for the player to go with it: " + told);
        assertFalse(told.contains("could not be put back"),
                "the store's own refusal sentence for a reversal is not the answer to a player who has lost money: "
                        + told);

        final List<LogRecord> losses = new ArrayList<>();
        for (final LogRecord record : records) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()
                    && record.getMessage() != null && record.getMessage().contains("payerLost")) {
                losses.add(record);
            }
        }
        assertEquals(1, losses.size(),
                "a payment that left the payer's file and never arrived has to reach the console once, naming who lost "
                        + "what: " + records.size() + " records were logged and none of them named the payer");
        final String loss = losses.get(0).getMessage();
        assertTrue(loss.contains("payeeLost"),
                "the warning names the payment's receiver as well as its payer: " + loss);
        assertTrue(loss.contains("5"),
                "the warning names the amount that is gone: " + loss);
    }

    /**
     * Refuses the payer's next write from the moment the credit for the receiver is raised, by installing a save hook
     * that throws.
     *
     * <p>The hook runs inside the file's monitor, before the node is copied, so the write is refused on the calling
     * thread before it can reach a disk: the same {@code IllegalStateException} a refused file gives, and no race
     * against the reversal it has to refuse.</p>
     */
    private static final class PayerWriteRefusedOnCredit implements Listener {

        private final UUID receiverId;
        private final EssenceConfiguration payerConfig;
        private final Runnable originalHook;
        private boolean refused;

        private PayerWriteRefusedOnCredit(final UUID receiverId, final EssenceConfiguration payerConfig)
                throws ReflectiveOperationException {
            this.receiverId = receiverId;
            this.payerConfig = payerConfig;
            final Field hook = EssenceConfiguration.class.getDeclaredField("saveHook");
            hook.setAccessible(true);
            this.originalHook = (Runnable) hook.get(payerConfig);
        }

        @EventHandler
        public void onBalanceUpdate(final UserBalanceUpdateEvent event) {
            if (this.refused || !event.getPlayer().getUniqueId().equals(this.receiverId)) {
                return;
            }
            this.refused = true;
            this.payerConfig.setSaveHook(() -> {
                throw new IllegalStateException("the fixture refused the payer's write");
            });
        }

        /** Puts the payer's own marshalling hook back, so the rest of the class writes normally. */
        private void restore() {
            this.payerConfig.setSaveHook(this.originalHook);
        }
    }
}
