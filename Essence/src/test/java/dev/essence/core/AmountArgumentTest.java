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

import dev.essence.core.commands.Commandsell;
import dev.essence.core.commands.NotEnoughArgumentsException;
import dev.essence.legacy.api.TranslatableException;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what {@code /sell} and {@code /worth} make of the amount argument after it has been parsed: the
 * boundary between "no amount given" and "an amount that is worth nothing", the cap at what the
 * inventory holds, and the stack suffix for materials whose stack is not 64.
 *
 * <p>{@link WorthTest} pins the parse itself (a decimal, trailing junk, a negative and a junk-joined
 * number are all refused) and the {@code hand} cap. This class pins what the parsed number then does to
 * the inventory, which is the half that moves items.</p>
 *
 * <p>The plugin is loaded once for the class, as in {@link dev.essence.core.commands.CommandWeatherTest},
 * because a per-test MockBukkit load costs more memory than the CI worker has.</p>
 */
public class AmountArgumentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * An {@link IEssence} whose only answered question is {@code trade-in-stacks}, so the server-side
     * switch can be on for one case without rewriting and reloading config.yml.
     */
    private static IEssence stackTraded() {
        final ISettings settings = mock(ISettings.class);
        when(settings.isTradeInStacks(any(Material.class))).thenReturn(true);
        final IEssence stubbed = mock(IEssence.class);
        when(stubbed.getSettings()).thenReturn(settings);
        return stubbed;
    }

    /** A player holding one stack per entry of {@code sizes}, so an oversized stack never hides in one slot. */
    private static PlayerMock seller(final String name, final Material material, final int... sizes) {
        final PlayerMock player = server.addPlayer(name);
        for (int slot = 0; slot < sizes.length; slot++) {
            player.getInventory().setItem(slot, new ItemStack(material, sizes[slot]));
        }
        return player;
    }

    private static int heldOf(final PlayerMock player, final Material material) {
        int found = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                found += stack.getAmount();
            }
        }
        return found;
    }

    @Test
    public void aZeroAmountSellsTheWholeInventory() throws Exception {
        final PlayerMock player = seller("seller1", Material.DIAMOND, 30);
        final User user = ess.getUser(player);
        final BigDecimal price = ess.getWorth().getPrice(ess, new ItemStack(Material.DIAMOND));
        assertNotNull(price, "the shipped worth.yml prices diamonds, so the sale has something to pay");

        final Commandsell sell = new Commandsell();
        sell.setEssence(ess);
        sell.run(server, user, "sell", new String[]{"diamond", "0"});

        assertEquals(0, heldOf(player, Material.DIAMOND),
                "Worth.getAmount tops any amount under 1 up from the inventory, so '0' is read as 'no amount given' "
                        + "and '/sell diamond 0' sells all thirty diamonds; separating the absent argument from a typed "
                        + "zero in that guard turns this red");
        assertEquals(0, user.getMoney().compareTo(price.multiply(BigDecimal.valueOf(30))),
                "the whole inventory is paid out at the per-item price");
    }

    @Test
    public void theWorthPathReadsZeroAsNoAmountToo() throws Exception {
        final User user = ess.getUser(seller("seller2", Material.DIAMOND, 30));

        assertEquals(30, ess.getWorth().getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"worth", "0"}, true),
                "the same top-up runs for '/worth diamond 0', so the command prices the whole inventory for a typed zero");
    }

    @Test
    public void askingForMoreThanTheInventoryHoldsIsRefused() {
        final User user = ess.getUser(seller("seller3", Material.DIAMOND, 30));

        assertThrows(TranslatableException.class,
                () -> ess.getWorth().getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"sell", "100"}, false),
                "an amount above the counted inventory falls into the itemNotEnough branch of Worth.getAmount before "
                        + "anything is removed; widening the 'amount > max' comparison turns this red");
    }

    @Test
    public void theStackSuffixUsesTheMaterialOwnMaxStackSize() throws Exception {
        final User user = ess.getUser(seller("seller4", Material.ENDER_PEARL, 16, 16, 8));

        assertEquals(16, ess.getWorth().getAmount(ess, user, new ItemStack(Material.ENDER_PEARL), new String[]{"sell", "1s"}, false),
                "one stack of ender pearls is sixteen, not sixty-four: the suffix has to multiply by the material's own "
                        + "max stack size, so a literal 64 there turns this red");
    }

    @Test
    public void aStackTradedMaterialRefusesAnAmountWithoutTheStackSuffix() {
        final User user = ess.getUser(seller("seller5", Material.ENDER_PEARL, 16, 16, 8));

        assertThrows(TranslatableException.class,
                () -> ess.getWorth().getAmount(stackTraded(), user, new ItemStack(Material.ENDER_PEARL), new String[]{"sell", "5"}, false),
                "with trade-in-stacks on, a bare item count is refused before it becomes an amount; removing the "
                        + "'requireStack && !stack' guard turns this red");
    }

    @Test
    public void aStackTradedMaterialRoundsItsAmountToWholeStacks() throws Exception {
        final User user = ess.getUser(seller("seller6", Material.ENDER_PEARL, 16, 16, 8));

        assertEquals(32, ess.getWorth().getAmount(stackTraded(), user, new ItemStack(Material.ENDER_PEARL), new String[]{"sell", "0s"}, false),
                "a stack-traded material rounds its amount down after the 'under 1' top-up, so '0s' over forty pearls is two "
                        + "whole stacks and the odd eight are left in the inventory; removing the 'amount % maxStackSize' step turns this red");
    }

    @Test
    public void worthAnswersForTheTypedAmountBeyondTheInventory() throws Exception {
        final User user = ess.getUser(seller("seller7", Material.DIAMOND, 30));

        assertEquals(100, ess.getWorth().getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"worth", "100"}, true),
                "'/worth' asks what an amount would be worth rather than selling it, so the bulk path returns the typed "
                        + "amount instead of raising itemNotEnough; dropping the 'return amount' in that branch turns this red");
    }

    @Test
    public void theWorthPathRejectsAMalformedAmount() {
        final User user = ess.getUser(seller("seller8", Material.DIAMOND, 30));

        assertThrows(NotEnoughArgumentsException.class,
                () -> ess.getWorth().getAmount(ess, user, new ItemStack(Material.DIAMOND), new String[]{"worth", "1.5"}, true),
                "the bulk path skips the inventory cap but not the strict parse, so '1.5' is a usage error here as well");
    }
}
