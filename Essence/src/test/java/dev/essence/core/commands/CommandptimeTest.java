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
 * Pins the console branch of {@code /ptime} with no arguments, which lists every online player's
 * time rather than failing.
 *
 * <p>The listing branch prints its lines and then has to stop: falling through reaches
 * {@code String time = args[0]} on the empty array the console typed, and the dispatcher turns that
 * {@code ArrayIndexOutOfBoundsException} into "That command failed before it could start" plus a
 * stack trace for a perfectly ordinary invocation. The assertions below pin the {@code return} that
 * ends that branch in {@code Commandptime#run}, and the player branch that still answers with the
 * sender's own time.</p>
 *
 * <p>One server and one plugin load for the class, as in {@link CommandWeatherTest}: a per-test
 * load exhausts the CI worker heap.</p>
 */
public class CommandptimeTest {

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
    public void consoleWithoutArgumentsListsEveryOnlineTime() throws Exception {
        final PlayerMock first = addPlayer("ptimeFirst");
        final PlayerMock second = addPlayer("ptimeSecond");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        runAsConsole();

        final String said = drain(console);
        assertTrue(said.contains("These players have their own time"), said);
        assertTrue(said.contains(first.getName()), said);
        assertTrue(said.contains(second.getName()), said);
        assertTrue(said.contains("time is normal and matches the server"), said);
    }

    @Test
    public void consoleWithoutArgumentsNeverReachesTheInternalError() {
        addPlayer("ptimeDispatchTarget");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "ptime"), "the console reaches /ptime");

        final String said = drain(console);
        assertTrue(said.contains("time is normal and matches the server"), said);
        assertFalse(said.contains(INTERNAL_ERROR_PROSE), "an empty argument list is not a plugin fault: " + said);
    }

    @Test
    public void playerWithoutArgumentsSeesTheirOwnTime() throws Exception {
        final PlayerMock player = addPlayer("ptimeSelfTarget");
        drain(player);

        runAsPlayer(player);

        final String said = drain(player);
        assertTrue(said.contains(player.getName()), said);
        assertTrue(said.contains("time is normal and matches the server"), said);
    }

    private static PlayerMock addPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player);
        return player;
    }

    private static Commandptime command() {
        final Commandptime command = new Commandptime();
        command.setEssence(ess);
        return command;
    }

    private static void runAsConsole(final String... args) throws Exception {
        command().run(server, new CommandSource(ess, server.getConsoleSender()), "ptime", args);
    }

    private static void runAsPlayer(final PlayerMock player, final String... args) throws Exception {
        final User user = ess.getUser(player);
        command().run(server, user, "ptime", args);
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
