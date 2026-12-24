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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.World;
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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /home bed} asks the mover for the {@code essence.worlds.<destination>} node when
 * {@code world-home-permissions} is on, the same gate the named-home path in {@code goHome} already applies.
 *
 * <p>The bed branch of {@code Commandhome} teleports to the bed's world without ever consulting the node, so a player
 * whose bed is in another world they have no access to is sent there anyway.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BedHomeWorldGateAsksTheMoverTest {

    private Essence ess;
    private ServerMock server;
    private World here;
    private World elsewhere;
    private Commandhome command;
    private final List<PlayerMock> created = new ArrayList<>();
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.here = this.server.addSimpleWorld("bedGateHere");
        this.elsewhere = this.server.addSimpleWorld("bedGateElsewhere");
        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-home-permissions", true);
        this.command = new Commandhome();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowRealPermissions() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aBedInAnotherWorldWithoutTheNodeIsRefused() throws Exception {
        final PlayerMock player = this.online("bedGateTarget", this.here);
        this.attachments.add(player.addAttachment(this.ess, "essence.home.bed", true));
        player.setBedSpawnLocation(new Location(this.elsewhere, 0.5, 64.0, 0.5), true);
        final User user = this.ess.getUser(player);
        this.drain(player);

        try {
            this.command.run(this.server, user, "home", new String[] {"bed"});
        } catch (final NoChargeException ignored) {
            // the command's normal exit once it has answered
        }

        final String said = this.drain(player);
        assertFalse(said.contains("Teleporting to bed"),
                "the player ran /home bed with world-home-permissions on and was sent to a bed in another world they"
                        + " hold no node for: [" + said + "]");
        assertTrue(said.contains("essence.worlds." + this.elsewhere.getName()),
                "the player ran /home bed with a bed in another world they hold no node for and was told nothing about"
                        + " that node, so they cannot tell what to ask an admin for: [" + said + "]");
    }

    @Test
    public void aBedInAnotherWorldWithTheNodeIsStillAllowed() throws Exception {
        final PlayerMock player = this.online("bedGateAllowed", this.here);
        this.attachments.add(player.addAttachment(this.ess, "essence.home.bed", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.worlds." + this.elsewhere.getName(), true));
        player.setBedSpawnLocation(new Location(this.elsewhere, 0.5, 64.0, 0.5), true);
        final User user = this.ess.getUser(player);
        this.drain(player);

        try {
            this.command.run(this.server, user, "home", new String[] {"bed"});
        } catch (final NoChargeException ignored) {
            // the command's normal exit once it has answered
        }

        final String said = this.drain(player);
        assertFalse(said.contains("essence.worlds." + this.elsewhere.getName()),
                "the player ran /home bed holding the destination node and the move was refused: [" + said + "]");
    }

    private PlayerMock online(final String name, final World world) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(world, 0.5, 64.0, 0.5));
        this.created.add(player);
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
}
