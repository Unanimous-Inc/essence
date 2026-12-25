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
 * {@code MetaItemStack} parses a leather-armour hex colour with unguarded {@code substring} calls and
 * {@code Integer.valueOf(..., 16)}, so a hex shorter than six digits — or one whose digits are not hex — leaves the
 * command as a raw runtime exception: the dispatcher answers with its internal-error line and Essence files a crash
 * report for a typo, and the sender is told nothing about the colour.
 *
 * <p>A colour the command cannot read is the command's own number refusal, and nothing is given.</p>
 */
public class GiveLeatherColourHexNotANumberTest {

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

    /** A hex colour too short to be a colour refuses the give with {@code invalidNumber}. */
    @Test
    public void aShortHexColourIsRefusedAndGivesNothing() throws Exception {
        final PlayerMock target = server.addPlayer("giveLeatherHexTarget");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final Commandgive command = new Commandgive();
        command.setEssence(ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(server, console, "give",
                        new String[] {target.getName(), "leather_helmet", "1", "color:#12"}),
                "/give " + target.getName() + " leather_helmet 1 color:#12 left the command as a raw runtime "
                        + "exception: the dispatcher reports an internal error and files a crash report for a typo, "
                        + "and the operator is told nothing about the colour they typed");
        assertEquals("invalidNumber", thrown.getTlKey(),
                "the refusal names the colour value it could not read rather than reaching the dispatcher as a crash");
        assertNull(helmetOf(target),
                "the refused give still put a helmet into the target's inventory");
    }

    /** The leather helmet in the player's inventory, or null when none was given. */
    private static ItemStack helmetOf(final PlayerMock player) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.LEATHER_HELMET) {
                return item;
            }
        }
        return null;
    }
}
