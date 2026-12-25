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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /burn <player> <seconds>} only checked {@code args.length < 2}, so {@code /burn Steve 10 extra} set the
 * target alight and dropped the trailing word in silence: the sender believed the whole line had been read.
 *
 * <p>The command takes exactly two arguments, so anything else is its own usage refusal and the target stays unburnt.</p>
 */
public class BurnTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("burnTrailingWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aTrailingWordIsRefusedRatherThanDropped() throws Exception {
        final PlayerMock sender = server.addPlayer("burnTrailingSender");
        final PlayerMock target = server.addPlayer("burnTrailingTarget");
        final CommandSource source = new CommandSource(ess, sender);
        target.setFireTicks(0);

        final Commandburn command = new Commandburn();
        command.setEssence(ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, source, "burn", new String[] {target.getName(), "10", "extra"}),
                "/burn " + target.getName() + " 10 extra was accepted: the trailing word was dropped and the target "
                        + "was set alight, so the sender believes the whole line they typed was read");
        assertEquals(0, target.getFireTicks(),
                "/burn " + target.getName() + " 10 extra burnt the target anyway: the target reads "
                        + target.getFireTicks() + " fire ticks rather than 0");
    }
}
