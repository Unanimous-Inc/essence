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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /warp <warp> <player>} without {@code essence.warp.others} (or the deprecated
 * {@code essence.warp.otherplayers}): the named form fell through to {@code warpUser(user, user, ...)}, so the player
 * the moderator named stayed where they stood and the moderator was sent to the warp instead.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandWarpOthersTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private TeleportRecorder recorder;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("warpOthersWorld");
        this.recorder = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.recorder, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetWarps() throws Exception {
        Essence.TESTING = true;
        this.recorder.clear();
        for (final String name : new ArrayList<>(this.ess.getWarps().getList())) {
            this.ess.getWarps().removeWarp(name);
        }
        this.ess.getWarps().reloadConfig();
    }

    @Test
    public void aNamedPlayerIsRefusedWithoutTheOthersNode() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        final PlayerMock sender = this.server.addPlayer("warpSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("warpTarget");
        this.ess.getUser(target);
        sender.clearTeleported();
        this.drain(sender);

        final Commandwarp command = new Commandwarp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            final TranslatableException thrown = assertThrows(TranslatableException.class,
                    () -> command.run(this.server, user, "warp", new String[]{"market", "warpTarget"}),
                    "/warp market Somebody without essence.warp.others teleported the sender and never looked at the "
                            + "player who was named");

            assertEquals(this.expected("noPerm", "essence.warp.others"), plain(thrown.getMessage()));
            assertTrue(this.recorder.preTeleports().isEmpty(),
                    "/warp teleported for a named player the sender may not warp");
            assertFalse(sender.hasTeleported(),
                    "/warp moved the sender to the warp while the player name was ignored");
        } finally {
            Essence.TESTING = true;
        }
    }

    /** The control: with the node the named player is warped and the sender stays put. */
    @Test
    public void aNamedPlayerIsWarpedWithTheOthersNode() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        final PlayerMock sender = this.server.addPlayer("warpSender2");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("warpTarget2");
        this.ess.getUser(target);
        sender.addAttachment(this.ess, "essence.warp.others", true);
        sender.clearTeleported();
        target.clearTeleported();
        this.drain(sender);

        final Commandwarp command = new Commandwarp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            try {
                command.run(this.server, user, "warp", new String[]{"market", "warpTarget2"});
            } catch (final NoChargeException ignored) {
                // the command defers its charge to the teleport, which is what the assertions read
            }

            final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
            assertEquals("warpTarget2", teleport.getTeleportee().getName(),
                    "/warp with essence.warp.others warped somebody other than the named player");
            this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                    "/warp did not resolve the stored warp location for the named player");
            assertFalse(sender.hasTeleported(),
                    "/warp moved the sender even though the named player was the target");
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * A refused warp tells the operator who typed it too, not only the player who stayed where they were.
     */
    @Test
    public void aRefusedWarpTellsTheOperatorWhoTypedIt() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        final PlayerMock sender = this.server.addPlayer("warpRefusedSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("warpRefusedTarget");
        this.ess.getUser(target);
        sender.addAttachment(this.ess, "essence.warp.others", true);
        this.recorder.refuse(true);
        this.drain(sender);
        this.drain(target);

        final Commandwarp command = new Commandwarp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            try {
                command.run(this.server, user, "warp", new String[]{"market", "warpRefusedTarget"});
            } catch (final NoChargeException ignored) {
                // the command defers its charge to the teleport, which is what the assertions read
            }
            final String targetHeard = this.drain(target);
            assertTrue(targetHeard.contains("did not happen"),
                "the moved player was not told that the warp was refused: [" + targetHeard + "]");
            final String operatorHeard = this.drain(sender);
            assertTrue(operatorHeard.contains("did not happen"),
                "the operator typed /warp and the move was refused, yet the operator was told nothing, so they cannot"
                    + " tell it from a move that worked: [" + operatorHeard + "]");
        } finally {
            Essence.TESTING = true;
            this.recorder.refuse(false);
        }
    }

    /**
     * The console form of {@code /warp <warp> <player>} answers a refused move in the log the console operator reads.
     */
    @Test
    public void aRefusedConsoleWarpTellsTheConsoleSender() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        final PlayerMock target = this.server.addPlayer("warpConsoleTarget");
        this.ess.getUser(target);
        this.recorder.refuse(true);
        this.drain(target);
        this.drainConsole();

        final Commandwarp command = new Commandwarp();
        command.setEssence(this.ess);

        try {
            command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "warp",
                    new String[]{"market", "warpConsoleTarget"});
        } catch (final NoChargeException ignored) {
            // the console form defers its charge to the teleport, which is what the assertions read
        } finally {
            this.recorder.refuse(false);
        }
        final String consoleHeard = this.drainConsole();
        assertTrue(consoleHeard.contains("did not happen"),
                "the console typed /warp <warp> <player> and the move was refused, yet the console was told nothing,"
                        + " so the operator cannot tell it from a move that worked: [" + consoleHeard + "]");
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            said.append(plain(message)).append('\n');
            message = player.nextMessage();
        }
        return said.toString();
    }

    private String drainConsole() {
        final StringBuilder said = new StringBuilder();
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        String message = console.nextMessage();
        while (message != null) {
            said.append(plain(message)).append('\n');
            message = console.nextMessage();
        }
        return said.toString();
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    private void assertSameBlock(final Location expected, final Location actual, final String message) {
        assertNotNull(actual, message);
        assertNotNull(actual.getWorld(), message + " (the location has no world)");
        assertEquals(expected.getWorld().getName(), actual.getWorld().getName(), message);
        assertEquals(expected.getBlockX(), actual.getBlockX(), message);
        assertEquals(expected.getBlockY(), actual.getBlockY(), message);
        assertEquals(expected.getBlockZ(), actual.getBlockZ(), message);
    }

    /** Records the teleport targets {@code AsyncTeleport} resolves, so a case can name who was moved and where. */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());
        private volatile boolean refuse;

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
            if (this.refuse) {
                event.setCancelled(true);
            }
        }

        public void refuse(final boolean refuse) {
            this.refuse = refuse;
        }

        public void clear() {
            this.preTeleports.clear();
        }

        public List<PreTeleportEvent> preTeleports() {
            return new ArrayList<>(this.preTeleports);
        }

        public PreTeleportEvent onlyPreTeleport() {
            assertEquals(1, this.preTeleports.size(), "expected exactly one teleport so the resolved warp and the moved "
                    + "player can be read: if the command skipped AsyncTeleport#warp, there is nothing to check");
            return this.preTeleports.get(0);
        }
    }
}
