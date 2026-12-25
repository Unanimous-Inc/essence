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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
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
 * {@code MetaItemStack#addStringMeta} reads a firework's {@code power} value as 0 whenever the value is not a number,
 * so {@code power:abc} hands over a rocket with no flight and prints the ordinary give success: the operator believes
 * the power they typed took effect.
 *
 * <p>A power the command cannot read is the command's own number refusal, and nothing is given.</p>
 */
public class GiveFireworkPowerNotANumberTest {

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

    /** A power that is not a number refuses the give with {@code invalidNumber}. */
    @Test
    public void aNonNumericFireworkPowerIsRefusedAndGivesNothing() throws Exception {
        final PlayerMock target = server.addPlayer("giveFireworkPowerTarget");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final Commandgive command = new Commandgive();
        command.setEssence(ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(server, console, "give",
                        new String[] {target.getName(), "firework_rocket", "1", "power:abc"}),
                "/give " + target.getName() + " firework_rocket 1 power:abc was accepted: the word was dropped and the "
                        + "rocket went out at power 0 while the operator believes the power they typed was applied");
        assertEquals("invalidNumber", thrown.getTlKey(),
                "the refusal names the number it could not read rather than a usage line");
        assertNull(rocketOf(target),
                "the refused give still put a rocket into the target's inventory");
    }

    /** The firework rocket in the player's inventory, or null when none was given. */
    private static ItemStack rocketOf(final PlayerMock player) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.FIREWORK_ROCKET) {
                return item;
            }
        }
        return null;
    }
}
