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
import dev.essence.core.Enchantments;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code MetaItemStack#parseEnchantmentStrings} read a level it could not parse as the same {@code -1} sentinel a
 * bare enchantment name uses, so {@code sharpness:ten} was clamped to the enchantment's maximum and the sword went out
 * with Sharpness V while the sender read the ordinary give line.
 *
 * <p>A level that is not a number is refused with {@code invalidNumber}; a bare enchantment name with no level still
 * means the maximum, and the two must not collapse into the same answer.</p>
 */
public class GiveEnchantLevelNotANumberTest {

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
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A level that is not a number refuses the give instead of applying the enchantment at its maximum. */
    @Test
    public void aNonNumericEnchantLevelIsRefusedAndGivesNothing() throws Exception {
        final PlayerMock target = server.addPlayer("giveEnchantTarget");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final Commandgive command = new Commandgive();
        command.setEssence(ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(server, console, "give",
                        new String[] {target.getName(), "diamond_sword", "1", "sharpness:ten"}),
                "/give " + target.getName() + " diamond_sword 1 sharpness:ten was accepted: the word was dropped and "
                        + "the sword went out with the enchantment at its maximum while the operator believes the "
                        + "level they typed was applied");
        assertEquals("invalidNumber", thrown.getTlKey(),
                "the refusal names the number it could not read rather than a usage line");
        assertNull(swordOf(target),
                "the refused give still put a sword into the target's inventory");
    }

    /** The control: a bare enchantment name with no level still applies at the maximum. */
    @Test
    public void aBareEnchantmentStillAppliesAtItsMaxLevel() throws Exception {
        final PlayerMock target = server.addPlayer("giveEnchantBare");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final Commandgive command = new Commandgive();
        command.setEssence(ess);

        command.run(server, console, "give", new String[] {target.getName(), "diamond_sword", "1", "sharpness"});

        final Enchantment sharpness = Enchantments.getByName("sharpness");
        final ItemStack given = swordOf(target);
        assertEquals(Material.DIAMOND_SWORD, given == null ? Material.AIR : given.getType(),
                "the bare-name give did not hand over the sword, so this case cannot show what the level means");
        assertEquals(sharpness.getMaxLevel(), given.getItemMeta().getEnchantLevel(sharpness),
                "a bare enchantment name no longer applies at the maximum level, so the no-level form is lost");
    }

    /** The diamond sword in the player's inventory, or null when none was given. */
    private static ItemStack swordOf(final PlayerMock player) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.DIAMOND_SWORD) {
                return item;
            }
        }
        return null;
    }
}
