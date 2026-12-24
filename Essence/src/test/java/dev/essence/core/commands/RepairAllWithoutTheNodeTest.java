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
import dev.essence.core.utils.MaterialUtil;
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
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /repair all} by a player holding {@code essence.repair} but not {@code essence.repair.all} used to fall into
 * the first branch — its condition carried {@code !user.isAuthorized("essence.repair.all")} — so it repaired the held
 * item, charged for it and answered with the hand-repair line: a success sentence after the player asked for
 * everything, with nothing saying only one item was touched.
 *
 * <p>The command no longer reads that clause as a reason to repair the hand: the missing node refuses the word, the
 * hand keeps its damage and no line says an item was repaired.</p>
 */
public class RepairAllWithoutTheNodeTest {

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

    /** {@code /repair all} without {@code essence.repair.all} is refused and the held item keeps its damage. */
    @Test
    public void anAllRepairWithoutTheNodeIsRefusedAndLeavesTheHandAlone() throws Exception {
        final PlayerMock player = server.addPlayer("repairAllSender");
        final User user = ess.getUser(player);
        final ItemStack pick = new ItemStack(Material.DIAMOND_PICKAXE);
        pick.setDurability((short) 50);
        player.getInventory().setItemInMainHand(pick);
        player.addAttachment(ess, "essence.repair", true);
        while (player.nextMessage() != null) {
            continue;
        }

        final Commandrepair command = new Commandrepair();
        command.setEssence(ess);

        Essence.TESTING = false;
        try {
            final TranslatableException thrown = assertThrows(TranslatableException.class,
                    () -> command.run(server, user, "repair", new String[] {"all"}),
                    "/repair all by a player without essence.repair.all was accepted: the command repaired the hand "
                            + "and answered as though the request had been carried out, so the player believes every "
                            + "item was repaired");
            assertEquals("noPerm", thrown.getTlKey(),
                    "the refusal names the missing node, not a usage error: the player asked for a form the command "
                            + "knows and the permission is what is missing");
            assertEquals(50, MaterialUtil.getDamage(pick),
                    "the held item's damage changed from 50 to " + MaterialUtil.getDamage(pick)
                            + ": the refused /repair all repaired the hand anyway");
        } finally {
            Essence.TESTING = true;
        }
    }
}
