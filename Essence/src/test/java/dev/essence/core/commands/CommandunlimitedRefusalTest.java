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
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /unlimited} grants a player the right to spawn an item without limit — the widest thing a store setter hands
 * out — and it did that three ways before the file had agreed to anything: {@code setUnlimited} ended in
 * {@code config.save()}, the queued write that only logs a refusal; the command put a stack of the item in the
 * player's inventory; and both players were told the grant was on.
 *
 * <p>So a refused write left a player holding an unlimited grant and the stack that came with it for the rest of the
 * session, with nothing on the server to say the grant was never kept. The disk is refused by standing a directory
 * where the user file goes, never by stubbing the save.</p>
 */
public class CommandunlimitedRefusalTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("unlimitedRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void anUnlimitedGrantTheFileRefusesIsNotServed() throws Exception {
        final PlayerMock player = server.addPlayer("unlimitedRefused");
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save to land at " + userFile(user));
        user.cleanup();
        drainMessages(player);

        final File file = userFile(user);
        replaceWithDirectory(file);
        String refusal = "none";
        try {
            final Commandunlimited command = new Commandunlimited();
            command.setEssence(ess);
            command.run(server, user, "unlimited", new String[] {"diamond"});
        } catch (final TranslatableException refused) {
            refusal = refused.getTlKey();
        } finally {
            restoreFile(file);
        }

        assertFalse(user.hasUnlimited(new ItemStack(Material.DIAMOND)),
                "the store is serving an unlimited grant the file refused, so the player spawns diamonds for the rest "
                        + "of the session and loses the grant at the next start; the run answered " + refusal);
        assertFalse(player.getInventory().contains(Material.DIAMOND),
                "the player was handed a stack of the item by a grant their file refused, so the item is theirs whether "
                        + "or not the grant was ever kept");
        assertEquals("errorWithMessage", refusal,
                "the refused grant was not answered with the refusal the command family already uses for a store that "
                        + "will not take the write; the run answered " + refusal);
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Stands a directory where the player's data file goes, so every write to it is refused. */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
    }
}
