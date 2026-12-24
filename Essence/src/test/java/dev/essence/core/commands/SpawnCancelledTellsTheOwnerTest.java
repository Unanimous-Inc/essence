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

import dev.essence.api.v2.events.UserTeleportSpawnEvent;
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /spawn} tells anyone when another plugin refuses the teleport.
 *
 * <p>{@code Commandspawn} asks {@code isSpawnTeleportCancelled} and then does nothing at all when the answer is true -
 * no teleport, no reply to the sender, no line to the player being moved. The command is otherwise careful: a spawn
 * warp whose world is not loaded names the world, a missing warp says so plainly. So the branch a plugin chose is the
 * only silent one, and the player who typed {@code /spawn} stands still with no idea why.
 *
 * <p>Self and other-player forms are pinned because they are different call sites of the same question, and each case
 * proves the player really did not move before it says anything about the reply.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandspawn command;
    private RefusingSpawnTeleports refusals;
    private RefusingPreTeleports preRefusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("spawnCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        final PlayerMock keeper = this.server.addPlayer("spawnCancelledKeeper");
        this.ess.getWarps().setWarp(this.ess.getUser(keeper), "spawn", new Location(this.world, 0.5, 64.0, 0.5));
        this.command = new Commandspawn();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingSpawnTeleports();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
        this.preRefusals = new RefusingPreTeleports();
        this.server.getPluginManager().registerEvents(this.preRefusals, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        if (this.preRefusals != null) {
            HandlerList.unregisterAll(this.preRefusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.refusals.clear();
        this.preRefusals.clear();
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aRefusedSpawnIsAnnouncedAndThePlayerStays() throws Exception {
        final PlayerMock owner = this.server.addPlayer("spawnCancelledOwner");
        owner.teleport(new Location(this.world, 20.5, 64.0, 20.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.spawn", true));
        final User user = this.ess.getUser(owner);
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        try {
            this.command.run(this.server, user, "spawn", new String[] {});
        } catch (final NoChargeException endsTheCommand) {
            // /spawn always ends by throwing this; the dispatcher swallows it, and a test that calls run directly has
            // to do the same or it reports the command's normal exit as a failure.
        }

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a UserTeleportSpawnEvent, so this case cannot"
                + " show what a refused /spawn says");
        assertEquals(20.5, owner.getLocation().getX(), 0.001,
                "the harness never refused the teleport - the player moved - so this case cannot show what a refused"
                        + " /spawn says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/spawn was refused by another plugin and the player was told nothing, so they stand still and cannot"
                        + " tell a refusal from a command that never ran. Said: [" + said + "]");
    }

    @Test
    public void aRefusedSpawnOfAnotherPlayerIsAnnouncedToTheServer() throws Exception {
        final PlayerMock target = this.server.addPlayer("spawnCancelledTarget");
        target.teleport(new Location(this.world, 30.5, 64.0, 30.5));
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());
        this.refusals.refuse(target.getName());

        try {
            this.command.run(this.server, console, "spawn", new String[] {target.getName()});
        } catch (final NoChargeException endsTheCommand) {
            // See the note in the case above: the dispatcher swallows this, so a direct run has to as well.
        }

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a UserTeleportSpawnEvent for the console"
                + " form, so this case cannot show what a refused /spawn <player> says");
        assertEquals(30.5, target.getLocation().getX(), 0.001,
                "the harness never refused the teleport - the player moved - so this case cannot show what a refused"
                        + " /spawn <player> says");
        final String said = this.drain(this.server.getConsoleSender());
        assertTrue(said.contains("another plugin refused it"),
                "/spawn <player> was refused by another plugin and the console was told nothing, so the operator cannot"
                        + " tell a refused teleport from one that happened. Said: [" + said + "]");
    }

    /** A teleport another plugin refuses still tells the operator who typed {@code /spawn <player>}. */
    @Test
    public void aRefusedSpawnOfAnotherPlayerTellsTheOperator() throws Exception {
        final PlayerMock target = this.server.addPlayer("spawnRefusedTarget");
        target.teleport(new Location(this.world, 30.5, 64.0, 30.5));
        final PlayerMock operator = this.server.addPlayer("spawnRefusedOperator");
        this.attachments.add(operator.addAttachment(this.ess, "essence.spawn.others", true));
        final User operatorUser = this.ess.getUser(operator);
        this.preRefusals.refuse(target.getName());
        this.drain(target);
        this.drain(operator);

        Essence.TESTING = false;
        try {
            try {
                this.command.run(this.server, operatorUser, "spawn", new String[] {target.getName()});
            } catch (final NoChargeException endsTheCommand) {
                // /spawn always ends by throwing this; the dispatcher swallows it.
            }
            assertEquals(30.5, target.getLocation().getX(), 0.001,
                    "the harness never refused the teleport - the player moved - so this case cannot show what a "
                            + "refused /spawn <player> says");
            final String targetHeard = this.drain(target);
            assertTrue(targetHeard.contains("did not happen"),
                    "the moved player was not told that the spawn teleport was refused: [" + targetHeard + "]");
            final String operatorHeard = this.drain(operator);
            assertTrue(operatorHeard.contains("did not happen"),
                    "the operator typed /spawn <player> and the move was refused, yet the operator was told nothing, "
                            + "so they cannot tell it from a move that worked: [" + operatorHeard + "]");
        } finally {
            Essence.TESTING = true;
            this.preRefusals.clear();
        }
    }

    private String drain(final ConsoleCommandSenderMock console) {
        final StringBuilder said = new StringBuilder();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = console.nextMessage();
        }
        return said.toString();
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /** Refuses the named player's spawn teleport the way another plugin would, through the cancellable event. */
    private static final class RefusingSpawnTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onSpawnTeleport(final UserTeleportSpawnEvent event) {
            this.events++;
            if (event.getUser() != null && event.getUser().getBase() != null
                    && this.refused.contains(event.getUser().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private boolean sawAnEvent() {
            return this.events > 0;
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
            this.events = 0;
        }
    }

    /** Refuses the named player's teleport at the pre-teleport seam, the way any protection plugin does. */
    private static final class RefusingPreTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreTeleport(final PreTeleportEvent event) {
            if (event.getTeleportee() != null && event.getTeleportee().getBase() != null
                    && this.refused.contains(event.getTeleportee().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
        }
    }
}
