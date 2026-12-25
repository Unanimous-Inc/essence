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
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /near <player> <radius>} parsed its radius inside a catch that swallowed the failure, so a word that is not a
 * number left the radius at the server default: the sender read a neighbour list computed with a radius they never
 * typed and no word about the one they did.
 *
 * <p>A radius the command cannot read is the command's own argument refusal, the same usage line its first numeric
 * argument already answers with: nothing is listed and the sender is told the arguments do not add up.</p>
 */
public class NearNonNumericRadiusTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("nearRadiusWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A player's non-numeric radius for another player is refused with the usage and nothing is listed. */
    @Test
    public void aNonNumericRadiusForAnotherPlayerIsRefused() throws Exception {
        final PlayerMock sender = server.addPlayer("nearRadiusSender");
        final PlayerMock target = server.addPlayer("nearRadiusTarget");
        sender.teleport(new Location(world, 0.5, 64.0, 0.5));
        target.teleport(new Location(world, 5.5, 64.0, 0.5));
        final User user = ess.getUser(sender);
        ess.getUser(target);
        sender.addAttachment(ess, "essence.near.others", true);
        drain(sender);

        final Commandnear command = new Commandnear();
        command.setEssence(ess);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(server, user, "near", new String[] {target.getName(), "abc"}),
                    "/near " + target.getName() + " abc was accepted: the word was dropped, the radius fell back to "
                            + "the server default and the sender read a neighbour list for a radius they never typed");
        } finally {
            Essence.TESTING = true;
        }
        assertNull(sender.nextMessage(),
                "the refused /near still sent the sender a neighbour list, which answers a question they did not ask");
    }

    /** The console's non-numeric radius is refused the same way. */
    @Test
    public void aNonNumericRadiusOnTheConsoleIsRefused() throws Exception {
        final PlayerMock target = server.addPlayer("nearConsoleTarget");
        target.teleport(new Location(world, 0.5, 64.0, 0.5));
        ess.getUser(target);

        final Commandnear command = new Commandnear();
        command.setEssence(ess);
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "near", new String[] {target.getName(), "abc"}),
                "/near " + target.getName() + " abc from the console was accepted: the word was dropped and the "
                        + "listing was computed at the server default radius rather than refusing the argument");
    }

    private static void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
