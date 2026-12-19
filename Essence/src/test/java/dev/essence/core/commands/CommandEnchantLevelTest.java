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

import dev.essence.core.Enchantments;
import dev.essence.core.Essence;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /enchant <name> <level>} applies the level and then answers from the level the player typed, never from the
 * item: the item's own meta refuses a level outside the enchantment's range unless the sender holds
 * {@code essence.enchantments.allowunsafe}, and it says so by returning {@code false} rather than by throwing. So a
 * level the item will not take — a negative one, or one past the maximum — was answered with
 * <em>The enchantment has been applied to your item in hand</em> while the item carried nothing.
 * These cases read the item's meta, not the message alone.
 */
public class CommandEnchantLevelTest {

    private static ServerMock server;
    private static Essence ess;
    private static Commandenchant enchant;
    private static Enchantment sharpness;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("enchantWorld");
        enchant = new Commandenchant();
        enchant.setEssence(ess);
        sharpness = Enchantments.getByName("sharpness");
        assertNotNull(sharpness, "the server has no sharpness enchantment, so no case here names the one it enchants");
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static PlayerMock newPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        drain(player);
        return player;
    }

    /** Drives {@code /enchant sharpness <level>} with TESTING off and the one node the run path checks. */
    private static Exception attempt(final PlayerMock player, final String level) throws Exception {
        final PermissionAttachment node = player.addAttachment(ess, "essence.enchantments.sharpness", true);
        try {
            Essence.TESTING = false;
            try {
                enchant.run(server, ess.getUser(player), "enchant", new String[]{"sharpness", level});
                return null;
            } catch (final Exception refused) {
                return refused;
            }
        } finally {
            Essence.TESTING = true;
            node.remove();
        }
    }

    private static ItemStack sword(final PlayerMock player) {
        return player.getInventory().getItemInMainHand();
    }

    private static List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    @Test
    public void aNegativeLevelIsRefusedInsteadOfReportedAsApplied() throws Exception {
        final PlayerMock player = newPlayer("enchantNegativeLevel");

        final Exception refused = attempt(player, "-1");

        final List<String> told = drain(player);
        assertTrue(refused instanceof TranslatableException,
                "the player asked for Sharpness at level -1 and was answered with " + told + " while the item carries "
                        + "no Sharpness: the level the item refused was never read back, so the command reported an "
                        + "enchantment nobody received");
        assertEquals(0, sword(player).getEnchantmentLevel(sharpness),
                "the item was left unenchanted, so nothing was applied and nothing was refused");
    }

    @Test
    public void aLevelPastTheMaximumIsRefusedInsteadOfReportedAsApplied() throws Exception {
        final PlayerMock player = newPlayer("enchantAboveMaxLevel");
        final int pastTheMaximum = sharpness.getMaxLevel() + 1;

        final Exception refused = attempt(player, String.valueOf(pastTheMaximum));

        final List<String> told = drain(player);
        assertTrue(refused instanceof TranslatableException,
                "the player asked for Sharpness at level " + pastTheMaximum + ", past the maximum of "
                        + sharpness.getMaxLevel() + ", and was answered with " + told + " while the item carries no "
                        + "Sharpness at that level");
        assertEquals(0, sword(player).getEnchantmentLevel(sharpness),
                "the item kept no Sharpness, so the level it refused was answered as though it had been applied");
    }

    /** The control: a level inside the range is applied and answered, so the cases above refuse a level and not a kit. */
    @Test
    public void aLevelInsideTheRangeIsAppliedAndAnswered() throws Exception {
        final PlayerMock player = newPlayer("enchantWithinRange");

        final Exception refused = attempt(player, "2");

        final List<String> told = drain(player);
        assertNull(refused, "a level inside the enchantment's range was refused: " + told);
        assertEquals(2, sword(player).getEnchantmentLevel(sharpness),
                "the item did not take the level the player was told had been applied");
    }
}
