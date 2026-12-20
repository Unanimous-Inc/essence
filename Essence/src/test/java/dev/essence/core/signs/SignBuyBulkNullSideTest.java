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
package dev.essence.core.signs;

import dev.essence.core.CommandSource;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.api.IItemDb;
import dev.essence.core.craftbukkit.SetExpFix;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.ISettings;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A {@code [Buy]} sign has two sides that are not always the kind the bulk branch assumes: the item it gives may be
 * experience ({@code validateTrade} stores that as a trade with an experience amount and no item stack), and the price
 * it takes may be items rather than money ({@code 5 dirt}, which {@code validateTrade} accepts as a barter).
 *
 * <p>The bulk branch — taken when {@code allow-bulk-buy-sell} is on (it is on in the shipped {@code config.yml}) and
 * the player right-clicks while sneaking — reads {@code items.getItemStack().isSimilar(heldItem)} and then
 * {@code charge.getMoney().divide(...)}. Each is null on one of those signs, so two different clicks threw a
 * {@code NullPointerException} out of the listener: an internal error over a purchase that never ran. Bulk means "this
 * many of the item the sign names", which says nothing about either, so the click should run the ordinary purchase.
 */
public class SignBuyBulkNullSideTest {

    private static final String WORLD = "buyBulkWorld";

    private static ServerMock server;

    private IEssence ess;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        server.addSimpleWorld(WORLD);
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() throws Exception {
        this.ess = mock(IEssence.class);
        when(this.ess.getServer()).thenReturn(server);
        when(this.ess.getLogger()).thenReturn(Logger.getLogger("SignBuyBulkNullSideTest"));

        final ISettings settings = mock(ISettings.class);
        when(this.ess.getSettings()).thenReturn(settings);
        when(settings.isAllowBulkBuySell()).thenReturn(true);
        when(settings.getCurrencySymbol()).thenReturn("$");
        when(settings.getCommandCost(anyString())).thenReturn(BigDecimal.ZERO);
        when(settings.isEcoLogEnabled()).thenReturn(false);
        when(settings.isEcoLogUpdateEnabled()).thenReturn(false);

        final IItemDb itemDb = mock(IItemDb.class);
        when(this.ess.getItemDb()).thenReturn(itemDb);
        // A sign asks the item database for one stack per lookup and sets its amount in place, so each call answers a
        // fresh stack rather than the same instance every time.
        when(itemDb.get(anyString())).thenAnswer(invocation -> {
            final String name = invocation.getArgument(0);
            if ("stone".equals(name)) {
                return new ItemStack(Material.STONE, 1);
            }
            if ("dirt".equals(name)) {
                return new ItemStack(Material.DIRT, 1);
            }
            throw new Exception("no such item: " + name);
        });
    }

    @Test
    public void aBulkClickOnAnExpBuySignRunsTheOrdinaryPurchase() throws Exception {
        final PlayerMock player = server.addPlayer("buyExpBulk");
        SetExpFix.setTotalExperience(player, 0);
        player.setSneaking(true);
        final ItemStack held = new ItemStack(Material.STONE, 5);
        player.getInventory().setItemInMainHand(held);
        final User user = userOn(player, held);

        final int before = SetExpFix.getTotalExperience(player);
        boolean handled = false;
        try {
            handled = new SignBuy().onSignInteract(sign("1", "exp", "$100"), user, "tester", this.ess);
        } catch (final NullPointerException crashed) {
            fail("a sneaking player right-clicked a [Buy] sign for experience and the click threw " + crashed
                    + " out of the sign: the bulk branch read the item side of a trade that carries none, so the "
                    + "purchase the sign exists for never ran and the listener reports it as an internal error");
        }

        assertTrue(handled, "a bulk click on a buy sign for experience reported the interaction as unhandled");
        assertEquals(before + 1, SetExpFix.getTotalExperience(player),
                "the sneaking player was not given the experience the sign sells: the bulk intent ran instead of the "
                        + "ordinary purchase");
        verify(user).takeMoney(eq(new BigDecimal("100")));
    }

    @Test
    public void aBulkClickOnABarterBuySignRunsTheOrdinaryPurchase() throws Exception {
        final PlayerMock player = server.addPlayer("buyBarterBulk");
        player.setSneaking(true);
        // The bulk branch only fires when what the player holds matches the stack the sign gives, amount included, so
        // hold exactly the one the sign sells.
        final ItemStack held = new ItemStack(Material.STONE, 1);
        player.getInventory().setItemInMainHand(held);
        player.getInventory().addItem(new ItemStack(Material.DIRT, 5));
        final User user = userOn(player, held);

        boolean handled = false;
        try {
            handled = new SignBuy().onSignInteract(sign("1", "stone", "5 dirt"), user, "tester", this.ess);
        } catch (final NullPointerException crashed) {
            fail("a sneaking player right-clicked a [Buy] sign priced in items and the click threw " + crashed
                    + " out of the sign: the bulk branch read the money side of a trade that carries none, so the "
                    + "barter the sign exists for never ran and the listener reports it as an internal error");
        }

        assertTrue(handled, "a bulk click on a barter buy sign reported the interaction as unhandled");
        assertEquals(2, countOf(player, Material.STONE),
                "the sneaking player was not given the item the sign sells: the bulk intent ran instead of the "
                        + "ordinary purchase");
        assertEquals(0, countOf(player, Material.DIRT),
                "the sneaking player did not pay the items the sign asks for");
    }

    /** A {@code [Buy]} sign: what it gives on lines 1-2, what it costs on line 3. */
    private static EssenceSign.ISign sign(final String amount, final String item, final String cost) {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(0)).thenReturn("[Buy]");
        when(sign.getLine(1)).thenReturn(amount);
        when(sign.getLine(2)).thenReturn(item);
        when(sign.getLine(3)).thenReturn(cost);
        // The trade log asks the sign for its block, so the sign needs one even when logging is off.
        final World world = server.getWorld(WORLD);
        final Block block = world.getBlockAt(0, 64, 0);
        when(sign.getBlock()).thenReturn(block);
        return sign;
    }

    private static User userOn(final PlayerMock player, final ItemStack held) {
        final User user = mock(User.class);
        when(user.getBase()).thenReturn(player);
        when(user.getSource()).thenReturn(mock(CommandSource.class));
        when(user.getName()).thenReturn(player.getName());
        when(user.getMoney()).thenReturn(BigDecimal.ZERO);
        // The bulk branch asks the User for the stack in hand, not the player, so the mock answers it.
        when(user.getItemInHand()).thenReturn(held);
        // Mockito answers false for a boolean, which reads as "cannot afford" and would refuse every price here.
        when(user.canAfford(any(BigDecimal.class))).thenReturn(true);
        return user;
    }

    private static int countOf(final PlayerMock player, final Material material) {
        int total = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }
}
