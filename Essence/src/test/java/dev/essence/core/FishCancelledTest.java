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

import org.bukkit.entity.Entity;
import org.bukkit.entity.FishHook;
import org.bukkit.event.player.PlayerFishEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code cancel-afk-on-fish} exists so that a player holding a rod is counted as present, and
 * {@code EssencePlayerListener#onPlayerFishEvent} is the whole of it. It was an {@code ignoreCancelled = true} handler,
 * which makes that bookkeeping depend on whether the catch was allowed — and fishing is exactly where other plugins
 * cancel: anti-cheats refuse reel-ins they do not like, region plugins refuse the cast, and a fishing-addon refuses
 * its own events. A player fishing through any of those is never counted as active, turns away at the auto-afk timeout
 * and, with {@code auto-afk-kick}, is kicked with the rod in their hand.
 *
 * <p>{@code cancel-afk-on-fish} defaults to {@code true}. The control case and the defect case are the same catch,
 * with and without another plugin refusing it.</p>
 */
public class FishCancelledTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("fishRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aCatchNothingRefusesClearsAfk() {
        final User user = afkUser("fishAllowed");

        server.getPluginManager().callEvent(fish(user, false));

        assertFalse(user.isAfk(),
                "a player who just reeled in is still away, so this fixture cannot prove anything about a refused "
                        + "catch");
    }

    @Test
    public void aCatchAnotherPluginRefusesStillCountsAsActivity() {
        final User user = afkUser("fishRefused");

        server.getPluginManager().callEvent(fish(user, true));

        assertFalse(user.isAfk(),
                "a catch another plugin refused was not counted as activity, so a player fishing through an "
                        + "anti-cheat or a region plugin still turns away at the timeout and is kicked with the rod in "
                        + "their hand");
    }

    private static User afkUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        // The join flow lands off the calling thread and clears the away flag as part of its activity bookkeeping, so
        // the fixture waits for it before marking the player away rather than racing it.
        TestTeardown.awaitSettled(server, "the join flow of " + name + " to finish");
        user.setAfk(true);
        assertTrue(user.isAfk(), "the fixture's away flag never took, so this case proves nothing");
        return user;
    }

    private static PlayerFishEvent fish(final User user, final boolean refused) {
        final PlayerFishEvent event = new PlayerFishEvent(user.getBase(), (Entity) null, (FishHook) null,
                PlayerFishEvent.State.FISHING);
        event.setCancelled(refused);
        return event;
    }
}
