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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.events.UserTeleportHomeEvent;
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
 * Pins what {@code /home <name>} tells the player when another plugin refuses the teleport.
 *
 * <p>{@code Commandhome#goHome} fires {@code UserTeleportHomeEvent} and answers nothing when it is cancelled - the whole
 * teleport, the metrics increment and the {@code teleportHome} line sit inside {@code if (!event.isCancelled())} with no
 * else. Every other refusal on the same path names itself, so the branch a plugin chose is the only silent one: the
 * player stays where they are and cannot tell a refusal from a command that never ran.
 *
 * <p>The bed branch of the same command has the same shape behind {@code PaperLib.getBedSpawnLocationAsync}, which this
 * suite cannot complete; it is fixed in the same head and stated in the body as not pinned here.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HomeCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandhome command;
    private RefusingHomeTeleports refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("homeCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandhome();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingHomeTeleports();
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
    public void aRefusedHomeTeleportIsAnnouncedAndThePlayerStays() throws Exception {
        final PlayerMock owner = this.server.addPlayer("homeCancelledOwner");
        owner.teleport(new Location(this.world, 20.5, 64.0, 20.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.home", true));
        final User user = this.ess.getUser(owner);
        user.setHome("base", new Location(this.world, 2.5, 64.0, 2.5));
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        try {
            this.command.run(this.server, user, "home", new String[] {"base"});
        } catch (final NoChargeException endsTheCommand) {
            // /home always ends by throwing this; the dispatcher swallows it, and a direct run has to as well.
        }

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a UserTeleportHomeEvent, so this case cannot"
                + " show what a refused /home says");
        assertEquals(20.5, owner.getLocation().getX(), 0.001,
                "the harness never refused the teleport - the player moved - so this case cannot show what a refused"
                        + " /home says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/home was refused by another plugin and the player was told nothing, so they stand where they were and"
                        + " cannot tell a refusal from a command that never ran. Said: [" + said + "]");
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

    /** Refuses the named player's home teleport the way another plugin would, through the cancellable event. */
    private static final class RefusingHomeTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onHomeTeleport(final UserTeleportHomeEvent event) {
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
