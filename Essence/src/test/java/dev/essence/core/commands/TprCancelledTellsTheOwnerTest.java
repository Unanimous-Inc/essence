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

import dev.essence.legacy.api.events.UserRandomTeleportEvent;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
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
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tpr} tells anyone when another plugin refuses the random teleport.
 *
 * <p>{@code Commandtpr} returns on a cancelled {@code UserRandomTeleportEvent} without a word, in both its self and its
 * other-player form. Every other refusal on the same path answers - a world that is not loaded names the world, a
 * location the sender may not use names the node - so the branch a plugin chose is the only silent one, and the player
 * stays exactly where they are with nothing to tell a refusal from a command that never ran.
 *
 * <p>Both forms are pinned because they are two separate returns, and each case proves the player really did not move
 * before it says anything about the reply.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TprCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtpr command;
    private RefusingRandomTeleports refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tprCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.ess.getRandomTeleport().setCenter("wild", new Location(this.world, 0.5, 64.0, 0.5));
        this.command = new Commandtpr();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingRandomTeleports();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.refusals.clear();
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
    public void aRefusedRandomTeleportIsAnnouncedAndThePlayerStays() throws Exception {
        final PlayerMock owner = this.server.addPlayer("tprCancelledOwner");
        owner.teleport(new Location(this.world, 20.5, 64.0, 20.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.tpr", true));
        final User user = this.ess.getUser(owner);
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        this.command.run(this.server, user, "tpr", new String[] {"wild"});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a UserRandomTeleportEvent, so this case"
                + " cannot show what a refused /tpr says");
        assertEquals(20.5, owner.getLocation().getX(), 0.001,
                "the harness never refused the teleport - the player moved - so this case cannot show what a refused"
                        + " /tpr says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/tpr was refused by another plugin and the player was told nothing, so they stand where they were and"
                        + " cannot tell a refusal from a command that never ran. Said: [" + said + "]");
    }

    @Test
    public void aRefusedRandomTeleportOfAnotherPlayerIsAnnouncedToTheSender() throws Exception {
        final PlayerMock target = this.server.addPlayer("tprCancelledTarget");
        target.teleport(new Location(this.world, 30.5, 64.0, 30.5));
        final PlayerMock sender = this.server.addPlayer("tprCancelledSender");
        this.attachments.add(sender.addAttachment(this.ess, "essence.tpr", true));
        this.attachments.add(sender.addAttachment(this.ess, "essence.tpr.others", true));
        final User senderUser = this.ess.getUser(sender);
        this.refusals.refuse(target.getName());
        this.drain(sender);

        this.command.run(this.server, senderUser, "tpr", new String[] {"wild", target.getName()});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a UserRandomTeleportEvent for the"
                + " other-player form, so this case cannot show what a refused /tpr <location> <player> says");
        assertEquals(30.5, target.getLocation().getX(), 0.001,
                "the harness never refused the teleport - the player moved - so this case cannot show what a refused"
                        + " other-player /tpr says");
        final String said = this.drain(sender);
        assertTrue(said.contains("another plugin refused it"),
                "/tpr <location> <player> was refused by another plugin and the sender was told nothing, so they believe"
                        + " they moved somebody who never left. Said: [" + said + "]");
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

    /** Refuses the named player's random teleport the way another plugin would, through the cancellable event. */
    private static final class RefusingRandomTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onRandomTeleport(final UserRandomTeleportEvent event) {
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
}
