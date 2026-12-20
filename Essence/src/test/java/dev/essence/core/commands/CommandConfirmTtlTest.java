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
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the repeat-to-confirm window (60 seconds): a confirmation aged past it must not perform the action, must
 * say the confirmation expired (not "unknown command"), and must leave no state behind so the next run asks afresh.
 * The state is in-memory and a relog clears it, so the exposure this closes is an in-session forgotten prompt.
 * The red is the state — the balance or the inventory — not the message.
 */
public class CommandConfirmTtlTest {

    private static final long WINDOW = 60_000L;

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("confirmTtlWorld");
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

    private static void age(final User user, final String field, final long millisAgo) throws Exception {
        final Field f = User.class.getDeclaredField(field);
        f.setAccessible(true);
        f.setLong(user, System.currentTimeMillis() - millisAgo);
    }

    private static void pay(final PlayerMock sender, final String receiver, final String amount) {
        final Commandpay command = new Commandpay();
        command.setEssence(ess);
        try {
            command.run(server, ess.getUser(sender), "pay", new String[]{receiver, amount});
        } catch (final Exception ignored) {
            // the message / state is what this case reads
        }
    }

    private static void clearDiamond(final PlayerMock sender) {
        final Commandclearinventory command = new Commandclearinventory();
        command.setEssence(ess);
        try {
            command.run(server, ess.getUser(sender), "clearinventory", new String[]{"diamond"});
        } catch (final Exception ignored) {
            // the inventory is what this case reads
        }
    }

    @Test
    public void aPayConfirmationAgedPastTheWindowDoesNotPay() throws Exception {
        final PlayerMock sender = newPlayer("ttlPay", new BigDecimal("1000"));
        final PlayerMock receiver = newPlayer("ttlPayRecv", BigDecimal.ZERO);
        ess.getUser(sender).setPromptingPayConfirm(true);

        pay(sender, "ttlPayRecv", "10");
        age(ess.getUser(sender), "confirmingPaymentsTime", WINDOW + 1000L);
        pay(sender, "ttlPayRecv", "10");

        assertEquals(0, ess.getUser(sender).getMoney().compareTo(new BigDecimal("1000")),
                "an aged pay confirmation must not move the sender's money");
        assertEquals(0, ess.getUser(receiver).getMoney().compareTo(BigDecimal.ZERO),
                "an aged pay confirmation must not credit the receiver");
    }

    /** The control: a repeat inside the window still pays. */
    @Test
    public void aPayConfirmationInsideTheWindowPays() throws Exception {
        final PlayerMock sender = newPlayer("ttlPayOk", new BigDecimal("1000"));
        final PlayerMock receiver = newPlayer("ttlPayOkRecv", BigDecimal.ZERO);
        ess.getUser(sender).setPromptingPayConfirm(true);

        pay(sender, "ttlPayOkRecv", "10");
        pay(sender, "ttlPayOkRecv", "10");

        assertEquals(0, ess.getUser(sender).getMoney().compareTo(new BigDecimal("990")),
                "a repeat inside the window pays 10");
        assertEquals(0, ess.getUser(receiver).getMoney().compareTo(new BigDecimal("10")),
                "the receiver is credited 10");
    }

    @Test
    public void aClearConfirmationAgedPastTheWindowDoesNotClear() throws Exception {
        final PlayerMock player = newPlayer("ttlClear", BigDecimal.ZERO);
        player.getInventory().addItem(new ItemStack(Material.DIAMOND));
        ess.getUser(player).setPromptingClearConfirm(true);

        clearDiamond(player);
        age(ess.getUser(player), "confirmingClearCommandTime", WINDOW + 1000L);
        clearDiamond(player);

        assertTrue(player.getInventory().contains(Material.DIAMOND),
                "an aged clear confirmation must not remove the diamond");
    }

    /** The control: a repeat inside the window still clears. */
    @Test
    public void aClearConfirmationInsideTheWindowClears() throws Exception {
        final PlayerMock player = newPlayer("ttlClearOk", BigDecimal.ZERO);
        player.getInventory().addItem(new ItemStack(Material.DIAMOND));
        ess.getUser(player).setPromptingClearConfirm(true);

        clearDiamond(player);
        clearDiamond(player);

        assertFalse(player.getInventory().contains(Material.DIAMOND),
                "a repeat inside the window clears the diamond");
    }
}
