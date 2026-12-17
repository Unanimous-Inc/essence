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

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the sixteenth and last ten core commands in alphabetical order: {@code warn},
 * {@code warp}, {@code warpinfo}, {@code weather}, {@code whois}, {@code workbench}, {@code world},
 * {@code worth} and {@code x}.
 *
 * <p>Three cases here failed before this batch, all the same shape: a number the sender typed reached the
 * parse call unguarded, so the failure escaped the command as a parse exception. The dispatcher recognises that
 * class of exception and answers with the bare {@code plugin.yml} usage line, but it logs every one of them as a
 * command failure with a stack trace, and the command's own help header never prints. These cases pin the
 * answer as the command's argument refusal instead.</p>
 *
 * <ul>
 *   <li>{@code /weather <storm|sun> <seconds>} read its duration with {@code Integer.parseInt}.</li>
 *   <li>The console form {@code /weather <world> <storm|sun> <seconds>} did the same.</li>
 *   <li>{@code /world tp <player> <world> <x> <y> <z>} read its coordinates with
 *       {@code Double.parseDouble}.</li>
 * </ul>
 *
 * <p>{@code /warn} and {@code /x} have no reference command and are this fork's own; {@code /world} is this
 * fork's own multi-world management and is read as intent rather than a divergence.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch16Test {

    /** The nine commands this batch covers; {@code x} sorts after {@code worth} in the alphabetical list. */
    private static final List<String> BATCH = Arrays.asList(
            "warn", "warp", "warpinfo", "weather", "whois", "workbench", "world", "worth", "x");

    /** The two of the nine with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("workbench", "x");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch16World");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void everyCommandInTheBatchRefusesAPlayerWithoutItsNode() throws Exception {
        for (final String name : BATCH) {
            final PlayerMock player = this.server.addPlayer("denied" + name);
            this.ess.getUser(player);
            this.drain(player);

            this.dispatch(player, name);

            final String said = this.drain(player);
            assertTrue(said.contains(this.expected("noPerm", "essence." + name)),
                    "/" + name + " did not refuse a sender holding no node, or refused without naming "
                            + "essence." + name + ". It said: " + said);
        }
    }

    @Test
    public void playerOnlyCommandsTellTheConsoleSo() throws Exception {
        for (final String name : PLAYER_ONLY) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("onlyPlayers", name)),
                    "/" + name + " did not answer the console with onlyPlayers. It read: " + said);
        }
    }

    @Test
    public void consoleWrongShapesAnswerWithTheUsageLines() throws Exception {
        for (final String name : Arrays.asList("warn", "warpinfo", "whois")) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("commandHelpLine1", name)),
                    "/" + name + " with no arguments did not answer with the help header. It read: " + said);
            assertFalse(said.contains(this.expected("internalError")),
                    "/" + name + " with no arguments arrived as an internal error: " + said);
        }
    }

    @Test
    public void weatherRefusesADurationThatIsNotANumber() {
        final PlayerMock player = this.server.addPlayer("weatherSender");
        final User user = this.ess.getUser(player);

        assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("weather").run(this.server, user, "weather", new String[]{"storm", "soon"}),
                "/weather storm soon read its duration with Integer.parseInt, so the sender saw a parse "
                        + "exception instead of the usage line");
    }

    @Test
    public void weatherFromTheConsoleRefusesADurationThatIsNotANumber() throws Exception {
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "weather", this.world.getName(), "storm", "soon");

        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("internalError")),
                "/weather <world> storm soon from the console still read as a plugin failure: " + said);
        assertTrue(said.contains(this.expected("commandHelpLine1", "weather")),
                "/weather <world> storm soon from the console did not answer with the usage line: " + said);
    }

    @Test
    public void worldTeleportRefusesACoordinateThatIsNotANumber() throws Exception {
        final PlayerMock target = this.server.addPlayer("worldTpTarget");
        this.ess.getUser(target);

        this.drainConsole();
        this.dispatch(this.server.getConsoleSender(), "world", "tp", "worldTpTarget", this.world.getName(),
                "1", "2", "north");

        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("internalError")),
                "/world tp <player> <world> 1 2 north from the console still read as a plugin failure: " + said);
        assertTrue(said.contains(this.expected("commandHelpLine1", "world")),
                "/world tp <player> <world> 1 2 north from the console did not answer with the usage line: "
                        + said);
    }

    @Test
    public void worldTeleportToAWorldThatIsNotLoadedSaysSo() throws Exception {
        final PlayerMock target = this.server.addPlayer("worldUnknownTarget");
        this.ess.getUser(target);

        this.drainConsole();
        this.dispatch(this.server.getConsoleSender(), "world", "tp", "worldUnknownTarget", "noSuchWorldHere");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("worldNotFound", "noSuchWorldHere")),
                "/world tp to a world that does not exist did not say so: " + said);
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        this.dispatch(sender, name, new String[0]);
    }

    /** Dispatches a command with arguments from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name,
                          final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, args);
    }

    /** A command instance wired to the loaded plugin, without going through the dispatcher. */
    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
    }

    /** The wording an admin reads for a translation key, without its colour codes. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return plain(builder.toString());
    }

    private String drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = console.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = console.nextMessage();
        }
        return plain(builder.toString());
    }
}
