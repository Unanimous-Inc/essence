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
import dev.essence.legacy.api.MaxMoneyException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * A payment is two writes: the payer's balance is debited and then the receiver's is credited. When the receiver sits
 * at {@code max-money} that credit throws {@link MaxMoneyException} after the payer's debit has already been written, so
 * the payer must be put back inside {@code payUser} — the same shape {@code /sell} had between removing the item and
 * crediting the worth. The command path must also stay correct while that compensation moves, because a second refund
 * at the call site would credit the payer twice.
 */
public class CommandPayMaxMoneyTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("payCapWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static PlayerMock newPlayer(final String name, final BigDecimal money) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        user.setMoney(money);
        return player;
    }

    @Test
    public void aPayUserRefusedByTheReceiversCapPutsThePayerBack() throws Exception {
        final PlayerMock sender = newPlayer("payCapApi", new BigDecimal("500"));
        final PlayerMock receiver = newPlayer("payCapApiRecv", ess.getSettings().getMaxMoney());
        final User senderUser = ess.getUser(sender);
        final User receiverUser = ess.getUser(receiver);

        try {
            senderUser.payUser(receiverUser, new BigDecimal("100"));
            fail("paying a capped receiver must be refused with MaxMoneyException");
        } catch (final MaxMoneyException expected) {
            // the receiver's cap is the refusal this case is about
        }

        assertEquals(0, senderUser.getMoney().compareTo(new BigDecimal("500")),
                "a payment refused by the receiver's money cap left the payer debited: the payer's debit is written "
                        + "before the receiver's credit throws, and payUser does not put it back");
        assertEquals(0, receiverUser.getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "the capped receiver is credited nothing");
    }

    @Test
    public void thePayCommandToACappedReceiverDoesNotDoubleCreditThePayer() throws Exception {
        final PlayerMock sender = newPlayer("payCapCmd", new BigDecimal("500"));
        final PlayerMock receiver = newPlayer("payCapCmdRecv", ess.getSettings().getMaxMoney());
        final Commandpay command = new Commandpay();
        command.setEssence(ess);
        try {
            command.run(server, ess.getUser(sender), "pay", new String[]{"payCapCmdRecv", "100"});
        } catch (final Exception ignored) {
            // the balances are what this case reads
        }

        assertEquals(0, ess.getUser(sender).getMoney().compareTo(new BigDecimal("500")),
                "the /pay to a capped receiver must leave the payer's balance exactly as it was, not refund the "
                        + "already-restored debit a second time");
        assertEquals(0, ess.getUser(receiver).getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "the capped receiver is credited nothing");
    }

    /**
     * The cap is answered per name on the command path: {@code /eco give} over a selector skips the accounts that cannot
     * take the amount, names each skip, and pays the rest — including an account the selector reaches after a skip.
     *
     * <p>The selector walks the server's own online order, so this case reads that order and chooses which of its
     * players stands at the cap from it: the last of them is the one that has to be paid after a skip, and the rest are
     * the skips. Nothing here depends on the order the players joined in.</p>
     */
    @Test
    public void anEcoGiveAtTheCapAnswersForEveryNameInTheSelector() throws Exception {
        final List<PlayerMock> mine = new ArrayList<>();
        mine.add(newPlayer("ecoCapOne", new BigDecimal("500")));
        mine.add(newPlayer("ecoCapTwo", new BigDecimal("500")));
        mine.add(newPlayer("ecoCapThree", new BigDecimal("500")));
        mine.add(newPlayer("ecoCapFour", new BigDecimal("500")));

        final List<User> walked = new ArrayList<>();
        for (final User online : ess.getOnlineUsers()) {
            if (isOneOf(mine, online.getName())) {
                walked.add(online);
            }
        }
        assertEquals(4, walked.size(),
            "the selector does not see all four accounts this case made, so nothing below is about a selection: " + mine);
        final User paidLast = walked.get(walked.size() - 1);
        for (final User skipped : walked) {
            if (!skipped.getName().equals(paidLast.getName())) {
                skipped.setMoney(ess.getSettings().getMaxMoney());
            }
        }
        drainConsole();

        assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco give * 100"),
            "/eco give did not dispatch to the plugin at all, so this case proves nothing");

        final List<String> told = console();
        for (final User skipped : walked) {
            if (skipped.getName().equals(paidLast.getName())) {
                continue;
            }
            assertTrue(names(told, skipped.getName()),
                "the sender is told nothing that names " + skipped.getName() + " after '/eco give * 100' with three of "
                    + "the four accounts already at the maximum balance, and read " + told + ": the refusal ended the "
                    + "run instead of skipping that name, so the operator cannot tell which accounts were skipped");
            assertEquals(0, skipped.getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "an account at the maximum balance moved when its credit was refused: " + skipped.getName());
        }
        assertEquals(0, paidLast.getMoney().compareTo(new BigDecimal("600")),
            "the account the selector reached after a skip has " + paidLast.getMoney() + " rather than 600: one refusal "
                + "ended the run, so the names behind it were never offered the amount at all, and read " + told);
    }

    /** Whether one of these players is the account with this name. */
    private static boolean isOneOf(final List<PlayerMock> players, final String name) {
        for (final PlayerMock player : players) {
            if (player.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** Whether any line the sender read names this account. */
    private static boolean names(final List<String> lines, final String name) {
        for (final String line : lines) {
            if (line.contains(name)) {
                return true;
            }
        }
        return false;
    }

    /** Empties what the plugin announced before the case, so only the command's own lines are read. */
    private static void drainConsole() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        while (target.nextMessage() != null) {
            continue;
        }
    }

    /** The lines the sender read, in the order they arrived. */
    private static List<String> console() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        final List<String> messages = new ArrayList<>();
        String next = target.nextMessage();
        while (next != null) {
            messages.add(next);
            next = target.nextMessage();
        }
        return messages;
    }
}
