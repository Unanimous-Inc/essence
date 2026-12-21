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
import dev.essence.core.Settings;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /give} honours the nodes its own entry in {@code plugin.yml} documents for it.
 *
 * <p>With {@code permission-based-item-spawn} on, {@code /give} used to ask {@code User#canSpawnItem}, which reads the
 * nodes {@code /item} documents - {@code essence.itemspawn.item-all} and {@code essence.itemspawn.item-<name>}. The
 * two nodes {@code plugin.yml} documents for {@code /give} itself, {@code essence.give.item-all} and
 * {@code essence.give.item-<name>}, were read by nothing, so an operator who granted exactly what the documentation
 * named got every {@code /give} refused with {@code cantSpawnItem} while {@code /item} worked for the same player.</p>
 *
 * <p>The second half of the case is the guard: a player holding neither family is still refused, so the fix cannot be
 * "permission-based-item-spawn stops applying to /give".</p>
 */
public class GiveDocumentedNodesTest {

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        final Settings settings = (Settings) ess.getSettings();
        settings.getConfig().setProperty("permission-based-item-spawn", true);
        assertTrue(settings.getConfig().writeNow("permission-based-item-spawn for the /give case"),
                "the case could not turn permission-based-item-spawn on, so it would prove nothing");
        settings.reloadConfig();
        assertTrue(settings.permissionBasedItemSpawn(),
                "permission-based-item-spawn is still off after the write, so the case would prove nothing");
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void aPlayerHoldingTheDocumentedGiveNodeIsGivenTheItem() {
        final boolean wasTesting = Essence.TESTING;
        // isAuthorized answers false for every node while TESTING is set, so the permission this case is about cannot
        // be exercised as permitted until it is cleared.
        Essence.TESTING = false;
        try {
            final PlayerMock holder = server.addPlayer("giveHolder");
            holder.addAttachment(ess, "essence.give", true);
            holder.addAttachment(ess, "essence.give.item-all", true);
            holder.getInventory().clear();

            assertTrue(server.dispatchCommand(holder, "give giveHolder stone 1"),
                    "the server does not know /give");
            assertTrue(holder.getInventory().contains(Material.STONE),
                    "/give refused a player holding essence.give.item-all, the node plugin.yml documents for it");

            final PlayerMock plain = server.addPlayer("givePlain");
            plain.addAttachment(ess, "essence.give", true);
            plain.getInventory().clear();

            server.dispatchCommand(plain, "give givePlain stone 1");
            assertFalse(plain.getInventory().contains(Material.STONE),
                    "a player holding neither essence.give.item-all nor essence.itemspawn.item-all was given the item");
        } finally {
            Essence.TESTING = wasTesting;
        }
    }
}
