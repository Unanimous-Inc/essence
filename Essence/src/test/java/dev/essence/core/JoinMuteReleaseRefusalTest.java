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
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The join listener opens a save transaction, releases a mute that expired while the player was away, and closes the
 * transaction — with no {@code try}/{@code finally} between the two — and only then calls {@code joinFlow}.
 *
 * <p>{@code User#checkMuteTimeout} writes through {@code setMuteTimeout}, {@code setMuted} and {@code setMuteReason},
 * all three of which throw when the file refuses. A player whose mute expired and whose user file refuses that write
 * therefore leaves the listener on an {@code IllegalStateException}: the transaction stays open, so
 * {@link EssenceConfiguration#save()} drops every write the session queues until the next start, <em>and</em>
 * {@code joinFlow} never runs at all — no fly or vanish restore, no mail notice, no login record. The player joins into
 * a session that keeps nothing and whose join never finished, and is told nothing.
 *
 * <p>The mute itself is still on and the store still serves it, which is the honest part; what this case is about is
 * the join around it. The disk is refused by standing a directory where the user file goes.</p>
 */
public class JoinMuteReleaseRefusalTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("joinMuteRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aMuteTheFileRefusesToReleaseAtJoinStillLetsTheJoinFinish() {
        final User user = cachedUser("joinMuteRefused");
        final EssenceConfiguration config = configOf(user);
        user.setLastAccountName("PreviousAccountName");
        user.setMuteState(true, "an expired silence", System.currentTimeMillis() - 60000L);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(user.isMuted() && user.getMuteTimeout() > 0,
                "the fixture's expired mute never reached the store, so this case proves nothing");

        replaceWithDirectory(userFile(user));
        try {
            try {
                server.getPluginManager().callEvent(new PlayerJoinEvent(user.getBase(), "joinMuteRefused joined"));
                TestTeardown.awaitSettled(server, "the join flow of " + user.getName() + " to finish");
            } catch (final RuntimeException escaped) {
                // The join listener runs off the calling thread here and the harness wraps what it throws, so the
                // refusal arrives as a runtime exception of the harness's own type: the assertions below are what this
                // case is about, not which wrapper the throw landed in.
            }
        } finally {
            restoreFile(userFile(user));
        }

        assertEquals("joinMuteRefused", user.getLastAccountName(),
                "the join flow never ran: releasing the expired mute threw out of the listener before joinFlow was "
                        + "called, so the player joined without a fly or vanish restore, a mail notice or a login "
                        + "record, and nothing said so");
        assertFalse(config.isTransaction(),
                "the join listener left its save transaction open when the mute release was refused, so every write "
                        + "this session queues is dropped until the next start");
        assertTrue(user.isMuted(),
                "the mute the file refused is served as released: the player can talk now and is silenced again at "
                        + "the next start");
    }

    private static User cachedUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        return user;
    }

    private static EssenceConfiguration configOf(final User user) {
        try {
            final Field userConfig = UserData.class.getDeclaredField("config");
            userConfig.setAccessible(true);
            return (EssenceConfiguration) userConfig.get(user);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("UserData no longer keeps its configuration in a config field, so the save "
                    + "transaction of a player cannot be read", ex);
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
