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
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the input validation of {@code /tppos}: an argument that cannot name a world and a coordinate that is not a
 * number must come back as a message, not as an exception the command dispatcher turns into "an internal error".
 *
 * <p>A numeric fourth argument is read as a world <em>index</em> by {@code Essence#getWorld}, so a number larger than
 * the loaded world count resolves to nothing and belongs to the same case as a misspelled name. {@code NaN} parses
 * successfully and compares false against every bound, so it has to be rejected explicitly.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code MenuManagerTest}: enabling Essence registers the whole
 * command and permission set, and repeating that per test method exhausts the test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandtpposTest {

    private ServerMock server;
    private Essence ess;
    private Commandtppos command;
    private User user;
    private RefusingTeleports teleports;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.server.addSimpleWorld("tpposWorld");
        this.command = new Commandtppos();
        this.command.setEssence(this.ess);
        this.user = this.ess.getUser(this.server.addPlayer("tpposUser"));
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
    public void unknownWorldNameIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer("10", "64", "10", "nowhere"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void unresolvedWorldIndexIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer("1", "2", "3", "4"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void unknownWorldNameBehindYawAndPitchIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer("10", "64", "10", "0", "0", "nowhere"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void nanOnTheXAxisIsRejected() {
        assertCoordinatesRejected("NaN", "64", "10");
    }

    @Test
    public void nanOnTheYAxisIsRejected() {
        assertCoordinatesRejected("10", "NaN", "10");
    }

    @Test
    public void nanOnTheZAxisIsRejected() {
        assertCoordinatesRejected("10", "64", "NaN");
    }

    @Test
    public void nanAgainstRelativeAxesIsRejected() {
        assertCoordinatesRejected("NaN", "~", "~");
    }

    @Test
    public void consoleUnknownWorldNameIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole("1", "2", "3", "nowhere"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void consoleUnresolvedWorldIndexIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole("1", "2", "3", "4"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void consoleNanIsRejected() {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.runAsConsole("NaN", "2", "3"));
        assertEquals(I18n.tlLiteral("teleportInvalidLocation"), thrown.getMessage());
    }

    /**
     * A teleport another plugin refuses is a normal answer, not a success and not an error: the command used to
     * send "Teleporting..." before the attempt, so the sender kept a message describing a move that never happened.
     */
    @Test
    public void refusedTeleportIsNotAnnouncedAsTeleporting() throws Exception {
        this.drain();
        this.teleports.refuse(this.user.getName());
        try {
            try {
                this.runAsPlayer("10", "64", "10");
            } catch (final NoChargeException deferred) {
                // the command defers its charge to the teleport, which is what the assertions below read
            }
        } finally {
            this.teleports.clear();
        }

        final String said = this.drain();
        assertFalse(said.contains(this.expected("teleporting")),
                "/tppos announced a teleport that another plugin refused: the sender is told the move is happening "
                        + "before it is attempted, and nothing corrects it afterwards");
        assertTrue(said.contains(this.expected("teleportRefused")),
                "/tppos refused to move the player and said nothing about it: " + said);
    }

    private void assertCoordinatesRejected(final String x, final String y, final String z) {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.runAsPlayer(x, y, z));
        assertEquals(I18n.tlLiteral("teleportInvalidLocation"), thrown.getMessage());
    }

    private void runAsPlayer(final String... args) throws Exception {
        this.command.run(this.server, this.user, "tppos", args);
    }

    /** The wording a player reads for a translation key, rendered the way the sender renders it. */
    private String expected(final String key) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key));
    }

    private PlayerMock player() {
        return (PlayerMock) this.user.getBase();
    }

    /** Everything the player has been told since the last drain. */
    private String drain() {
        final StringBuilder said = new StringBuilder();
        String next = this.player().nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = this.player().nextMessage();
        }
        return said.toString();
    }

    private void runAsConsole(final String... args) throws Exception {
        final String[] full = new String[args.length + 1];
        full[0] = this.user.getName();
        System.arraycopy(args, 0, full, 1, args.length);
        this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tppos", full);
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
