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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the eighth ten core commands in alphabetical order: {@code list},
 * {@code loom}, {@code mail}, {@code me}, {@code more}, {@code motd}, {@code msg}, {@code msgtoggle},
 * {@code mute} and {@code near}.
 *
 * <p>Three cases fail before this batch:</p>
 *
 * <ul>
 *   <li>{@code /mute <player> <reason>} announced the mute through {@code muteNotify}, which has two
 *       slots, while {@code muteNotifyReason} - the key that carries the reason - was never used, so a
 *       holder of {@code essence.mute.notify} read that a mute had happened but not why.</li>
 *   <li>{@code /near <player>} from a sender without {@code essence.near.others} swallowed the name and
 *       answered with the sender's own neighbours, so the sender could not tell that the player they
 *       named had been ignored.</li>
 *   <li>{@code /near <radius>} squared the radius in a {@code long}, so a radius above
 *       3,037,000,499 wrapped to a negative and the answer was "nobody nearby" with a player standing
 *       next to the sender.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch08Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "list", "loom", "mail", "me", "more", "motd", "msg", "msgtoggle", "mute", "near");

    /** The two of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("loom", "more");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch08World");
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
    public void muteTellsTheNotifyNodeTheReasonItWasGiven() throws Exception {
        final PlayerMock target = this.server.addPlayer("muteTarget");
        this.ess.getUser(target);
        final PlayerMock watcher = this.server.addPlayer("muteWatcher");
        this.ess.getUser(watcher);
        this.drain(watcher);

        this.asPermitted(watcher, () -> this.command("mute").run(this.server, this.console(), "mute",
                new String[]{"muteTarget", "griefing"}), "essence.mute.notify");

        final String said = this.drain(watcher);
        assertTrue(said.contains("griefing"),
                "/mute with a reason did not tell a holder of essence.mute.notify what the reason was. "
                        + "It read: " + said);
    }

    @Test
    public void nearRefusesATargetTheSenderCannotLookAt() {
        final PlayerMock sender = this.server.addPlayer("nearSender");
        final PlayerMock target = this.server.addPlayer("nearTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("near").run(this.server, user, "near", new String[]{"nearTarget"}),
                "/near <player> from a sender without essence.near.others listed the sender's own "
                        + "neighbours instead of saying the target is not theirs to look at");

        assertEquals(this.expected("noPerm", "essence.near.others"), plain(thrown.getMessage()));
    }

    @Test
    public void nearWithARadiusTooBigToSquareStillListsThePlayerNextToYou() throws Exception {
        final PlayerMock sender = this.server.addPlayer("nearWideSender");
        final PlayerMock neighbour = this.server.addPlayer("nearWideNeighbour");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(neighbour);
        sender.teleport(neighbour.getLocation());
        this.drain(sender);

        this.asPermitted(sender, () -> this.command("near").run(this.server, user, "near",
                new String[]{"4000000000"}), "essence.near.maxexempt");

        final String said = this.drain(sender);
        assertTrue(said.contains(plain(neighbour.getDisplayName())),
                "/near with a radius whose square does not fit in a long answered that nobody was "
                        + "nearby, with nearWideNeighbour standing next to the sender. It read: " + said);
    }

    /** Dispatches a bare command from a sender, the way the server would. */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    private CommandSource console() {
        return new CommandSource(this.ess, this.server.getConsoleSender());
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
