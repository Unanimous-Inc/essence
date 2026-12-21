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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpahere} asks the player it is inviting for the node of the world they would travel to.
 *
 * <p>{@code Commandtpahere:33} reads {@code !user.isAuthorized("essence.worlds." + user.getWorld().getName())} — the
 * requester, in the requester's own world — while the player who would travel is {@code player}. The gate runs at
 * request time, before anyone has accepted, and that is the right moment: the node belongs to the traveller, so a
 * request that could never be fulfilled should not be sent at all, and the requester should hear so while it is still
 * their own act. Today it is the requester's own-world node that decides, which refuses a request the traveller could
 * honestly fulfil and sends one they could not.</p>
 *
 * <p>The invitation is the only trace a request leaves, so the case reads the invited player's reply for the request
 * and asserts on the requester's refusal, never on travel. {@code User.isAuthorized} answers false for every node while
 * {@code Essence.TESTING} is set, so the nodes are granted on real attachments and {@code Essence.TESTING} is cleared
 * while the command runs.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpahereGateAsksTheInvitedTest {

    private static final String REQUESTER_WORLD_NODE = "essence.worlds.tpahereHere";

    private Essence ess;
    private ServerMock server;
    private World here;
    private World elsewhere;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.here = this.server.addSimpleWorld("tpahereHere");
        this.elsewhere = this.server.addSimpleWorld("tpahereElsewhere");

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void anInvitedPlayerWhoHoldsTheNodeIsAskedEvenWhenTheRequesterDoesNot() {
        final PlayerMock requester = this.online("tpahereBareRequester", this.here, false);
        final PlayerMock invited = this.online("tpahereAllowed", this.elsewhere, true);

        assertDoesNotThrow(() -> this.runTpahere(requester, invited),
                "the request was refused because the requester holds no node for the world they are already standing "
                        + "in, though the player being asked holds it");
        assertTrue(this.messages(invited).contains("has requested that you teleport"),
                "the request never reached the player who could fulfil it: [" + this.messages(invited) + "]");
    }

    @Test
    public void anInvitedPlayerWithoutTheNodeIsNotAsked() {
        final PlayerMock requester = this.online("tpahereRequester", this.here, true);
        final PlayerMock invited = this.online("tpahereStuck", this.elsewhere, false);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.runTpahere(requester, invited),
                "a request was sent to a player who holds no node for the world they would travel to, because the "
                        + "gate asked the requester about their own world");
        assertEquals("noPerm", refused.getTlKey(),
                "the refusal came back as something other than the missing-permission answer: " + refused.getTlKey());
        assertFalse(this.messages(invited).contains("has requested that you teleport"),
                "the request was sent before the refusal: [" + this.messages(invited) + "]");
    }

    private void runTpahere(final PlayerMock requester, final PlayerMock invited) throws Exception {
        final Commandtpahere command = new Commandtpahere();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, this.ess.getUser(requester), "tpahere", new String[]{invited.getName()});
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final World world, final boolean destinationNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        player.addAttachment(this.ess, "essence.tpaccept", true);
        if (destinationNode) {
            player.addAttachment(this.ess, REQUESTER_WORLD_NODE, true);
        }
        this.created.add(player);
        return player;
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
