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
import dev.essence.legacy.api.TranslatableException;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the second ten core commands in alphabetical order: {@code bigtree},
 * {@code book}, {@code bossbar}, {@code bottom}, {@code bounty}, {@code break}, {@code broadcast},
 * {@code broadcastworld}, {@code burn} and {@code cartographytable}.
 *
 * <p>The four properties are the ones the first batch's audit class documents. Three cases here are the
 * ones that failed before this batch:</p>
 *
 * <ul>
 *   <li>{@code /burn <player> <seconds>} clamped the fire ticks into the int range and then reported the
 *       seconds it was asked for, so the message named a duration the world never received.</li>
 *   <li>{@code /bossbar set <id> <text> -g} took the dangling {@code -g} as the bar's text: a flag with
 *       no value is a wrong-argument shape and has to answer with the usage line.</li>
 *   <li>{@code /bossbar set a.b hello} stored the bar under a dotted config path, and the loader reads
 *       only direct children of {@code bars}, so the bar reported success and vanished at the next
 *       reload.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch02Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "bigtree", "book", "bossbar", "bottom", "bounty", "break", "broadcast", "broadcastworld", "burn",
            "cartographytable");

    /** The five of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList(
            "bigtree", "book", "bottom", "break", "cartographytable");

    /** 107374182 is the largest whole number of seconds whose tick product still fits in an int. */
    private static final int LARGEST_IN_RANGE_SECONDS = 107374182;

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch02World");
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
        for (final String name : Arrays.asList("bossbar", "bounty", "broadcast", "broadcastworld", "burn")) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("commandHelpLine1", name)),
                    "/" + name + " with no arguments answered " + said + " instead of the help block. The block is "
                            + "sent only when EssenceCommand collected at least one usage string, and it collects "
                            + name + "CommandUsage1 upwards");
            assertFalse(said.contains(this.expected("internalError")),
                    "/" + name + " with no arguments arrived as an internal error: " + said);
            final String usage = this.usageLine(name);
            assertTrue(said.contains(usage),
                    "/" + name + " with no arguments did not answer with its usage line \"" + usage
                            + "\". It said: " + said);
        }
    }

    @Test
    public void burnReportsTheDurationTheWorldWasGiven() throws Exception {
        final PlayerMock player = this.server.addPlayer("burnOverflow");
        final User user = this.ess.getUser(player);
        this.drain(player);

        this.command("burn").run(this.server, user.getSource(), "burn", new String[]{"burnOverflow", "214748365"});

        assertEquals(Integer.MAX_VALUE, player.getFireTicks(),
                "214748365 * 20 = 4294967300 ticks has to clamp into the int range");
        final String said = this.drain(player);
        assertFalse(said.contains("214748365") || said.contains("214,748,365"),
                "the message named a duration the world was never given, so the player reads 214748365 "
                        + "seconds for a burn of " + LARGEST_IN_RANGE_SECONDS + ": " + said);
        assertTrue(said.contains("107374182") || said.contains("107,374,182"),
                "the message must name the duration the world was given: " + said);
    }

    @Test
    public void burnRefusesADurationThatDoesNotParseWithTheUsageLine() {
        final PlayerMock player = this.server.addPlayer("burnMalformed");
        final User user = this.ess.getUser(player);

        final int fireTicksBefore = player.getFireTicks();
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("burn").run(this.server, user.getSource(), "burn",
                        new String[]{"burnMalformed", "abc"}));
        assertEquals(fireTicksBefore, player.getFireTicks(),
                "a duration that did not parse must not set anything alight");

        this.ess.showError(new CommandSource(this.ess, player), thrown, "burn");
        final String said = this.drain(player);
        assertTrue(said.contains("/burn <player> <seconds>"), said);
    }

    @Test
    public void bossbarRefusesAFlagWithNoValue() {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("bossbar").run(this.server, console, "bossbar",
                        new String[]{"set", "welcome", "-g"}),
                "/bossbar set welcome -g made a bar whose text is the literal -g: a flag with no value is a "
                        + "wrong-argument shape and the usage line is the answer to it");

        assertEquals("", thrown.getMessage());
    }

    @Test
    public void bossbarRefusesAnIdThatCannotBeStored() {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("bossbar").run(this.server, console, "bossbar",
                        new String[]{"set", "a.b", "hello"}),
                "/bossbar set a.b hello wrote a nested config path, and the loader reads only direct children "
                        + "of bars, so the bar reported success and vanished at the next reload");

        assertEquals(this.expected("bossbarBadId", "a.b"), plain(thrown.getMessage()));
        assertNull(((Essence) this.ess).getBossBars().get("a.b"),
                "a refused id must not reach the live set of bars");
    }

    @Test
    public void bossbarRefusesAnIdWithASpaceOrAPercent() {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        for (final String id : Arrays.asList("no way", "50%", "")) {
            assertThrows(TranslatableException.class,
                    () -> this.command("bossbar").run(this.server, console, "bossbar",
                            new String[]{"set", id, "hello"}),
                    "/bossbar accepted " + (id.isEmpty() ? "an empty id" : "the id " + id)
                            + ", which a config key cannot hold");
        }
    }

    @Test
    public void bossbarListReachesTheStore() {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        assertDoesNotThrow(() -> this.command("bossbar").run(this.server, console, "bossbar",
                        new String[]{"list"}),
                "/bossbar list could not read the stored bars, so the refusals above prove nothing about a "
                        + "command that never reaches its store");
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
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

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /**
     * The usage line a wrong-argument shape is answered with. A command that declares no
     * {@code <name>CommandUsage1} message takes the dispatcher's else branch and is answered with
     * {@code plugin.yml}'s usage verbatim; the rest take the verbose help block, whose usage line is that
     * message. The two agree for {@code broadcastworld} and {@code burn} but not for {@code broadcast},
     * whose message reads {@code <message>} where {@code plugin.yml} says {@code <msg>}, so each side is read
     * from the source that rendered it rather than assuming the pair is the same text.
     */
    private String usageLine(final String name) {
        final String usageKey = name + "CommandUsage1";
        final String usage = this.command(name).getUsageStrings().isEmpty()
                ? plain(this.server.getPluginCommand(name).getUsage().replace("<command>", name))
                : this.expected(usageKey).replace("<command>", name);
        assertFalse(usage.isEmpty(),
                "/" + name + " has no usage line to compare against, so the assertion would pass on nothing");
        return usage;
    }

    /**
     * The text without its colour codes. A refusal arrives wrapped by whichever key carried it
     * ({@code errorWithMessage} prefixes "Error:"), so the codes land in different places for the same
     * sentence and a comparison of the raw strings compares formatting, not wording.
     */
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
