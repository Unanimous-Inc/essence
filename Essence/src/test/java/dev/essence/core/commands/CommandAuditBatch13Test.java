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
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the thirteenth ten core commands in alphabetical order: {@code suicide},
 * {@code tempban}, {@code tempbanip}, {@code thunder}, {@code time}, {@code togglejail},
 * {@code toggleshout}, {@code top}, {@code tp} and {@code tpa}.
 *
 * <p>Two cases here failed before this batch:</p>
 *
 * <ul>
 *   <li>{@code /thunder <true|false> <duration>} with a duration that is not a number reached the sender
 *       as {@code Integer.parseInt}'s exception, which the dispatcher reports as an internal error.</li>
 *   <li>{@code /tp} with a coordinate that is not a number did the same through
 *       {@code Double.parseDouble}.</li>
 * </ul>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch13Test {

    /** The ten commands this batch covers. */
    private static final List<String> BATCH = Arrays.asList(
            "suicide", "tempban", "tempbanip", "thunder", "time", "togglejail", "toggleshout", "top", "tp",
            "tpa");

    /** The four of the ten with no console form. {@code /tp} has a console form of its own. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("suicide", "thunder", "top", "tpa");

    private ServerMock server;
    private Essence ess;
    private World world;
    private RefusingTeleports teleports;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch13World");
        this.teleports = new RefusingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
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
        for (final String name : Arrays.asList("tempban", "tempbanip", "togglejail", "tp")) {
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
    public void timeFromTheConsoleReadsTheCurrentTimeOfEveryWorld() throws Exception {
        final World second = this.server.addSimpleWorld("auditBatch13Time");
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "time");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.world.getName()) && said.contains(second.getName()),
                "/time with no arguments did not name every world whose time it read: " + said);
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    /**
     * A sender with no player must still be refused by name. {@code /time}'s per-world refusal built its
     * message from the sender's own player, so a sender that has none died inside the refusal instead of
     * being told which world it may not change.
     */
    @Test
    public void timeRefusesAWorldTheSenderMayNotChangeAndNamesItWithoutAPlayer() throws Exception {
        final boolean previous = this.ess.getSettings().isWorldTimePermissions();
        this.setWorldTimePermissions(true);
        final CommandSource sender = Mockito.mock(CommandSource.class);
        Mockito.when(sender.isAuthorized(Mockito.anyString())).thenReturn(false);
        Mockito.when(sender.isAuthorized("essence.time.set")).thenReturn(true);
        try {
            final TranslatableException refusal = assertThrows(TranslatableException.class,
                    () -> this.command("time").run(this.server, sender, "time", new String[]{"set", "day"}),
                    "/time set day died inside its per-world refusal instead of answering a sender with no player");

            final List<String> worlds = new ArrayList<>();
            for (final World world : this.server.getWorlds()) {
                worlds.add(world.getName());
            }
            Collections.sort(worlds);
            assertTrue(plain(refusal.getMessage()).contains(worlds.get(0)),
                    "/time did not name the world it refused, so the sender cannot tell what is missing: "
                            + plain(refusal.getMessage()));
        } finally {
            this.setWorldTimePermissions(previous);
        }
    }

    @Test
    public void toggleshoutFromTheConsoleTogglesThePlayerNamed() throws Exception {
        final PlayerMock target = this.server.addPlayer("shoutConsoleTarget");
        final User targetUser = this.ess.getUser(target);
        final PluginCommand command = this.server.getPluginCommand("toggleshout");
        assertNotNull(command, "plugin.yml no longer declares /toggleshout");
        // Shout mode is refused to a player the chat gate would not let shout, so this case has to grant the node
        // the gate reads. isAuthorized answers false for every node while Essence.TESTING is set, whatever the
        // player holds, so the flag is cleared for the call and restored after it.
        target.addAttachment(this.ess, "essence.chat.shout", true);

        this.drainConsole();
        Essence.TESTING = false;
        try {
            this.ess.onCommand(this.server.getConsoleSender(), command, "toggleshout",
                    new String[]{"shoutConsoleTarget", "on"});
        } finally {
            Essence.TESTING = true;
        }

        assertTrue(targetUser.isToggleShout(), "the console's /toggleshout <player> on left the player off");
        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("internalError")), said);
    }

    @Test
    public void thunderRefusesADurationThatIsNotANumber() {
        final PlayerMock player = this.server.addPlayer("thunderSender");
        final User user = this.ess.getUser(player);

        assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("thunder").run(this.server, user, "thunder", new String[]{"true", "soon"}),
                "/thunder true soon read its duration with Integer.parseInt, so the sender saw an internal "
                        + "error instead of the usage line");
    }

    @Test
    public void tpRefusesACoordinateThatIsNotANumber() throws Exception {
        final PlayerMock player = this.server.addPlayer("tpSender");
        final User user = this.ess.getUser(player);
        final PermissionAttachment attachment = player.addAttachment(this.ess, "essence.tp.position", true);
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            assertThrows(NotEnoughArgumentsException.class,
                    () -> this.command("tp").run(this.server, user, "tp", new String[]{"1", "2", "north"}),
                    "/tp 1 2 north read its coordinate with Double.parseDouble, so the sender saw an "
                            + "internal error instead of the usage line");
        } finally {
            Essence.TESTING = testing;
            attachment.remove();
        }
    }

    @Test
    public void tpFromTheConsoleRefusesACoordinateThatIsNotANumber() throws Exception {
        final PlayerMock target = this.server.addPlayer("tpConsoleTarget");
        this.ess.getUser(target);

        this.drainConsole();
        this.dispatch(this.server.getConsoleSender(), "tp", "tpConsoleTarget", "1", "2", "north");

        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("internalError")),
                "/tp <player> 1 2 north from the console arrived as an internal error: " + said);
        assertTrue(said.contains(this.expected("commandHelpLine1", "tp")),
                "/tp <player> 1 2 north from the console did not answer with the usage line: " + said);
    }

    @Test
    public void tpaRefusesAPlayerWhoIgnoresTheSender() throws Exception {
        final PlayerMock requester = this.server.addPlayer("tpaIgnoredRequester");
        final PlayerMock target = this.server.addPlayer("tpaIgnoringTarget");
        final User requesterUser = this.ess.getUser(requester);
        final User targetUser = this.ess.getUser(target);
        targetUser.setIgnoredPlayer(requesterUser, true);
        this.drain(requester);
        this.drain(target);

        final PermissionAttachment requesterNode = requester.addAttachment(this.ess, "essence.tpa", true);
        final PermissionAttachment targetNode = target.addAttachment(this.ess, "essence.tpaccept", true);
        final TranslatableException refused;
        Essence.TESTING = false;
        try {
            refused = assertThrows(TranslatableException.class,
                    () -> this.command("tpa").run(this.server, requesterUser, "tpa",
                            new String[]{target.getName()}),
                    "/tpa to a player who ignores the sender answered requestSent while no request existed: the "
                            + "ignore check wrapped only the request, and the confirmation sat outside it");
        } finally {
            Essence.TESTING = true;
            requesterNode.remove();
            targetNode.remove();
        }

        assertEquals(this.expected("tradeIgnored"), plain(refused.getMessage()));
        assertTrue(targetUser.getPendingTpaKeys().isEmpty(),
                "/tpa left a request queued for a player who ignores the sender: " + targetUser.getPendingTpaKeys());
    }

    @Test
    public void thunderForADurationStartsTheStormInsteadOfClearingIt() throws Exception {
        final PlayerMock sender = this.server.addPlayer("thunderForDuration");
        final User user = this.ess.getUser(sender);
        sender.teleport(this.world.getSpawnLocation());
        final World current = user.getWorld();
        current.setThundering(false);
        this.drain(sender);

        this.command("thunder").run(this.server, user, "thunder", new String[]{"300"});

        assertTrue(current.isThundering(),
                "/thunder 300 cleared the thunder instead of starting it: every first word but \"true\" was read as "
                        + "false, so a sender asking for a storm got the opposite");
        assertEquals(6000, current.getThunderDuration(),
                "/thunder 300 did not set the storm to last 300 seconds");
        assertTrue(this.drain(sender).contains("300"),
                "the sender was not told how long the thunder lasts");
    }

    /**
     * {@code /tp <player> x y z} said "Teleporting..." before the teleport was attempted, so a refusal from
     * another plugin left the sender holding a message about a move that never happened. The sibling
     * {@code /tp <x y z>} branch already speaks from the future; this one has to as well.
     */
    @Test
    public void tpToCoordinatesSpeaksOnlyOnceTheTeleportHappened() throws Exception {
        final PlayerMock sender = this.server.addPlayer("tpSpeakSender");
        final PlayerMock target = this.server.addPlayer("tpSpeakTarget");
        final User user = this.ess.getUser(sender);
        this.ess.getUser(target);
        sender.teleport(this.world.getSpawnLocation());
        this.drain(sender);
        this.teleports.refuse(target.getName());

        final PermissionAttachment others = sender.addAttachment(this.ess, "essence.tp.others", true);
        final PermissionAttachment position = sender.addAttachment(this.ess, "essence.tp.position", true);
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            this.command("tp").run(this.server, user, "tp", new String[]{target.getName(), "10", "64", "10"});
        } finally {
            Essence.TESTING = testing;
            this.teleports.clear();
            others.remove();
            position.remove();
        }

        final String said = this.drain(sender);
        assertFalse(said.contains(this.expected("teleporting")),
                "/tp <player> x y z told the sender the teleport was under way before it was attempted, and nothing "
                        + "corrected it when another plugin refused the move: " + said);
    }

    /**
     * A teleport future is completed by the library that runs the teleport, and a refusal is a send to a player:
     * completed on a worker thread, that send has to be moved to the primary thread rather than written to the
     * connection from there. The future is completed from a thread that is not the server's, which is the shape the
     * library has when the chunk load finishes on a worker.
     */
    @Test
    public void aRefusedTeleportCompletedOffThreadIsSentOnThePrimaryThread() throws Exception {
        final PlayerMock target = this.server.addPlayer("refusedOffThreadTarget");
        final User user = this.ess.getUser(target);
        this.drain(target);
        final CompletableFuture<Boolean> future = this.command("tp")
                .getNewTeleportFuture(user, new CommandSource(this.ess, this.server.getConsoleSender()), "tp");

        final Thread completing = new Thread(() -> future.complete(Boolean.FALSE), "off-thread-teleport");
        completing.start();
        completing.join();

        assertFalse(this.drain(target).contains(this.expected("teleportRefused")),
                "the refusal reached the player from the thread that completed the future: a player's connection is "
                        + "written from the primary thread, so a send from the completing thread is a send from a "
                        + "worker whenever the library finishes the teleport there");
        this.server.getScheduler().performTicks(1L);
        assertTrue(this.drain(target).contains(this.expected("teleportRefused")),
                "the refusal was dropped instead of being scheduled: a player whose teleport was refused is then "
                        + "told nothing at all");
    }

    /**
     * The other half of the same helper: completed on the primary thread, the refusal goes out inline, so a refused
     * {@code /tp} answers in the same tick as every other line the command gives and no announcement moves.
     */
    @Test
    public void aRefusedTeleportCompletedOnThePrimaryThreadIsSentAtOnce() throws Exception {
        final PlayerMock target = this.server.addPlayer("refusedOnThreadTarget");
        final User user = this.ess.getUser(target);
        this.drain(target);
        final CompletableFuture<Boolean> future = this.command("tp")
                .getNewTeleportFuture(user, new CommandSource(this.ess, this.server.getConsoleSender()), "tp");

        future.complete(Boolean.FALSE);

        assertTrue(this.drain(target).contains(this.expected("teleportRefused")),
                "a refusal completed on the primary thread was deferred to a later tick, so every announcement the "
                        + "command makes moves away from the answer it belongs to");
    }

    /**
     * The seam itself, with a sink that records the thread it ran on rather than only that a line arrived: completed
     * on a worker thread, the send is scheduled and runs on the primary thread; completed on the primary thread, it
     * runs inline so nothing moves a tick later.
     */
    @Test
    public void thePrimaryThreadSendRunsTheSinkOnThePrimaryThreadAndDefersItFromAWorker() throws Exception {
        final EssenceCommand tp = this.command("tp");
        final boolean[] ran = new boolean[1];
        final boolean[] onPrimary = new boolean[1];
        final Thread[] ranOn = new Thread[1];
        final Runnable sink = () -> {
            ran[0] = true;
            onPrimary[0] = Bukkit.isPrimaryThread();
            ranOn[0] = Thread.currentThread();
        };

        final Thread worker = new Thread(() -> tp.sendOnPrimaryThread(sink), "off-thread-send");
        worker.start();
        worker.join();

        assertFalse(ran[0],
                "the send ran on the worker that asked for it: a send to a player from a worker writes a connection "
                        + "off the primary thread, which is what the seam exists to stop");
        this.server.getScheduler().performTicks(1L);
        assertTrue(ran[0], "the deferred send never ran: a scheduled send has to reach the player on the next tick");
        assertTrue(onPrimary[0],
                "the deferred send ran on " + ranOn[0].getName() + ", not the primary thread: scheduling it is the "
                        + "point, and a sink that runs anywhere else is the same defect one tick later");

        final boolean[] inlineRan = new boolean[1];
        final boolean[] inlinePrimary = new boolean[1];
        tp.sendOnPrimaryThread(() -> {
            inlineRan[0] = true;
            inlinePrimary[0] = Bukkit.isPrimaryThread();
        });
        assertTrue(inlineRan[0],
                "a send asked for on the primary thread was deferred instead of run inline, so every announcement "
                        + "moves a tick away from the answer it belongs to");
        assertTrue(inlinePrimary[0], "the inline send did not run on the primary thread");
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

    /** Flips {@code world-time-permissions}, which the settings read on every call. */
    private void setWorldTimePermissions(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("world-time-permissions", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field", ex);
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

    /**
     * Refuses every teleport for the player named, the way a plugin that cancels {@link PreTeleportEvent} does.
     */
    public static class RefusingTeleports implements Listener {
        private final Set<String> refused = Collections.synchronizedSet(new HashSet<String>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            if (this.refused.contains(event.getTeleportee().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        public void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        public void clear() {
            this.refused.clear();
        }
    }
}
