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
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code sendToJail} hands its caller a future that says whether the player was jailed, and the offline branch of that
 * method never finishes it: the cell is written and the method returns, leaving a future no code path completes. A
 * caller awaiting it waits for a word that never arrives, and the refusal of the write underneath is not answered
 * through the future either - it escapes the method as an {@code IllegalStateException}.
 *
 * <p>The online branch is not silent for the same reason: it finishes the future through the teleport's own
 * continuation, which is why only an offline player's jailing had nothing to report.</p>
 *
 * <p>The refusal is scripted through the disk, the way {@code UserDataIgnoreWriteTest} does it: a directory stands
 * where the player's data file goes, so every write to it is refused. Nothing here stubs the save.</p>
 */
public class JailOfflineSendCompletesTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("jailOfflineWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        ess.getJails().setJail("cell", new Location(world, 10.5, 64, 10.5));
    }

    @AfterAll
    public static void tearDown() {
        // TESTING stays set across the unmock: Essence#onDisable asks a provider for the server state unless TESTING
        // short-circuits it, and the provider is gone by then.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void anOfflineJailingFinishesTheFutureItWasGiven() throws Exception {
        final User user = offlineUser("jailOfflineServed");
        final CompletableFuture<Boolean> future = new CompletableFuture<>();

        ess.getJails().sendToJail(user, "cell", future);

        assertTrue(future.isDone(), "sendToJail returned for a player who was offline without finishing the future it"
                + " was given; the caller's continuation never runs, so nothing downstream of this jailing ever"
                + " learns whether it happened");
        assertTrue(future.getNow(false), "the offline jailing was reported as unsuccessful to the caller: the cell was"
                + " written to the player's data and nothing else failed");
        assertEquals("cell", user.getJail(), "the jail the future answered for is not the cell the store is serving");
    }

    @Test
    public void aRefusedOfflineJailingIsAnsweredThroughTheFuture() throws Exception {
        final User user = offlineUser("jailOfflineRefused");
        final File file = userFile(user);
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        replaceWithDirectory(file);
        boolean escaped = false;
        try {
            ess.getJails().sendToJail(user, "cell", future);
        } catch (final IllegalStateException ex) {
            escaped = true;
        } finally {
            restoreFile(file);
        }

        assertFalse(escaped, "the refusal of the player's data file escaped sendToJail as a thrown exception: the"
                + " caller documented to read the future is handed an unwrapped unchecked throw instead, and the"
                + " future it passed in is never finished");
        assertTrue(future.isCompletedExceptionally(), "the write was refused and the future was left unfinished, so"
                + " the caller is still waiting for an answer that no code path will give it");
        final String held = user.getJail();
        assertTrue(held == null || held.isEmpty(), "the store is serving the jail '" + held + "' that the file refused"
                + " to write");
    }

    private static User offlineUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        player.disconnect();
        TestTeardown.awaitSettled(server, "the quit flow of " + name);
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
