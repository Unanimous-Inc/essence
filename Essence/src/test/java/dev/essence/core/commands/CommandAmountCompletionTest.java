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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.utils.MaterialUtil;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the amount argument of {@code /give}, {@code /item} and {@code /worth} completes from the
 * item typed before it, and not from the hardcoded {@code "1"}, {@code "64"} pair those three commands
 * shared: a tool used to be offered 64, an ender pearl 64 instead of 16, and an unrecognised item threw
 * out of the completer.
 */
public class CommandAmountCompletionTest {

    private static ServerMock server;
    private static Essence ess;
    private static CommandSource source;
    private static User user;
    private static Commandgive give;
    private static Commanditem itemCommand;
    private static Commandworth worth;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        assertNotNull(ess.getItemDb(), "the item database did not load, so no completion could resolve an item");

        source = new CommandSource(ess, server.getConsoleSender());
        final PlayerMock player = server.addPlayer("Steve");
        user = ess.getUser(player);

        give = new Commandgive();
        give.setEssence(ess);
        itemCommand = new Commanditem();
        itemCommand.setEssence(ess);
        worth = new Commandworth();
        worth.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    /** A stackable item keeps 64, and keeps the 1 suggestion the old stub always had. */
    @Test
    public void stackableItemOffersItsStackSize() {
        for (final List<String> completion : amountCompletionsFor("diamond")) {
            assertTrue(completion.contains("64"), "diamond should complete 64, got " + completion);
            assertTrue(completion.contains("1"), "the 1 suggestion must stay, got " + completion);
        }
    }

    /** An item worth 16 per stack gets 16, where the old stub offered 64. */
    @Test
    public void partlyStackableItemOffersItsOwnSize() {
        for (final List<String> completion : amountCompletionsFor("ender_pearl")) {
            assertFalse(completion.contains("64"), "ender_pearl stacks to 16, got " + completion);
            assertTrue(completion.contains("16"), "ender_pearl should complete 16, got " + completion);
        }
    }

    /** Nothing that stacks to 1 is ever offered 64. */
    @Test
    public void singleStackItemDoesNotOfferAStackSize() {
        for (final List<String> completion : amountCompletionsFor("water_bucket")) {
            assertFalse(completion.contains("64"), "water_bucket stacks to 1, got " + completion);
            assertEquals(Collections.singletonList("1"), completion);
        }
    }

    /** An item the database cannot resolve keeps the vanilla fallback and does not throw. */
    @Test
    public void unresolvableItemFallsBackWithoutThrowing() {
        for (final List<String> completion : amountCompletionsFor("essence_no_such_item")) {
            assertEquals(Arrays.asList("1", "64"), completion);
        }
    }

    /** The helper behind the completions answers the stack size, and keeps 64 when there is no item. */
    @Test
    public void helperFallsBackToTheVanillaDefault() {
        assertEquals(MaterialUtil.DEFAULT_MAX_STACK_SIZE, MaterialUtil.getMaxStackSize(null));
        assertEquals(64, MaterialUtil.getMaxStackSize(new ItemStack(Material.DIAMOND)));
        assertEquals(1, MaterialUtil.getMaxStackSize(new ItemStack(Material.WATER_BUCKET)));
    }

    /** The amount completions of every command that has one, for the given item argument. */
    private static List<List<String>> amountCompletionsFor(final String itemArg) {
        final List<List<String>> completions = new ArrayList<>();
        completions.add(give.getTabCompleteOptions(server, source, "give", new String[]{"Steve", itemArg, ""}));
        completions.add(itemCommand.getTabCompleteOptions(server, user, "item", new String[]{itemArg, ""}));
        completions.add(worth.getTabCompleteOptions(server, user, "worth", new String[]{itemArg, ""}));
        completions.add(worth.getTabCompleteOptions(server, source, "worth", new String[]{itemArg, ""}));
        return completions;
    }
}
