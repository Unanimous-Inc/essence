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
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@code Commandsell#sellItem} takes the stack out of the inventory and then credits {@code giveMoney}, and the credit
 * is a write to the seller's user file. The cap refusal is answered before anything is taken; the store's own refusal
 * — a file the disk will not write — was not, and it arrives after the items are gone. The seller therefore lost the
 * goods and was paid nothing, and the bare {@code IllegalStateException} reached the dispatcher, which answered
 * "An internal error occurred" instead of a refusal.
 *
 * <p>The refusal here is scripted by standing a directory where the seller's user file goes, so the debit of goods on
 * the server side is real and the credit cannot land.</p>
 */
public class SellCreditRefusalTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("sellCreditWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aSellWhoseCreditTheFileRefusedKeepsTheDiamond() throws Throwable {
        final PlayerMock seller = server.addPlayer("sellCreditRefused");
        final User sellerUser = ess.getUser(seller);
        TestTeardown.awaitSettled(server, "the join flow to finish");
        while (seller.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        seller.getInventory().addItem(new ItemStack(Material.DIAMOND));
        sellerUser.setMoney(BigDecimal.ZERO);
        EssenceConfiguration.flushPendingWrites();
        assertEquals(0, sellerUser.getMoney().compareTo(BigDecimal.ZERO),
                "the fixture's balance never reached the store");

        final File file = userFile(sellerUser);
        replaceWithDirectory(file);
        try {
            try {
                sellDiamond(seller);
                fail("a sell whose credit the file refused was neither undone nor answered, so the diamond is gone and "
                        + "the seller still reads the balance they had before");
            } catch (final IllegalStateException bare) {
                fail("a sell whose credit the file refused was raised as a bare " + bare.getClass().getName()
                        + ", so the dispatcher answers 'An internal error occurred' and the diamond is gone with nothing "
                        + "paid for it: the stack is taken before the credit that can refuse. It said: "
                        + bare.getMessage());
            } catch (final TranslatableException answered) {
                assertEquals("errorWithMessage", answered.getTlKey(),
                        "the seller was answered with a key that renders no refusal: " + answered.getTlKey());
            }
        } finally {
            restoreFile(file);
        }

        assertEquals(1, diamonds(seller),
                "the inventory holds " + diamonds(seller) + " diamonds after a refusal that never paid for the one taken, "
                        + "so the stack is removed before giveMoney and a refused credit left the seller with neither the "
                        + "goods nor the money");
        assertEquals(0, sellerUser.getMoney().compareTo(BigDecimal.ZERO),
                "the seller reads " + sellerUser.getMoney() + " after a credit their file refused: the store serves a "
                        + "payment it never wrote, and it is gone at the next start");
    }

    @Test
    public void aSellWhoseCreditLandsStillTakesTheDiamond() throws Throwable {
        final PlayerMock seller = server.addPlayer("sellCreditTaken");
        final User sellerUser = ess.getUser(seller);
        TestTeardown.awaitSettled(server, "the join flow to finish");
        while (seller.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        seller.getInventory().addItem(new ItemStack(Material.DIAMOND));
        sellerUser.setMoney(BigDecimal.ZERO);
        EssenceConfiguration.flushPendingWrites();

        sellDiamond(seller);

        assertEquals(0, diamonds(seller),
                "the control case sold the diamond below the cap and the inventory still holds " + diamonds(seller)
                        + ", so a restore that returns every stack would pass the refused case while breaking this one");
        assertEquals(0, sellerUser.getMoney().compareTo(new BigDecimal("200")),
                "the control case credits the diamond's default worth (200), and it reads " + sellerUser.getMoney());
    }

    /** How many diamonds the player is holding, dropped stacks excluded — the count is what a restore can be checked on. */
    private static int diamonds(final PlayerMock player) {
        int count = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.DIAMOND) {
                count += stack.getAmount();
            }
        }
        return count;
    }

    private static void sellDiamond(final PlayerMock player) throws Exception {
        final Commandsell command = new Commandsell();
        command.setEssence(ess);
        command.run(server, ess.getUser(player), "sell", new String[]{"diamond"});
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Stands a directory where the player's data file goes, so every write to it is refused. */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
    }
}
