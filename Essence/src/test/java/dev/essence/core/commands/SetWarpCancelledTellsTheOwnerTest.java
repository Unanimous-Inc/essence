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
import dev.essence.api.v2.events.WarpModifyEvent;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /setwarp} tells the player when another plugin refuses the warp.
 *
 * <p>{@code Commandsetwarp#setWarp} returns on a cancelled {@code WarpModifyEvent} in both of its branches - creating a
 * warp and overwriting one - and says nothing to anyone. Every other refusal on the same path answers the sender, so
 * the branch a plugin chose is the only silent one: the player walks away from {@code /setwarp shop} with no warp and
 * no idea why.
 *
 * <p>Both branches are pinned because they are two separate cancellable paths, and a fix applied to the one someone
 * noticed leaves the other silent. Each case proves the store really did not change before it says anything about the
 * reply.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SetWarpCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandsetwarp command;
    private RefusingWarpChanges refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("setWarpCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandsetwarp();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingWarpChanges();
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
    public void aRefusedWarpIsAnnouncedAndNoWarpIsStored() throws Exception {
        final PlayerMock owner = this.server.addPlayer("setWarpCancelledOwner");
        owner.teleport(new Location(this.world, 8.5, 64.0, 8.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.setwarp", true));
        final User user = this.ess.getUser(owner);
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        this.command.run(this.server, user, "setwarp", new String[] {"shoppit"});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a WarpModifyEvent, so this case cannot show"
                + " what a refused /setwarp says");
        assertFalse(this.ess.getWarps().isWarp("shoppit"),
                "the harness never refused the warp - it is stored - so this case cannot show what a refused"
                        + " /setwarp says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/setwarp was refused by another plugin and the player was told nothing, so they believe a warp is set"
                        + " at a place that has none. Said: [" + said + "]");
    }

    @Test
    public void aRefusedOverwriteIsAnnouncedAndTheWarpKeepsItsPlace() throws Exception {
        final PlayerMock owner = this.server.addPlayer("setWarpOverwriteOwner");
        final User user = this.ess.getUser(owner);
        final Location original = new Location(this.world, 2.5, 64.0, 2.5);
        this.ess.getWarps().setWarp(user, "shoppit", original);
        owner.teleport(new Location(this.world, 8.5, 64.0, 8.5));
        this.attachments.add(owner.addAttachment(this.ess, "essence.setwarp", true));
        this.attachments.add(owner.addAttachment(this.ess, "essence.warp.overwrite.shoppit", true));
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        this.command.run(this.server, user, "setwarp", new String[] {"shoppit"});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a WarpModifyEvent for the overwrite, so this"
                + " case cannot show what a refused overwrite says");
        final Location after = this.ess.getWarps().getWarp("shoppit");
        assertTrue(after.getBlockX() == original.getBlockX() && after.getBlockZ() == original.getBlockZ(),
                "the harness never refused the overwrite - the warp moved - so this case cannot show what a refused"
                        + " overwrite says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "the overwrite of an existing warp was refused by another plugin and the player was told nothing, so"
                        + " they believe /setwarp moved it. Said: [" + said + "]");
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

    /** Refuses the named owner's warp changes the way another plugin would, through the cancellable event. */
    private static final class RefusingWarpChanges implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onWarpModify(final WarpModifyEvent event) {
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
