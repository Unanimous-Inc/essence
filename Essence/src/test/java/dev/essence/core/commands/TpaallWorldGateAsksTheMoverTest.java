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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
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

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpaall} asks the {@code essence.worlds.*} node of the player the request would move, in the world
 * that player would enter, whoever typed the command.
 *
 * <p>The gate read {@code sender.getSender().equals(target.getBase()) && ...}, so it only ran when the sender was the
 * destination user: an operator's {@code /tpaall <player>} skipped the world-permission gate for every player it
 * touched, sending a teleport-here request to players who hold no node for the destination world. The parallel
 * {@code /tpall} gate was fixed in the same family to ask the mover; this pins the same rule here.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpaallWorldGateAsksTheMoverTest {

    private Essence ess;
    private ServerMock server;
    private World here;
    private World elsewhere;
    private final List<PlayerMock> created = new ArrayList<>();
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.here = this.server.addSimpleWorld("tpaallGateHere");
        this.elsewhere = this.server.addSimpleWorld("tpaallGateElsewhere");
        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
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
    public void aMoverWithoutTheDestinationNodeIsNotSentTheRequest() throws Exception {
        final PlayerMock target = this.online("tpaallGateTarget", this.here, false);
        final PlayerMock stuck = this.online("tpaallGateStuck", this.elsewhere, false);
        this.drain(stuck);

        this.command().run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tpaall",
                new String[] {target.getName()});

        final String said = this.drain(stuck);
        assertFalse(said.contains("requested that you teleport"),
                "the console ran /tpaall <player> and a player in another world with no node for the destination was "
                        + "sent a teleport-here request anyway: [" + said + "]");
    }

    @Test
    public void aMoverWithTheNodeIsStillSentTheRequest() throws Exception {
        final PlayerMock target = this.online("tpaallGateAllowedTarget", this.here, false);
        final PlayerMock mover = this.online("tpaallGateAllowedMover", this.elsewhere, false);
        this.attachments.add(mover.addAttachment(this.ess, "essence.worlds." + this.here.getName(), true));
        this.drain(mover);

        this.command().run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tpaall",
                new String[] {target.getName()});

        final String said = this.drain(mover);
        assertTrue(said.contains("requested that you teleport"),
                "a mover who holds the destination node was not sent the request, so the gate is refusing players it "
                        + "should admit: [" + said + "]");
    }

    private Commandtpaall command() {
        final Commandtpaall command = new Commandtpaall();
        command.setEssence(this.ess);
        return command;
    }

    private PlayerMock online(final String name, final World world, final boolean grantDestinationNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(world, 12.5, 64.0, 12.5));
        this.ess.getUser(player);
        if (grantDestinationNode) {
            this.attachments.add(player.addAttachment(this.ess, "essence.worlds." + this.here.getName(), true));
        }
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
