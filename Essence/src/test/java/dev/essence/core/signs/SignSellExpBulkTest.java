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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A {@code [Sell]} sign may name experience as the thing it takes — {@code EssenceSign#validateTrade} accepts
 * {@code exp} on the item line and stores a trade that carries an experience amount and no item stack at all.
 *
 * <p>The bulk branch, taken when {@code allow-bulk-buy-sell} is on (it is on in the shipped {@code config.yml}) and the
 * player right-clicks while sneaking, reads {@code charge.getItemStack().isSimilar(heldItem)} before anything else. On
 * an experience sign that item side is null, so the click threw a {@code NullPointerException} out of the listener —
 * an internal error instead of the sale the sign exists for. Bulk means "this many of the item the sign names", which
 * says nothing about an experience trade, so a sneaking player should get exactly the trade they would have got
 * without sneaking.
 */
public class SignSellExpBulkTest {

    private static ServerMock server;

    private IEssence ess;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        server.addSimpleWorld("sellExpBulkWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() {
        this.ess = mock(IEssence.class);
        when(this.ess.getServer()).thenReturn(server);
        when(this.ess.getLogger()).thenReturn(Logger.getLogger("SignSellExpBulkTest"));

        final ISettings settings = mock(ISettings.class);
        when(this.ess.getSettings()).thenReturn(settings);
        when(settings.isAllowBulkBuySell()).thenReturn(true);
        when(settings.getCurrencySymbol()).thenReturn("$");
        when(settings.getCommandCost(anyString())).thenReturn(BigDecimal.ZERO);
        when(settings.isEcoLogEnabled()).thenReturn(false);
        when(settings.isEcoLogUpdateEnabled()).thenReturn(false);
        when(this.ess.getItemDb()).thenReturn(mock(IItemDb.class));
    }

    @Test
    public void aBulkClickOnAnExpSellSignRunsTheOrdinarySale() throws Exception {
        final PlayerMock player = server.addPlayer("sellExpBulk");
        SetExpFix.setTotalExperience(player, 500);
        player.setSneaking(true);
        player.getInventory().setItemInMainHand(new ItemStack(Material.STONE, 5));
        final User user = userOn(player);

        final int before = SetExpFix.getTotalExperience(player);
        boolean handled = false;
        try {
            handled = new SignSell().onSignInteract(sign(), user, "tester", this.ess);
        } catch (final NullPointerException crashed) {
            fail("a sneaking player right-clicked a [Sell] sign for experience and the click threw " + crashed
                    + " out of the sign: the bulk branch read the item side of a trade that carries none, so the sale "
                    + "the sign exists for never ran and the listener reports it as an internal error");
        }

        assertTrue(handled, "a bulk click on a sell sign for experience reported the interaction as unhandled");
        assertEquals(before - 1, SetExpFix.getTotalExperience(player),
                "the sneaking player kept the experience the sign was supposed to take: the bulk intent ran instead of "
                        + "the ordinary sale");
        verify(user).giveMoney(eq(new BigDecimal("100")));
    }

    /** A {@code [Sell]} sign taking 1 experience for $100 — the shape {@code validateTrade} writes for {@code exp}. */
    private static EssenceSign.ISign sign() {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(0)).thenReturn("[Sell]");
        when(sign.getLine(1)).thenReturn("1");
        when(sign.getLine(2)).thenReturn("exp");
        when(sign.getLine(3)).thenReturn("$100");
        // The trade log asks the sign for its block, so the sign needs one even when logging is off.
        final World world = server.getWorld("sellExpBulkWorld");
        final Block block = world.getBlockAt(0, 64, 0);
        when(sign.getBlock()).thenReturn(block);
        return sign;
    }

    private static User userOn(final PlayerMock player) {
        final User user = mock(User.class);
        when(user.getBase()).thenReturn(player);
        when(user.getSource()).thenReturn(mock(CommandSource.class));
        when(user.getName()).thenReturn(player.getName());
        when(user.getMoney()).thenReturn(BigDecimal.ZERO);
        return user;
    }
}
