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

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /sell}'s order: {@code Commandsell#sellItem} removes the items from the inventory and <em>then</em>
 * credits {@code giveMoney}, whose {@code setMoney} throws {@link dev.essence.legacy.api.MaxMoneyException} when the
 * sale would push the balance past {@code max-money}. A seller at the cap therefore loses the item and is paid
 * nothing — the consume happens before the credit that can be refused. The refusal must leave the inventory exactly
 * as it was.
 */
public class CommandSellMaxMoneyTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("sellCapWorld");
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
        player.getInventory().addItem(new ItemStack(Material.DIAMOND));
        user.setMoney(money);
        return player;
    }

    private static void sellDiamond(final PlayerMock player) {
        final Commandsell command = new Commandsell();
        command.setEssence(ess);
        try {
            command.run(server, ess.getUser(player), "sell", new String[]{"diamond"});
        } catch (final Exception ignored) {
            // The refusal's shape (MaxMoneyException today, a wrapped refusal after the fix) is not what this case is
            // about; the inventory is.
        }
    }

    @Test
    public void aSellRefusedAtTheMoneyCapKeepsTheItem() throws Exception {
        final PlayerMock seller = newPlayer("sellCap", ess.getSettings().getMaxMoney());

        sellDiamond(seller);

        assertTrue(seller.getInventory().contains(Material.DIAMOND),
                "the refused /sell at the money cap took the diamond: the item is consumed before giveMoney, and the "
                        + "MaxMoneyException refusal leaves the seller paid nothing");
        assertEquals(0, ess.getUser(seller).getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "the balance stays at max-money");
    }

    /** The control: below the cap the diamond sells and the balance rises by its worth. */
    @Test
    public void aSellBelowTheCapSellsTheItem() throws Exception {
        final PlayerMock seller = newPlayer("sellOk", BigDecimal.ZERO);

        sellDiamond(seller);

        assertFalse(seller.getInventory().contains(Material.DIAMOND),
                "/sell diamond below the cap must sell the diamond (the inventory no longer holds one)");
        assertEquals(0, ess.getUser(seller).getMoney().compareTo(new BigDecimal("200")),
                "/sell diamond credits its default worth (200)");
    }
}
