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
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /back <player>} answers the operator who typed it when the back teleport is refused.
 *
 * <p>{@code teleportBack} builds its future with the moved player as the teleportee
 * ({@code getNewTeleportFuture(user, sender, ...)}), so on a refused back the player who was to move reads
 * {@code teleportRefused} and the operator reads only the {@code backOther} line that announced the attempt - nothing
 * telling them the move did not happen.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BackOtherRefusalTellsTheOperatorTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandback command;
    private RefusingTeleports teleports;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("backOtherWorld");
        this.command = new Commandback();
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
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aRefusedBackForANamedPlayerTellsTheOperator() throws Exception {
        final PlayerMock operator = this.server.addPlayer("backOperator");
        operator.addAttachment(this.ess, "essence.back.others", true);
        operator.addAttachment(this.ess, "essence.back.into.backOtherWorld", true);
        final User operatorUser = this.ess.getUser(operator);
        final PlayerMock target = this.server.addPlayer("backTarget");
        final User targetUser = this.ess.getUser(target);
        this.world.loadChunk(0, 0);
        this.world.loadChunk(4, 4);
        target.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        targetUser.setLastLocation(new Location(this.world, 40.5, 64.0, 40.5));
        final Location before = target.getLocation();
        this.teleports.refuse(target.getName());
        this.drain(operator);
        this.drain(target);

        try {
            this.command.run(this.server, operatorUser, "back", new String[] {target.getName()});
        } catch (final NoChargeException ignored) {
            // the command answers the charge through the teleport, which this case refuses
        }

        assertEquals(before, target.getLocation(),
                "the harness never refused the move - the player moved - so this case cannot show what a refused"
                        + " back says");
        final String targetHeard = this.drain(target);
        assertTrue(targetHeard.contains("did not happen"),
                "the moved player was not told that the back teleport was refused: [" + targetHeard + "]");
        final String operatorHeard = this.drain(operator);
        assertTrue(operatorHeard.contains("did not happen"),
                "the operator typed /back <player> and the move was refused, yet the operator was told nothing, so"
                        + " they cannot tell the refusal from a move that worked: [" + operatorHeard + "]");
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
     * Refuses the teleport the way another plugin would: a cancelled {@code PreTeleportEvent} answers the future with
     * false, which is the refusal this case is about.
     */
    private static final class RefusingTeleports implements Listener {
        private volatile String refused;

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            if (event.getTeleportee().getBase().getName().equals(this.refused)) {
                event.setCancelled(true);
            }
        }

        private void refuse(final String playerName) {
            this.refused = playerName;
        }

        private void clear() {
            this.refused = null;
        }
    }
}
