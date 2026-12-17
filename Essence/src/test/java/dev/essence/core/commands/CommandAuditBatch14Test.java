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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the fourteenth ten core commands in alphabetical order: {@code tpaall},
 * {@code tpacancel}, {@code tpaccept}, {@code tpahere}, {@code tpall}, {@code tpauto}, {@code tpdeny},
 * {@code tphere}, {@code tpo} and {@code tpoffline}.
 *
 * <p><b>No case here fails before this batch.</b> Every one of the ten was read against the reference
 * ({@code EssentialsX} 2.x) and differs from it only in package, node and internal API names: this fork's
 * {@code AsyncTeleport} does not carry the sender as an argument, and the reference's silent
 * {@code TPARequestEvent} branch has no counterpart because the event has no {@code isSilent} here. Nothing
 * was found to fix, so these cases are the evidence that the surface is what it should be rather than a
 * change with a defect behind it.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch14Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "tpaall", "tpacancel", "tpaccept", "tpahere", "tpall", "tpauto", "tpdeny", "tphere", "tpo",
            "tpoffline");

    /** The seven of the ten with no console form. {@code /tpaall}, {@code /tpall} and {@code /tpauto} have one. */
    private static final List<String> PLAYER_ONLY = Arrays.asList(
            "tpacancel", "tpaccept", "tpahere", "tpdeny", "tphere", "tpo", "tpoffline");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch14World");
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
        for (final String name : Arrays.asList("tpaall", "tpall")) {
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
    public void tpaallFromTheConsoleAsksEveryOtherPlayerToAccept() throws Exception {
        final PlayerMock target = this.server.addPlayer("tpaallTarget");
        final PlayerMock bystander = this.server.addPlayer("tpaallBystander");
        this.ess.getUser(target);
        this.ess.getUser(bystander);
        this.drain(bystander);

        this.dispatch(this.server.getConsoleSender(), "tpaall", "tpaallTarget");

        final String said = this.drain(bystander);
        assertTrue(said.contains(this.expected("teleportHereRequest", "tpaallTarget")),
                "/tpaall <player> from the console did not ask the other online players to accept a request "
                        + "to teleport to the player named: " + said);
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
