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
package dev.essence.core.gui;

import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the block bookkeeping of the sign prompt: a prompt stands on a real sign, so whatever it replaced has to
 * come back, including the block a second prompt displaced when the first one was never answered.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SignInputSupportTest {

    private static final String WORLD = "signWorld";

    private ServerMock server;
    private World world;
    private PlayerMock player;

    @BeforeAll
    public void loadServer() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld(WORLD);
        this.player = this.server.addPlayer("Signer");
    }

    @AfterAll
    public void unloadServer() {
        SignInputSupport.restoreAll();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    public void aSecondPromptPutsBackTheBlockTheFirstOneTook() {
        final Block first = this.world.getBlockAt(new Location(this.world, 8, 66, 8));
        final Block second = this.world.getBlockAt(new Location(this.world, 8, 66, 10));
        first.setType(Material.STONE);
        second.setType(Material.DIRT);

        SignInputSupport.open(this.player, "name", "/warp", first.getLocation());
        assertEquals(Material.OAK_SIGN, first.getType(), "the prompt stands on a sign the client can edit");

        // A player answers nothing and starts a second prompt from another menu row, a couple of blocks away.
        SignInputSupport.open(this.player, "amount", "/eco give", second.getLocation());
        assertEquals(Material.OAK_SIGN, second.getType(), "the second prompt stands on a sign of its own");

        SignInputSupport.restore(this.player);

        assertEquals(Material.STONE, first.getType(), "the block the first prompt took is put back");
        assertEquals(Material.DIRT, second.getType(), "and so is the block the second one took");
    }
}
