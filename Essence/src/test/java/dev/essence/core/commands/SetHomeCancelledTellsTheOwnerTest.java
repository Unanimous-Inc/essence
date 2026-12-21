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

import dev.essence.api.v2.events.HomeModifyEvent;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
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

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /sethome} tells the player when another plugin refuses the home.
 *
 * <p>{@code Commandsethome#run} returns on a cancelled {@code HomeModifyEvent}, logging only at debug level. Every
 * other refusal on the same path answers the player - an unsafe location speaks {@code unsafeTeleportDestination}, a
 * name the store would not write speaks through the store, a name that clashes is named - so the branch a plugin chose
 * is the only silent one. The player is left with no home and no idea why the command did nothing.
 *
 * <p>The refusal is scripted through the event and the case proves the home really was not recorded before it says
 * anything about the reply, so a fixture that never fired cannot be read as the defect.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SetHomeCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandsethome command;
    private RefusingHomeModifies refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("setHomeCancelledWorld");
        this.world.getBlockAt(4, 63, 4).setType(Material.STONE);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandsethome();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingHomeModifies();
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
    public void aRefusedHomeIsAnnouncedAndNoHomeIsRecorded() throws Exception {
        final PlayerMock owner = this.server.addPlayer("setHomeRefuseOwner");
        owner.setGameMode(GameMode.CREATIVE);
        owner.setAllowFlight(true);
        owner.teleport(new Location(this.world, 4.5, 64.0, 4.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.sethome", true));
        final User user = this.ess.getUser(owner);
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        // The cancelled branch ends by throwing NoChargeException, which the dispatcher catches ahead of its charge:
        // driving run() directly means catching it here, or the case sees the throw instead of the refusal.
        try {
            this.command.run(this.server, user, "sethome", new String[] {"base"});
        } catch (final NoChargeException expected) {
            // Nothing was charged, which is half of what this branch promises; the assertion below is the other half.
        }

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a HomeModifyEvent, so this case cannot show"
                + " what a refused /sethome says");
        assertNull(user.getHome("base"),
                "the harness never refused the home - it is recorded - so this case cannot show what a refused"
                        + " /sethome says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/sethome was refused by another plugin and the player was told nothing, so they believe a home is set"
                        + " at a place that has none. Said: [" + said + "]");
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

    /** Refuses the named owner's home changes the way another plugin would, through the cancellable event. */
    private static final class RefusingHomeModifies implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onHomeModify(final HomeModifyEvent event) {
            this.events++;
            if (event.getHomeOwner() != null && event.getHomeOwner().getBase() != null
                    && this.refused.contains(event.getHomeOwner().getBase().getName())) {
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
