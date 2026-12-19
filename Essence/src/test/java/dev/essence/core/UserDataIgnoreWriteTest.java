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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /ignore} writes the list of players a player does not hear from, and answers "ignoring X" the moment the store
 * takes it — after the write, which is the right order and the opposite of {@code /powertool}'s. The store could not say
 * no: {@code setIgnoredPlayer} ended with {@code config.save()}, the queued write that only logs a refusal.
 *
 * <p>Both directions are pinned, because an ignore and an un-ignore fail differently: a refused ignore leaves a player
 * hearing someone they asked not to, and a refused un-ignore leaves them silenced by someone they asked to hear. The
 * disk is refused by standing a directory where the user file goes, never by stubbing the save.</p>
 */
public class UserDataIgnoreWriteTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("ignoreWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void anIgnoreTheFileRefusesIsNotServed() {
        final User user = newUser("ignoreRefused");
        final User other = newUser("ignoreTarget");
        final File file = userFile(user);
        replaceWithDirectory(file);
        boolean refused = false;
        try {
            user.setIgnoredPlayer(other, true);
        } catch (final IllegalStateException expected) {
            refused = true;
        } finally {
            restoreFile(file);
        }

        assertFalse(user.isIgnoredPlayer(other),
                "the store is serving an ignore the file refused, and /ignore told the player they were ignoring "
                        + other.getName() + ": the next start knows nothing about it (the store refused it: " + refused
                        + ")");
        assertTrue(refused, "the store took an ignore the file would not keep and answered as though it had stored it");
    }

    @Test
    public void anUnignoreTheFileRefusesLeavesThePlayerIgnored() {
        final User user = newUser("unignoreRefused");
        final User other = newUser("unignoreTarget");
        user.setIgnoredPlayer(other, true);
        assertTrue(user.isIgnoredPlayer(other), "the fixture's ignore did not reach the store, so this case proves nothing");

        final File file = userFile(user);
        replaceWithDirectory(file);
        boolean refused = false;
        try {
            user.setIgnoredPlayer(other, false);
        } catch (final IllegalStateException expected) {
            refused = true;
        } finally {
            restoreFile(file);
        }

        assertTrue(user.isIgnoredPlayer(other),
                "the store released an un-ignore the file refused, so the player is half-released: their file still "
                        + "holds the ignore and the next start will silence " + other.getName() + " again (the store "
                        + "refused it: " + refused + ")");
        assertTrue(refused, "the store took an un-ignore the file would not keep and answered as though it had stored it");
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
