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
import org.bukkit.permissions.PermissionAttachment;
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
 * Audits the command surface of the sixth ten core commands in alphabetical order: {@code heal},
 * {@code help}, {@code helpop}, {@code home}, {@code ice}, {@code ignore}, {@code info}, {@code invsee},
 * {@code item} and {@code itemdb}.
 *
 * <p>Three cases fail before this batch, and two of them are the Captain's rulings on defects the
 * earlier batches reported:</p>
 *
 * <ul>
 *   <li>{@code /delhome <player> *} deleted every home of another player on one node with no
 *       confirmation — the shape #159 closed for {@code /essence homes delete}. The wildcard form of
 *       another player's homes takes {@code confirm} now and refuses with the count otherwise; deleting
 *       one named home is unchanged.</li>
 *   <li>{@code /broadcastworld} on the player path treated an unknown first word as message text while
 *       the console path refused it, so a sender could not tell whether the broadcast reached the world
 *       they meant.</li>
 *   <li>{@code /ice <player>} from a sender without {@code essence.ice.others} froze the sender
 *       instead of saying the target is not theirs to freeze.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch06Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "heal", "help", "helpop", "home", "ice", "ignore", "info", "invsee", "item", "itemdb");

    /** The four of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("home", "ignore", "invsee", "item");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch06World");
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
    public void delhomeWildcardOnAnotherPlayersHomesNeedsConfirmAndNamesTheCount() throws Exception {
        final PlayerMock owner = this.server.addPlayer("wildcardOwner");
        final User ownerUser = this.ess.getUser(owner);
        ownerUser.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        ownerUser.setHome("farm", new Location(this.world, 1.5, 64.0, 1.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("delhome").run(this.server, this.console(), "delhome",
                        new String[]{"wildcardOwner", "*"}),
                "/delhome <player> * deleted every home of another player without asking");

        assertEquals(this.expected("delHomeWildcardConfirm", 2, "wildcardOwner"), plain(thrown.getMessage()));
        assertEquals(2, ownerUser.getHomes().size(),
                "a refused wildcard must not have deleted a single home");
    }

    @Test
    public void delhomeWildcardOnAnotherPlayersHomesDeletesThemWithConfirm() throws Exception {
        final PlayerMock owner = this.server.addPlayer("confirmOwner");
        final User ownerUser = this.ess.getUser(owner);
        ownerUser.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));

        this.command("delhome").run(this.server, this.console(), "delhome",
                new String[]{"confirmOwner", "*", "confirm"});

        assertTrue(ownerUser.getHomes().isEmpty(),
                "the confirmed wildcard did not delete the homes it named");
    }

    @Test
    public void delhomeStillDeletesOneNamedHomeOfAnotherPlayerWithoutConfirm() throws Exception {
        final PlayerMock owner = this.server.addPlayer("namedDeleteOwner");
        final User ownerUser = this.ess.getUser(owner);
        ownerUser.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        ownerUser.setHome("farm", new Location(this.world, 1.5, 64.0, 1.5));

        this.command("delhome").run(this.server, this.console(), "delhome",
                new String[]{"namedDeleteOwner", "base"});

        assertFalse(ownerUser.getHomes().contains("base"), "one named home was not deleted");
        assertTrue(ownerUser.getHomes().contains("farm"),
                "deleting one named home deleted another: only the wildcard form asks for confirmation");
    }

    @Test
    public void broadcastworldFromAPlayerRefusesAWorldThatIsNotThere() {
        final PlayerMock sender = this.server.addPlayer("bcwSender");
        final User user = this.ess.getUser(sender);

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.asPermitted(sender, () -> this.command("broadcastworld").run(this.server, user,
                        "broadcastworld", new String[]{"notaworld", "hello"}), "essence.broadcastworld"),
                "/broadcastworld notaworld hello sent the broadcast to the sender's own world with the word "
                        + "notaworld in the message, while the console path refuses the same argument");

        assertEquals("", thrown.getMessage());
    }

    /**
     * `/heal Somebody` without `essence.heal.others` fell through to healing the sender: a player who typed
     * `/heal SomeoneElse` was healed themselves and told nothing about the target they named. `/ice` has refused this
     * since the batch that wrote this class; `/heal` kept the older shape.
     */
    @Test
    public void healRefusesATargetTheSenderCannotReach() {
        final PlayerMock sender = this.server.addPlayer("healSender");
        final PlayerMock target = this.server.addPlayer("healTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);
        sender.setHealth(10.0);
        target.setHealth(5.0);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("heal").run(this.server, user, "heal", new String[]{"healTarget"}),
                "/heal <player> from a player without essence.heal.others healed the sender instead of saying the "
                        + "target is not theirs to heal");

        assertEquals(this.expected("noPerm", "essence.heal.others"), plain(thrown.getMessage()));
        assertEquals(10.0, sender.getHealth(), 0.001,
                "a refused /heal healed the sender, which is the player the command was not about");
        assertEquals(5.0, target.getHealth(), 0.001, "a refused /heal must not have healed the target either");
    }

    @Test
    public void iceRefusesATargetTheSenderCannotReach() {
        final PlayerMock sender = this.server.addPlayer("iceSender");
        final PlayerMock target = this.server.addPlayer("iceTarget");
        this.ess.getUser(target);
        final User user = this.ess.getUser(sender);

        // The console is exempt from permission gates on purpose, so the case has to be a player's source:
        // it is a player who used to be frozen instead of told why the target was not theirs.
        final dev.essence.core.CommandSource source = new dev.essence.core.CommandSource(this.ess, sender);
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("ice").run(this.server, source, "ice", new String[]{"iceTarget"}),
                "/ice <player> from a sender without essence.ice.others froze the sender instead of saying "
                        + "the target is not theirs to freeze");

        assertEquals(this.expected("noPerm", "essence.ice.others"), plain(thrown.getMessage()));
        assertEquals(0, target.getFreezeTicks(), "a refused /ice must not have frozen the target");
        assertEquals(0, sender.getFreezeTicks(), "a refused /ice must not have frozen the sender either");
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    private dev.essence.core.CommandSource console() {
        return new dev.essence.core.CommandSource(this.ess, this.server.getConsoleSender());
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

    /** Runs the body with {@code Essence.TESTING} off and exactly these nodes granted to the player. */
    private void asPermitted(final PlayerMock player, final PermittedRun body, final String... nodes) throws Exception {
        final PermissionAttachment[] attachments = new PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(this.ess, nodes[i], true);
        }
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = testing;
            for (final PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    /** A command body that is allowed to throw, so a permission-gated case can be driven from a lambda. */
    private interface PermittedRun {
        void run() throws Exception;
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
