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

import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code EssenceEntityListener#onEntityShootBow} exists for one thing: a player who is drawing and loosing a bow is at
 * the keyboard, so the shot clears their away flag. It was an {@code ignoreCancelled = true} handler, which makes that
 * bookkeeping depend on whether the shot was allowed — and on a server with a region or arena plugin, shots inside a
 * claim or a no-PvP zone are cancelled all day. A player practising at a target inside a protected claim is then never
 * counted as active, turns away at the auto-afk timeout and, with {@code auto-afk-kick}, is kicked mid-practice.
 *
 * <p>{@code cancel-afk-on-interact} defaults to {@code true}, so this is the default configuration. The control case
 * and the defect case are the same shot, with and without another plugin refusing it.</p>
 */
public class BowShotCancelledTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("bowRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aBowShotNothingRefusesClearsAfk() {
        final User user = afkUser("bowShotAllowed");

        server.getPluginManager().callEvent(shot(user, false));

        assertFalse(user.isAfk(),
                "a player who just loosed an arrow is still away, so this fixture cannot prove anything about a "
                        + "refused shot");
    }

    @Test
    public void aBowShotAnotherPluginRefusesStillCountsAsActivity() {
        final User user = afkUser("bowShotRefused");

        server.getPluginManager().callEvent(shot(user, true));

        assertFalse(user.isAfk(),
                "a bow shot another plugin refused was not counted as activity, so a player practising inside a claim "
                        + "or a no-PvP zone still turns away at the timeout and is kicked from the keyboard they are "
                        + "sitting at");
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

    private static EntityShootBowEvent shot(final User user, final boolean refused) {
        final EntityShootBowEvent event = new EntityShootBowEvent(
                (org.bukkit.entity.LivingEntity) user.getBase(), new ItemStack(Material.BOW), (Entity) null, 1.0f);
        event.setCancelled(refused);
        return event;
    }
}
