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
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /clearinventory <player>} tells the player whose inventory it emptied.
 *
 * <p>{@code Commandclearinventory#clearHandler} answers the sender at every step — {@code inventoryClearingAllItems},
 * {@code inventoryClearingStack}, {@code inventoryClearFail} — and sends the player whose items it removed nothing at
 * all. Their items are gone and, when the count is a small one, the hotbar they look at does not obviously say why.</p>
 *
 * <p>The case proves the run happened before it asserts the sentence: the target is told nothing today, so an
 * assertion about the reply alone could pass on a fixture that never cleared anything. {@code Essence.TESTING} is
 * cleared around the dispatch, because the TESTING override makes every authorization fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ClearinventoryTellsTheClearedPlayerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("clearTellsWorld");

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void clearTesting() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void theClearedPlayerIsToldWhoClearedTheirInventory() {
        final PlayerMock staffer = this.player("clearStaffer");
        this.grant(staffer, "essence.clearinventory");
        this.grant(staffer, "essence.clearinventory.others");
        final PlayerMock target = this.player("clearTarget");
        target.getInventory().addItem(new ItemStack(Material.STONE, 5));
        this.drain(staffer);
        this.drain(target);

        this.server.dispatchCommand(staffer, "clearinventory " + target.getName());

        final String toStaffer = this.drain(staffer);
        assertEquals(0, this.count(target, Material.STONE),
                "the staffer's /clearinventory removed nothing, so this case cannot show what the emptied player is"
                        + " told; the staffer was told: [" + toStaffer + "]");
        final String toTarget = this.drain(target);
        assertTrue(toTarget.contains("clearStaffer cleared your inventory"),
                "a player whose inventory a staffer emptied was told nothing at all: every reply goes to the sender,"
                        + " so the player finds the items gone with no word about who took them or why. The player was"
                        + " told: [" + toTarget + "]");
    }

    private int count(final PlayerMock player, final Material material) {
        int total = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private PlayerMock player(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.setGameMode(GameMode.SURVIVAL);
        player.teleport(new Location(this.world, 4.5, 64.0, 4.5));
        return player;
    }

    private void grant(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
