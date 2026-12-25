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
 * {@code /getpos <player>} guarded only {@code args.length > 0} on the player form and {@code args.length < 1} on the
 * console form, so {@code /getpos Steve extra} printed Steve's coordinates and dropped the trailing word in silence.
 *
 * <p>The command takes a player and nothing else, in both forms alike, so any other count is its own usage refusal and
 * no position line is sent.</p>
 */
public class GetposTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("getposTrailingWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerTrailingWordIsRefusedRatherThanPrintingWithItDropped() throws Exception {
        final PlayerMock sender = server.addPlayer("getposTrailingSender");
        final PlayerMock target = server.addPlayer("getposTrailingTarget");
        sender.teleport(new Location(world, 0.5, 64.0, 0.5));
        target.teleport(new Location(world, 10.5, 64.0, 10.5));
        sender.addAttachment(ess, "essence.getpos.others", true);
        final User user = ess.getUser(sender);
        drain(sender);

        final Commandgetpos command = new Commandgetpos();
        command.setEssence(ess);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(server, user, "getpos", new String[] {target.getName(), "extra"}),
                    "/getpos " + target.getName() + " extra was accepted: the trailing word was dropped and the "
                            + "target's position was printed, so the sender believes the whole line they typed was read");
        } finally {
            Essence.TESTING = true;
        }
        assertNull(sender.nextMessage(),
                "the refused /getpos still sent the sender a position line, which answers a question they did not ask");
    }

    @Test
    public void aConsoleTrailingWordIsRefusedRatherThanPrintingWithItDropped() throws Exception {
        final PlayerMock target = server.addPlayer("getposConsoleTarget");
        target.teleport(new Location(world, 10.5, 64.0, 10.5));

        final Commandgetpos command = new Commandgetpos();
        command.setEssence(ess);
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "getpos", new String[] {target.getName(), "extra"}),
                "/getpos " + target.getName() + " extra from the console was accepted: the trailing word was dropped "
                        + "and the target's position was printed rather than the line refused");
    }

    private static void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
