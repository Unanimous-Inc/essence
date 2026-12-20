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

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.player.PlayerMoveEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code EssencePlayerListener#onPlayerMove} is an {@code ignoreCancelled = true} handler, and its AFK bookkeeping has
 * nothing to do with whether the move it carries was allowed. On a server with a region or anti-cheat plugin, moves are
 * cancelled all day — every step into a protected claim, every server-side correction — so a player who is walking
 * around never has a single move counted as activity: {@code lastActivity} stops moving, the player turns AFK at the
 * auto-afk timeout and, with {@code auto-afk-kick}, is kicked while sitting at the keyboard.
 *
 * <p>The two cases are the control and the defect: the same move clears AFK when nothing refuses it, and has to clear
 * it when something does. The event is fired directly, so no other plugin is needed to cancel it.</p>
 */
public class AfkMoveCancelledTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        world = server.addSimpleWorld("afkMoveWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aMoveNothingRefusesClearsAfk() {
        final User user = afkUser("afkMoveAllowed");

        server.getPluginManager().callEvent(move(user, false));

        assertFalse(user.isAfk(),
                "a player who just walked is still away, so this fixture cannot prove anything about a refused move");
    }

    @Test
    public void aMoveAnotherPluginRefusesStillCountsAsActivity() {
        final User user = afkUser("afkMoveRefused");

        server.getPluginManager().callEvent(move(user, true));

        assertFalse(user.isAfk(),
                "a move another plugin refused was not counted as activity, so a player walking inside a claim or "
                        + "under an anti-cheat still turns away at the timeout and is kicked from the keyboard they are "
                        + "sitting at");
    }

    private static User afkUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        // The join flow lands off the calling thread and clears the away flag as part of its activity bookkeeping, so
        // the fixture waits for it before marking the player away rather than racing it.
        TestTeardown.awaitSettled(server, "the join flow of " + name + " to finish");
        player.teleport(new Location(world, 0.5, 64, 0.5));
        user.setAfk(true);
        assertTrue(user.isAfk(), "the fixture's away flag never took, so this case proves nothing");
        return user;
    }

    private static PlayerMoveEvent move(final User user, final boolean refused) {
        final PlayerMoveEvent event = new PlayerMoveEvent(user.getBase(),
                new Location(world, 0.5, 64, 0.5), new Location(world, 30.5, 64, 0.5));
        event.setCancelled(refused);
        return event;
    }
}
