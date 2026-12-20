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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the console branch of {@code /pweather} with no arguments, which lists every online player's
 * weather rather than failing.
 *
 * <p>The listing branch is {@code Commandpweather#run}'s console listing loop plus the {@code return}
 * that ends it: without that return the command reads {@code args[0].toLowerCase()} on the empty
 * array the console typed, and the {@code ArrayIndexOutOfBoundsException} reaches the console as
 * "That command failed before it could start" with a stack trace. The player branch keeps answering
 * with the sender's own weather.</p>
 *
 * <p>One server and one plugin load for the class, as in {@link CommandWeatherTest}.</p>
 */
public class CommandpweatherTest {

    /** The opening sentence of the {@code internalError} message. */
    private static final String INTERNAL_ERROR_PROSE = "That command failed before it could start";

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // an entity added while the server holds no world lands in a location whose world is null
        server.addSimpleWorld("world");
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
    public void consoleWithoutArgumentsListsEveryOnlineWeather() throws Exception {
        final PlayerMock first = addPlayer("pweatherFirst");
        final PlayerMock second = addPlayer("pweatherSecond");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        runAsConsole();

        final String said = drain(console);
        assertTrue(said.contains("These players have their own weather"), said);
        assertTrue(said.contains(first.getName()), said);
        assertTrue(said.contains(second.getName()), said);
        assertTrue(said.contains("weather is normal and matches the server"), said);
    }

    @Test
    public void consoleWithoutArgumentsNeverReachesTheInternalError() {
        addPlayer("pweatherDispatchTarget");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "pweather"), "the console reaches /pweather");

        final String said = drain(console);
        assertTrue(said.contains("weather is normal and matches the server"), said);
        assertFalse(said.contains(INTERNAL_ERROR_PROSE), "an empty argument list is not a plugin fault: " + said);
    }

    @Test
    public void playerWithoutArgumentsSeesTheirOwnWeather() throws Exception {
        final PlayerMock player = addPlayer("pweatherSelfTarget");
        drain(player);

        runAsPlayer(player);

        final String said = drain(player);
        assertTrue(said.contains(player.getName()), said);
        assertTrue(said.contains("weather is normal and matches the server"), said);
    }

    private static PlayerMock addPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player);
        return player;
    }

    private static Commandpweather command() {
        final Commandpweather command = new Commandpweather();
        command.setEssence(ess);
        return command;
    }

    private static void runAsConsole(final String... args) throws Exception {
        command().run(server, new CommandSource(ess, server.getConsoleSender()), "pweather", args);
    }

    private static void runAsPlayer(final PlayerMock player, final String... args) throws Exception {
        final User user = ess.getUser(player);
        command().run(server, user, "pweather", args);
    }

    private static String drain(final MessageTarget target) {
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = target.nextMessage();
        }
        return said.toString();
    }
}
