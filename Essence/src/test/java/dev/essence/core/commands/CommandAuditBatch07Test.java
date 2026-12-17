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
import dev.essence.legacy.api.events.KitClaimEvent;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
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
 * Audits the command surface of the seventh ten core commands in alphabetical order:
 * {@code jailedplayers}, {@code jails}, {@code jump}, {@code kick}, {@code kickall}, {@code kill},
 * {@code kit}, {@code kitreset}, {@code kittycannon} and {@code lightning}.
 *
 * <p>Five cases fail before this batch:</p>
 *
 * <ul>
 *   <li>{@code /lightning <player>} from a sender without {@code essence.lightning.others} struck the
 *       sender's own crosshair and said nothing about the player they named.</li>
 *   <li>{@code /jump unlock} toggled right-click jump instead of turning it off, so a player who had it
 *       off ended up with it on. Both words are offered by tab completion.</li>
 *   <li>{@code /kit <kit> <player>} from the console announced a claim that a {@link KitClaimEvent}
 *       listener had cancelled, while the player path stays quiet about the same cancellation.</li>
 *   <li>{@code /kit <kit> <player>} from a sender without {@code essence.kit.others} silently gave the
 *       sender their own kit and never mentioned the player they named.</li>
 *   <li>{@code /kitreset <kit> <player>} had the same silent swap for {@code essence.kitreset.others}.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch07Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "jailedplayers", "jails", "jump", "kick", "kickall", "kill", "kit", "kitreset", "kittycannon",
            "lightning");

    /** The two of the ten with no console form. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("jump", "kittycannon");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch07World");
        this.ess.getKits().addKit("auditkit", Arrays.asList("stone 1"), 0L);
        this.ess.getKits().addKit("auditcancelled", Arrays.asList("stone 1"), 0L);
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
    public void lightningRefusesATargetTheSenderCannotSmite() {
        final PlayerMock sender = this.server.addPlayer("lightningSender");
        final PlayerMock target = this.server.addPlayer("lightningTarget");
        this.ess.getUser(sender);
        this.ess.getUser(target);

        // The console is exempt from permission gates on purpose, so the case has to be a player's source:
        // it is a player who had a bolt dropped at their own crosshair instead of being told why.
        final CommandSource source = new CommandSource(this.ess, sender);
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("lightning").run(this.server, source, "lightning",
                        new String[]{"lightningTarget"}),
                "/lightning <player> from a sender without essence.lightning.others struck the sender's own "
                        + "crosshair instead of saying the target is not theirs to smite");

        assertEquals(this.expected("noPerm", "essence.lightning.others"), plain(thrown.getMessage()));
    }

    @Test
    public void jumpUnlockLeavesRightClickJumpOffAndLockTurnsItOn() throws Exception {
        final PlayerMock player = this.server.addPlayer("jumpPlayer");
        final User user = this.ess.getUser(player);
        this.drain(player);

        user.setRightClickJump(false);
        this.asPermitted(player, () -> this.command("jump").run(this.server, user, "jump",
                new String[]{"unlock"}), "essence.jump.lock");
        assertFalse(user.isFlyClickJump(),
                "/jump unlock turned right-click jump on for a player who had it off");

        this.asPermitted(player, () -> this.command("jump").run(this.server, user, "jump",
                new String[]{"lock"}), "essence.jump.lock");
        assertTrue(user.isFlyClickJump(), "/jump lock did not turn right-click jump on");
    }

    @Test
    public void kitFromTheConsoleDoesNotAnnounceAClaimTheEventCancelled() throws Exception {
        final PlayerMock target = this.server.addPlayer("kitCancelledTarget");
        this.ess.getUser(target);
        final Listener canceller = new Listener() {
            @EventHandler
            public void onClaim(final KitClaimEvent event) {
                event.setCancelled(true);
            }
        };
        this.server.getPluginManager().registerEvents(canceller, this.ess);
        try {
            this.drainConsole();
            this.drain(target);

            this.command("kit").run(this.server, this.console(), "kit",
                    new String[]{"auditcancelled", "kitCancelledTarget"});

            final String told = this.drainConsole();
            assertFalse(told.contains(this.expected("kitGiveTo", "auditcancelled", target.getDisplayName())),
                    "the console said it gave a kit the claim event cancelled. It read: " + told);
            final String received = this.drain(target);
            assertFalse(received.contains(this.expected("kitReceive", "auditcancelled")),
                    "the target was told it received a kit the claim event cancelled. It read: " + received);
        } finally {
            HandlerList.unregisterAll(canceller);
        }
    }

    @Test
    public void kitRefusesATargetTheSenderCannotGiveTo() {
        final PlayerMock sender = this.server.addPlayer("kitGiver");
        final PlayerMock target = this.server.addPlayer("kitReceiver");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("kit").run(this.server, user, "kit", new String[]{"auditkit", "kitReceiver"}),
                "/kit <kit> <player> from a sender without essence.kit.others gave the sender their own kit and "
                        + "said nothing about the player they named");

        assertEquals(this.expected("noPerm", "essence.kit.others"), plain(thrown.getMessage()));
    }

    @Test
    public void kitresetRefusesATargetTheSenderCannotReset() {
        final PlayerMock sender = this.server.addPlayer("kitresetSender");
        final PlayerMock target = this.server.addPlayer("kitresetTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("kitreset").run(this.server, user, "kitreset",
                        new String[]{"auditkit", "kitresetTarget"}),
                "/kitreset <kit> <player> from a sender without essence.kitreset.others reset the sender's own "
                        + "cooldown and said nothing about the player they named");

        assertEquals(this.expected("noPerm", "essence.kitreset.others"), plain(thrown.getMessage()));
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
