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
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /spawner <mob> <delay>} without {@code essence.spawner.delay}: the delay was dropped without a word, the
 * spawner was written with the default, and `setSpawner` announced the spawner as set — so the admin believes the delay
 * they typed is in the block.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandSpawnerDelayTest {

    /** The node that lets the sender set a spawner for this mob at all. */
    private static final String MOB_NODE = "essence.spawner.zombie";

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("spawnerDelayWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aDelayTheSenderCannotSetIsRefusedBeforeTheBlockIsWritten() throws Exception {
        final PlayerMock player = this.server.addPlayer("spawnerSender");
        // Yaw 180 faces -z, so the spawner below is the block the player is looking at.
        player.teleport(new Location(this.world, 0.5, 64.0, 0.5, 180.0f, 0.0f));
        final Block block = this.world.getBlockAt(0, 64, -3);
        block.setType(Material.SPAWNER);
        final User user = this.ess.getUser(player);
        this.drain(player);

        final Commandspawner command = new Commandspawner();
        command.setEssence(this.ess);
        final PermissionAttachment granted = player.addAttachment(this.ess, MOB_NODE, true);
        final boolean testing = Essence.TESTING;
        final TranslatableException thrown;
        try {
            Essence.TESTING = false;
            thrown = assertThrows(TranslatableException.class,
                    () -> command.run(this.server, user, "spawner", new String[]{"zombie", "20"}),
                    "/spawner zombie 20 without essence.spawner.delay dropped the delay and announced the spawner as set");
        } finally {
            Essence.TESTING = testing;
            granted.remove();
        }

        assertEquals(this.expected("noPerm", "essence.spawner.delay"), plain(thrown.getMessage()));
        assertEquals(Material.SPAWNER, block.getType(), "the refused /spawner changed the block anyway");
        final CreatureSpawner spawner = (CreatureSpawner) block.getState();
        assertEquals(0, spawner.getDelay(), "the refused /spawner wrote a delay the sender was not allowed to set");
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
