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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the tenth ten core commands in alphabetical order:
 * {@code powertooltoggle}, {@code ptime}, {@code pweather}, {@code r}, {@code realname},
 * {@code recipe}, {@code remove}, {@code renamehome}, {@code repair} and {@code rest}.
 *
 * <p>Two cases fail before this batch, and both are the shape the earlier batches ruled on - a named
 * target the sender may not touch is refused, never silently swapped for the sender:</p>
 *
 * <ul>
 *   <li>{@code /rest <player>} without {@code essence.rest.others} reset the sender's own time since
 *       rest instead of refusing the name.</li>
 *   <li>{@code /renamehome <player>:<home> <new>} without {@code essence.renamehome.others} renamed the
 *       sender's own home of that name and left the named player's home alone.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch10Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "powertooltoggle", "ptime", "pweather", "r", "realname", "recipe", "remove", "renamehome",
            "repair", "rest");

    /** The three of the ten with no console form at all. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("powertooltoggle", "renamehome", "repair");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch10World");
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

            final String node = this.nodeFor(name);
            final String said = this.drain(player);
            assertTrue(said.contains(this.expected("noPerm", node)),
                    "/" + name + " did not refuse a sender holding no node, or refused without naming "
                            + node + ". It said: " + said);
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
    public void restRefusesATargetTheSenderCannotRest() {
        final PlayerMock sender = this.server.addPlayer("restSender");
        final PlayerMock target = this.server.addPlayer("restTarget");
        this.ess.getUser(sender);
        this.ess.getUser(target);
        final CommandSource source = new CommandSource(this.ess, sender);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("rest").run(this.server, source, "rest", new String[]{"restTarget"}),
                "/rest <player> from a sender without essence.rest.others reset the sender's own time since "
                        + "rest instead of refusing the name");

        assertEquals(this.expected("noPerm", "essence.rest.others"), plain(thrown.getMessage()));
    }

    @Test
    public void renamehomeRefusesAnotherPlayersHome() {
        final PlayerMock sender = this.server.addPlayer("renameSender");
        final PlayerMock target = this.server.addPlayer("renameTarget");
        final User senderUser = this.ess.getUser(sender);
        final User targetUser = this.ess.getUser(target);
        senderUser.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        targetUser.setHome("base", new Location(this.world, 1.5, 64.0, 1.5));

        assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("renamehome").run(this.server, senderUser, "renamehome",
                        new String[]{"renameTarget:base", "renamed"}),
                "/renamehome <player>:<home> from a sender without essence.renamehome.others renamed the "
                        + "sender's own home of that name and left the named player alone");

        assertTrue(targetUser.getHomes().contains("base"),
                "a refused /renamehome renamed the named player's home");
        assertTrue(senderUser.getHomes().contains("base"),
                "a refused /renamehome renamed the sender's own home");
    }

    @Test
    public void renamehomeRefusesANameThatIsAlreadyTaken() {
        final PlayerMock sender = this.server.addPlayer("renameTakenSender");
        final User user = this.ess.getUser(sender);
        user.setHome("first", new Location(this.world, 1.5, 64.0, 1.5));
        user.setHome("second", new Location(this.world, 3.5, 64.0, 3.5));

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.command("renamehome").run(this.server, user, "renamehome",
                        new String[]{"first", "second"}),
                "/renamehome first second renamed the home over an occupied name: UserData#renameHome put the new "
                        + "key over the home that was already there, so the destination was destroyed and the sender "
                        + "was told a home had been renamed");

        assertEquals(this.expected("homeExists", "second"), plain(refused.getMessage()));
        assertTrue(user.hasHome("first"), "the refused rename dropped the home it was moving: " + user.getHomes());
        assertTrue(user.hasHome("second"), "the refused rename dropped the home that already had the name");
        assertEquals(3.5, user.getHome("second").getX(), 0.001,
                "the refused rename moved the home that already had that name");
        assertEquals(1.5, user.getHome("first").getX(), 0.001,
                "the refused rename moved the home it was asked to rename");
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    /** The node the dispatcher gates a command on; /r is gated with /msg, which it is a shortcut for. */
    private String nodeFor(final String name) {
        return "r".equals(name) ? "essence.msg" : "essence." + name;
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
