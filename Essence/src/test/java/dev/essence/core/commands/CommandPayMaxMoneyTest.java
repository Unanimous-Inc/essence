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
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
