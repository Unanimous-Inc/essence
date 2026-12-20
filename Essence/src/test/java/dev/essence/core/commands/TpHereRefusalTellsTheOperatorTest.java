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
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tphere <player>} tells the person who typed it when the teleport is refused.
 *
 * <p>{@code Commandtphere} hands the teleport {@code getNewTeleportFuture(player, …)} — a future bound to the player
 * being <em>moved</em> — so a refusal sends "The teleport did not happen." to the bystander and <b>nothing at all</b>
 * to the operator who asked for it. On success {@code AsyncTeleport#teleportPlayer} answers both sides, which is what
 * makes the refusal the only silent branch. This is the same shape as {@code /tp <player> <target>}, from the other
 * end: the person acting on the outcome is the one who is not told.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpHereRefusalTellsTheOperatorTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtphere command;
    private RefusingTeleports teleports;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tpHereWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandtphere();
        this.command.setEssence(this.ess);
        this.teleports = new RefusingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.teleports != null) {
            HandlerList.unregisterAll(this.teleports);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.teleports.clear();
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
    public void aRefusedBringIsAnnouncedToTheOperator() throws Exception {
        final User operator = this.operator("tpHereRefuseOp", "essence.tphere");
        final PlayerMock moved = this.player("tpHereRefuseMoved", 120.5, 70.0, -80.5);
        final Location before = moved.getLocation();
        this.teleports.refuse(moved.getName());
        this.drain((PlayerMock) operator.getBase());
        this.drain(moved);

        try {
            this.command.run(this.server, operator, "tphere", new String[] {moved.getName()});
        } catch (final NoChargeException ignored) {
            // The command defers its charge to the teleport, which this case refuses.
        }

        assertEquals(before, moved.getLocation(),
                "the harness never refused the bring - the player moved - so this case cannot show what a refused"
                        + " /tphere says");
        final String said = this.drain((PlayerMock) operator.getBase());
        assertTrue(said.contains("did not happen"),
                "/tphere <player> was refused and the operator who asked for it was told nothing, while the player who"
                        + " stayed put is the one who heard the refusal: the future this command hands the teleport is"
                        + " bound to the player being moved. Operator heard: [" + said + "]");
    }

    private User operator(final String name, final String node) {
        final PlayerMock player = this.server.addPlayer(name);
        this.world.loadChunk(0, 0);
        player.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        this.attachments.add(player.addAttachment(this.ess, node, true));
        return this.ess.getUser(player);
    }

    private PlayerMock player(final String name, final double x, final double y, final double z) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = new Location(this.world, x, y, z);
        this.world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        return player;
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

    /**
     * Refuses the bring the way another plugin would: a cancelled {@code PreTeleportEvent} answers the future with
     * false, which is the refusal this case is about.
     */
    private static final class RefusingTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreTeleport(final PreTeleportEvent event) {
            if (this.refused.contains(event.getTeleportee().getBase().getName())) {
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
