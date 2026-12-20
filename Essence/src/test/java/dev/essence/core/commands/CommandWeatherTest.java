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
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the duration {@code /weather <storm/sun> <seconds>} hands to the world.
 *
 * <p>The duration is multiplied by 20 into world ticks. In an {@code int} that product wraps: 214748365 seconds
 * becomes 4294967300 ticks, which is 4 ticks once wrapped, and 200000000 seconds becomes -294967296 ticks.
 * {@link Commandburn} already clamps the same arithmetic into {@code [0, Integer.MAX_VALUE]}, so the weather
 * duration follows that convention instead of inventing a rejection of its own.</p>
 *
 * <p>The console form takes a world before the weather type, so an invocation without one has to answer with the
 * {@code weatherConsoleUsage} line: {@code Commandweather}'s console guard throws that as a
 * {@link NotEnoughArgumentsException}, which the dispatcher renders as usage text, instead of the bare
 * {@code Exception} that used to arrive as "That command failed before it could start". A duration that does not
 * parse answers the same way, as the command's own argument refusal, rather than as a {@code NumberFormatException}
 * that the dispatcher has to recognise as one.</p>
 *
 * <p>The plugin is loaded once for the whole class, as in {@link dev.essence.core.MailTest}, because a per-test
 * MockBukkit load costs more memory than the CI worker has.</p>
 */
public class CommandWeatherTest {

    /** 107374182 is the largest whole number of seconds whose tick product still fits in an int. */
    private static final int LARGEST_IN_RANGE_SECONDS = 107374182;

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
    }

    private static PlayerMock addPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player);
        drainMessages(player);
        return player;
    }

    private static Commandweather command() {
        final Commandweather command = new Commandweather();
        command.setEssence(ess);
        return command;
    }

    private static void runAsPlayer(final PlayerMock player, final String... args) throws Exception {
        final User user = ess.getUser(player);
        command().run(server, user, "weather", args);
    }

    private static void runAsConsole(final String... args) throws Exception {
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        command().run(server, console, "weather", args);
    }

    /**
     * Whether an answer carries the command's usage. Which of the two forms prints depends on the server's
     * verbose-usages setting: the help block headed by {@code commandHelpLine1}, or {@code plugin.yml}'s own usage
     * line. The bundle's sub-command list is not compared textually because the dispatcher parses it as
     * MiniMessage, which consumes the {@code <storm|sun>} in it.
     */
    private static boolean answersWithTheUsage(final String answer) {
        final PluginCommand command = server.getPluginCommand("weather");
        assertNotNull(command, "plugin.yml no longer declares /weather");
        return answer.contains("Command Help")
                || answer.contains(command.getUsage().replace("<command>", "weather"));
    }

    /** Runs the player form through the dispatcher, the way the server would, and reads what the player answered. */
    private static String dispatchAsPlayer(final PlayerMock player, final String... args) throws Exception {
        final PluginCommand command = server.getPluginCommand("weather");
        assertNotNull(command, "plugin.yml no longer declares /weather");
        final PermissionAttachment attachment = player.addAttachment(ess, "essence.weather", true);
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            ess.onCommand(player, command, "weather", args);
        } finally {
            Essence.TESTING = testing;
            attachment.remove();
        }
        return messages(player);
    }

    /** Runs the console form through the dispatcher and reads what the console answered. */
    private static String dispatchAsConsole(final String... args) {
        final PluginCommand command = server.getPluginCommand("weather");
        assertNotNull(command, "plugin.yml no longer declares /weather");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drainMessages(console);
        ess.onCommand(console, command, "weather", args);
        return drainMessages(console);
    }

    private static void drainMessages(final PlayerMock player) {
        String next = player.nextMessage();
        while (next != null) {
            next = player.nextMessage();
        }
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private static String drainMessages(final MessageTarget target) {
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = target.nextMessage();
        }
        return said.toString();
    }

    @Test
    public void durationThatOverflowsTheTickProductIsClamped() throws Exception {
        final PlayerMock player = addPlayer("weatherOverflowPlayer");
        runAsPlayer(player, "storm", "214748365");

        assertEquals(Integer.MAX_VALUE, player.getWorld().getWeatherDuration(),
                "214748365 * 20 = 4294967300 wraps to 4 ticks; it must clamp, never wrap");
        assertFalse(messages(player).contains("214748365"),
                "the message must not report a duration the world was never given");
    }

    @Test
    public void durationWhoseTickProductWrapsNegativeNeverReachesTheWorld() throws Exception {
        final PlayerMock player = addPlayer("weatherNegativePlayer");
        runAsPlayer(player, "storm", "200000000");

        final int applied = player.getWorld().getWeatherDuration();
        assertEquals(Integer.MAX_VALUE, applied,
                "200000000 * 20 = 4000000000 wraps to -294967296 ticks, which is not a duration");
        assertTrue(applied > 0, "a positive request must never be applied as a non-positive duration");
    }

    @Test
    public void largestInRangeDurationIsAppliedExactly() throws Exception {
        final PlayerMock player = addPlayer("weatherLargestPlayer");
        runAsPlayer(player, "sun", String.valueOf(LARGEST_IN_RANGE_SECONDS));

        assertEquals(LARGEST_IN_RANGE_SECONDS * 20, player.getWorld().getWeatherDuration(),
                "the largest duration that still fits must be honoured tick for tick");
        assertTrue(messages(player).contains(String.valueOf(LARGEST_IN_RANGE_SECONDS)),
                "the message must report the duration that was applied");
    }

    @Test
    public void consoleDurationIsClampedTheSameWay() throws Exception {
        runAsConsole("world", "storm", "200000000");

        assertEquals(Integer.MAX_VALUE, server.getWorld("world").getWeatherDuration(),
                "the console branch multiplies the duration the same way and must clamp the same way");
    }

    @Test
    public void nonNumericDurationIsNotAppliedAndReadsAsUsage() throws Exception {
        final PlayerMock player = addPlayer("weatherMalformedPlayer");
        final World world = player.getWorld();
        world.setStorm(false);
        world.setWeatherDuration(1);

        final String message = dispatchAsPlayer(player, "storm", "abc");

        assertFalse(world.hasStorm(), "a duration that did not parse must change nothing in the world");
        assertEquals(1, world.getWeatherDuration(), "a duration that did not parse must change nothing in the world");
        assertTrue(answersWithTheUsage(message),
                "a duration that did not parse must answer with the usage, not with a plugin failure: " + message);
        assertFalse(message.contains("For input string"), "raw Java must not reach the player: " + message);
        assertFalse(message.contains("failed before it could start"),
                "a bad argument is not a plugin failure: " + message);
    }

    @Test
    public void consoleWithoutArgumentsAnswersWithTheConsoleUsage() {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> runAsConsole());
        assertEquals(I18n.tlLiteral("weatherConsoleUsage", "weather"), thrown.getMessage());
    }

    @Test
    public void consoleWithOnlyTheWeatherTypeAnswersWithTheConsoleUsage() {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> runAsConsole("storm"));
        assertEquals(I18n.tlLiteral("weatherConsoleUsage", "weather"), thrown.getMessage());
    }

    @Test
    public void consoleWithoutAWorldNeverReachesTheInternalError() {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drainMessages(console);

        assertTrue(server.dispatchCommand(console, "weather storm"), "the console reaches /weather");

        final String said = drainMessages(console);
        assertTrue(said.contains("From the console, name the world first"), said);
        assertFalse(said.contains("That command failed before it could start"),
                "a missing world argument is not a plugin fault: " + said);
    }

    @Test
    public void consoleNonNumericDurationIsNotAppliedAndReadsAsUsage() throws Exception {
        final World world = server.getWorld("world");
        world.setStorm(false);
        world.setWeatherDuration(1);

        final String said = dispatchAsConsole("world", "storm", "abc");

        assertFalse(world.hasStorm(), "a duration that did not parse must change nothing in the world");
        assertEquals(1, world.getWeatherDuration(), "a duration that did not parse must change nothing in the world");
        assertTrue(answersWithTheUsage(said),
                "a duration that did not parse must answer with the usage, not with a plugin failure: " + said);
        assertFalse(said.contains("For input string"), "raw Java must not reach the console: " + said);
        assertFalse(said.contains("failed before it could start"),
                "a bad argument is not a plugin failure: " + said);
    }

    /**
     * The words the command documents for the player form. {@code isStorm} used to be
     * {@code args[0].equalsIgnoreCase("storm")}, so {@code rain} — the one word an operator reaches for most —
     * and every typo cleared the weather while the reply announced the change as though it had been asked for.
     */
    @Test
    public void rainBringsTheStormInsteadOfClearingIt() throws Exception {
        final PlayerMock player = addPlayer("weatherRainPlayer");
        final World world = player.getWorld();
        world.setStorm(false);

        runAsPlayer(player, "rain");

        assertTrue(world.hasStorm(),
                "/weather rain cleared the weather: every word other than the literal 'storm' was read as clear skies");
        assertTrue(messages(player).contains("storm"), "the sender is told which weather it set");
    }

    @Test
    public void clearClearsTheWeather() throws Exception {
        final PlayerMock player = addPlayer("weatherClearPlayer");
        final World world = player.getWorld();
        world.setStorm(true);

        runAsPlayer(player, "clear");

        assertFalse(world.hasStorm(), "/weather clear left the storm running: 'clear' has to mean clear skies");
    }

    @Test
    public void sunStillClearsTheWeather() throws Exception {
        final PlayerMock player = addPlayer("weatherSunPlayer");
        final World world = player.getWorld();
        world.setStorm(true);

        runAsPlayer(player, "sun");

        assertFalse(world.hasStorm(), "/weather sun left the storm running");
    }

    @Test
    public void anUnknownWeatherWordChangesNothingAndReadsAsUsage() throws Exception {
        final PlayerMock player = addPlayer("weatherTypoPlayer");
        final World world = player.getWorld();
        world.setStorm(true);
        world.setWeatherDuration(4242);

        final String said = dispatchAsPlayer(player, "rainn");

        assertTrue(world.hasStorm(), "a word that names no weather cleared the weather anyway");
        assertEquals(4242, world.getWeatherDuration(), "a word that names no weather changed the weather anyway");
        assertTrue(answersWithTheUsage(said),
                "a weather word the command does not set must answer with the usage line: " + said);
    }

    @Test
    public void consoleRainBringsTheStorm() throws Exception {
        final World world = server.getWorld("world");
        world.setStorm(false);

        runAsConsole("world", "rain");

        assertTrue(world.hasStorm(), "the console form reads its weather word the same way and must not clear it");
    }

    @Test
    public void playerStormStillSetsTheWorld() throws Exception {
        final PlayerMock player = addPlayer("weatherPlayerBranchTarget");
        final World world = player.getWorld();
        world.setStorm(false);

        runAsPlayer(player, "storm");

        assertTrue(world.hasStorm(), "the player form still sets the weather with no world argument");
        assertTrue(messages(player).contains("storm"), "the sender is told which weather it set");
    }
}
