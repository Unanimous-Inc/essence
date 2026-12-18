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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the eleventh ten core commands in alphabetical order: {@code rtoggle},
 * {@code rules}, {@code seen}, {@code sell}, {@code sethome}, {@code setjail}, {@code setspawn},
 * {@code settpr}, {@code setwarp} and {@code setworth}.
 *
 * <p>Two cases fail before this batch:</p>
 *
 * <ul>
 *   <li>{@code /sethome <player>:<home>} without {@code essence.sethome.others} created that home for the
 *       sender, so the sender's own home list grew while the named player's did not.</li>
 *   <li>{@code /settpr <world> minrange abc} answered with the internal
 *       {@link NumberFormatException} instead of the command's usage line.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch11Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "rtoggle", "rules", "seen", "sell", "sethome", "setjail", "setspawn", "settpr", "setwarp",
            "setworth");

    /** The three of the ten with no console form; /rtoggle and /setworth both have one. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("sell", "sethome", "setjail");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch11World");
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
    public void sethomeRefusesAnotherPlayersHome() {
        final PlayerMock sender = this.server.addPlayer("sethomeSender");
        final PlayerMock target = this.server.addPlayer("sethomeTarget");
        final User senderUser = this.ess.getUser(sender);
        this.ess.getUser(target);
        sender.teleport(new Location(this.world, 0.5, 65.0, 0.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("sethome").run(this.server, senderUser, "sethome",
                        new String[]{"sethomeTarget:base"}),
                "/sethome <player>:<home> from a sender without essence.sethome.others created the home for "
                        + "the sender instead of refusing the named player");

        assertEquals(this.expected("noPerm", "essence.sethome.others"), plain(thrown.getMessage()));
        assertFalse(senderUser.getHomes().contains("base"),
                "a refused /sethome created the home on the sender anyway");
    }

    @Test
    public void settprAnswersAMalformedNumberWithItsUsageLine() {
        final PlayerMock sender = this.server.addPlayer("settprSender");
        final User user = this.ess.getUser(sender);

        assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("settpr").run(this.server, user, "settpr",
                        new String[]{"auditBatch11World", "minrange", "abc"}),
                "/settpr <world> minrange abc answered with the internal NumberFormatException instead of "
                        + "the command's usage line");
    }

    @Test
    public void setworthRefusesANegativePrice() {
        final PlayerMock sender = this.server.addPlayer("setworthNegative");
        final User user = this.ess.getUser(sender);
        this.drain(sender);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.command("setworth").run(this.server, user, "setworth", new String[]{"stone", "-5"}),
                "/setworth stone -5 answered worthSet although Worth#getPrice reads a price below zero as "
                        + "\"not priced\", so the item became unsellable and the sender was told it was set");

        assertEquals(this.expected("worthPriceNegative", "-5"), plain(refused.getMessage()));
        final String said = this.drain(sender);
        assertFalse(said.contains(this.expected("worthSet")),
                "a refused /setworth still told the sender the worth was set: " + said);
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
