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
package dev.essence.core;

import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /powertool} attaches a command that the server then runs for the player on every click of that item, and it
 * answers "attached" as soon as the store takes it. So the store has to be able to say no: the same command family
 * already catches {@code IllegalStateException} from {@code setPowerToolsEnabled}, and {@code setPowertool} ended with
 * {@code config.save()}, the queued write that only logs a refusal.
 *
 * <p>The case refuses the disk rather than stubbing the save, and what it asserts is what the store <em>serves
 * afterwards</em> — the previous list, not the one the file would not keep.</p>
 */
public class UserDataPowertoolWriteTest {

    private static final String PREVIOUS = "/give {player} stone";
    private static final String REFUSED = "/op {player}";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("powertoolWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPowertoolTheFileRefusesIsNotServed() {
        final User user = newUser("powertoolRefused");
        user.setPowertool(new ItemStack(Material.DIAMOND_SWORD), Collections.singletonList(PREVIOUS));
        assertEquals(Collections.singletonList(PREVIOUS), user.getPowertool(Material.DIAMOND_SWORD),
                "the fixture's first attach did not reach the store, so this case proves nothing");

        final File file = userFile(user);
        replaceWithDirectory(file);
        boolean refused = false;
        try {
            user.setPowertool(new ItemStack(Material.DIAMOND_SWORD), Collections.singletonList(REFUSED));
        } catch (final IllegalStateException expected) {
            refused = true;
        } finally {
            restoreFile(file);
        }

        final List<String> served = user.getPowertool(Material.DIAMOND_SWORD);
        assertEquals(Collections.singletonList(PREVIOUS), served,
                "the store is serving the powertool the file refused (" + served + "), and /powertool told the player "
                        + "it had been attached: the list runs on every click until the next restart, the write that "
                        + "would have kept it never happened (the store refused it: " + refused + ")");
        assertTrue(refused,
                "the store took a powertool the file would not keep and answered as though it had stored it");
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        user.cleanup();
        return user;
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
