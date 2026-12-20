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

import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.api.IItemDb;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.ISettings;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins a bulk {@code [Sell]} click whose per-item share of the sign's price does not divide evenly.
 *
 * <p>{@code SignSell#onSignInteract} scales the sign's price by the stack the player is holding with
 * {@code chargeAmount.divide(new BigDecimal(initialItemAmount))} — a {@link BigDecimal#divide(BigDecimal)} with no
 * rounding mode, which throws {@link ArithmeticException} for a repeating decimal. A sign selling three items for ten
 * coins therefore paid nothing at all to a player who sneaked with two of them: the click died inside the sign and the
 * player was told the generic error.</p>
 *
 * <p>A server is mocked for the events the trade fires, but no plugin is loaded, which keeps this class out of the
 * suite's plugin-load budget.</p>
 */
public class SignSellTest {

    /** The sign's own stack: three items. */
    private static final int SIGN_AMOUNT = 3;

    /** What the player is holding when they sneak-click: two of them. */
    private static final int HELD_AMOUNT = 2;

    private static final BigDecimal SIGN_PRICE = new BigDecimal("10");

    private static ServerMock server;

    private IEssence ess;

    private User seller;

    private PlayerMock holder;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        server.addSimpleWorld("sellSignWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() throws Exception {
        this.ess = mock(IEssence.class);
        when(this.ess.getLogger()).thenReturn(Logger.getLogger("EssenceSignSellTest"));

        final ISettings settings = mock(ISettings.class);
        when(this.ess.getSettings()).thenReturn(settings);
        when(settings.isAllowBulkBuySell()).thenReturn(true);
        when(settings.getCommandCost(anyString())).thenReturn(BigDecimal.ZERO);
        when(settings.getMultiplier(any())).thenReturn(BigDecimal.ONE);
        // A false here is what keeps Trade#log out of the trade log, so the case touches no file.
        when(settings.isEcoLogEnabled()).thenReturn(false);
        // The sign's money line is read through the currency symbol; a null one throws inside String#replace
        // rather than refusing the sign, so the fixture names the symbol the rest of the suite uses.
        when(settings.getCurrencySymbol()).thenReturn("$");
        // SignTransactionEvent is called on the server, and a mock IEssence answers null for it.
        when(this.ess.getServer()).thenReturn(server);

        final IItemDb itemDb = mock(IItemDb.class);
        when(this.ess.getItemDb()).thenReturn(itemDb);
        when(itemDb.get(eq("stone"))).thenReturn(new ItemStack(Material.STONE, 1));

        this.holder = server.addPlayer("BulkSeller");
        this.holder.setSneaking(true);
        this.holder.getInventory().setItemInMainHand(new ItemStack(Material.STONE, HELD_AMOUNT));

        this.seller = mock(User.class);
        when(this.seller.getBase()).thenReturn(this.holder);
        when(this.seller.getName()).thenReturn("BulkSeller");
        // A mock User answers null here, and a null hand makes isSimilar answer false, which skips the bulk branch
        // and turns the case into a test of the plain one.
        when(this.seller.getItemInHand()).thenReturn(new ItemStack(Material.STONE, HELD_AMOUNT));
    }

    @Test
    public void aBulkPayoutThatDoesNotDivideEvenlyStillPays() throws Exception {
        final org.mockito.ArgumentCaptor<BigDecimal> paid = org.mockito.ArgumentCaptor.forClass(BigDecimal.class);

        new SignSell().onSignInteract(this.sign(), this.seller, "BulkSeller", this.ess);

        verify(this.seller).giveMoney(paid.capture());
        final BigDecimal expected = SIGN_PRICE.divide(new BigDecimal(SIGN_AMOUNT), MathContext.DECIMAL128)
                .multiply(new BigDecimal(HELD_AMOUNT))
                .multiply(BigDecimal.ONE);
        assertEquals(0, expected.compareTo(paid.getValue()),
                "two of the sign's three items pay two thirds of its ten coins, in the attitude the economy's own "
                        + "division uses (Economy#MATH_CONTEXT): " + paid.getValue());
        assertEquals(0, this.stoneLeft(), "the two items the click sold are gone from the hand: " + this.stoneLeft());
    }

    private int stoneLeft() {
        int left = 0;
        for (final ItemStack stack : this.holder.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.STONE) {
                left += stack.getAmount();
            }
        }
        return left;
    }

    /** A {@code [Sell]} sign selling three stone for ten coins. */
    private EssenceSign.ISign sign() {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(0)).thenReturn("");
        when(sign.getLine(1)).thenReturn(Integer.toString(SIGN_AMOUNT));
        when(sign.getLine(2)).thenReturn("stone");
        when(sign.getLine(3)).thenReturn("10");
        // Trade.log's location argument is built at the call site, before log returns on a disabled trade log.
        when(sign.getBlock()).thenReturn(mock(org.bukkit.block.Block.class));
        return sign;
    }
}
