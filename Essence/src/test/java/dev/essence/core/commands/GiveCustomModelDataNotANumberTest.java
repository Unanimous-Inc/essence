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
 * {@code MetaItemStack#addStringMeta} parses the {@code custom-model-data} value with a bare
 * {@code Integer.parseInt}, so a word that is not a number leaves the command as a raw
 * {@code NumberFormatException}: the dispatcher answers with its internal-error line and Essence files a crash report
 * for a typo, and the sender has no idea which argument was wrong.
 *
 * <p>A value the command cannot read is the command's own number refusal: {@code invalidNumber}, the key
 * {@code MobData} and the enchantment level already answer with, and nothing is given.</p>
 */
public class GiveCustomModelDataNotANumberTest {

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

    /** A custom-model-data value that is not a number refuses the give with {@code invalidNumber}. */
    @Test
    public void aNonNumericCustomModelDataIsRefusedAndGivesNothing() throws Exception {
        final PlayerMock target = server.addPlayer("giveCmdTarget");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final Commandgive command = new Commandgive();
        command.setEssence(ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(server, console, "give",
                        new String[] {target.getName(), "diamond_sword", "1", "custom-model-data:abc"}),
                "/give " + target.getName() + " diamond_sword 1 custom-model-data:abc left the command as a raw "
                        + "NumberFormatException: the dispatcher reports an internal error and files a crash report "
                        + "for a typo, and the operator is told nothing about the value they typed");
        assertEquals("invalidNumber", thrown.getTlKey(),
                "the refusal names the number it could not read rather than reaching the dispatcher as a crash");
        assertNull(swordOf(target),
                "the refused give still put a sword into the target's inventory");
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
