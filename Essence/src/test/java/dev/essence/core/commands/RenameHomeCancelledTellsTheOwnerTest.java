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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /renamehome} tells the player when another plugin refuses the rename.
 *
 * <p>{@code Commandrenamehome#run} returns on a cancelled {@code HomeModifyEvent}, logging only at debug level. Every
 * other refusal on the same path answers the player - a name that is already taken, a name that is a number, a name
 * the store would not write - so the one branch that says nothing is the one another plugin chose. The player is left
 * believing a home moved to a name that does not exist, or looking for the old name that is still there.
 *
 * <p>The refusal is scripted through the event and the case proves the rename really was refused before it says
 * anything about the reply, so a fixture that never fired cannot be read as the defect.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RenameHomeCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandrenamehome command;
    private RefusingHomeModifies refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("renameHomeWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandrenamehome();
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
    public void aRefusedRenameIsAnnouncedAndTheHomeKeepsItsName() throws Exception {
        final PlayerMock owner = this.server.addPlayer("renameHomeRefuseOwner");
        owner.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.renamehome", true));
        final User user = this.ess.getUser(owner);
        user.setHome("base", new Location(this.world, 4.5, 64.0, 4.5));
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        this.command.run(this.server, user, "renamehome", new String[] {"base", "other"});

        assertNotNull(user.getHome("base"),
                "the harness never refused the rename - the home is no longer called base - so this case cannot show"
                        + " what a refused /renamehome says");
        assertNull(user.getHome("other"), "the refused rename created the new name anyway");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/renamehome was refused by another plugin and the player was told nothing, so they believe a home was"
                        + " renamed to a name that does not exist. Said: [" + said + "]");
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

        @EventHandler(priority = EventPriority.LOWEST)
        public void onHomeModify(final HomeModifyEvent event) {
            if (event.getHomeOwner() != null && event.getHomeOwner().getBase() != null
                    && this.refused.contains(event.getHomeOwner().getBase().getName())) {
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
