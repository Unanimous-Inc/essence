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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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
 * Pins who hears that a {@code /tpohere <player>} was refused: the player who stayed where they were, and the operator
 * who asked for the bring.
 *
 * <p>{@code Commandtpohere:31} handed the teleport {@code getNewTeleportFuture(user, …)} — a future bound to the
 * <em>sender</em> — while the teleport is the other player's. A refusal sends "The teleport did not happen." to the
 * sender and <b>nothing</b> to the player who did not move; on success {@code AsyncTeleport} answers both sides, so the
 * refusal is the only silent branch, and it is silent to the person the command was about. {@code /tphere} carried the
 * same fault the other way round and was fixed by binding the future to the player being moved and telling the sender
 * too; this is the same fix on the same shape, which is why both sides are asserted here.</p>
 *
 * <p>The bring is refused at {@code PreTeleportEvent}, the seam {@code TpHereRefusalTellsTheOperatorTest} uses: the mock
 * server cannot carry a move through, and every case first proves the player really did stay put, so the sentence under
 * test is reached by a refusal and not by a success.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpohereRefusalTellsTheMoverAndTheOperatorTest {

    private Essence ess;
    private ServerMock server;
    private World world;
    private Commandtpohere command;
    private RefusingTeleports teleports;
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

        this.world = this.server.addSimpleWorld("tpohereTellWorld");
        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", false);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.command = new Commandtpohere();
        this.command.setEssence(this.ess);
        this.teleports = new RefusingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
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

    @BeforeEach
    public void refuseEveryBring() {
        this.teleports.clear();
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
    public void aRefusedBringIsAnnouncedToThePlayerWhoStayedPut() throws Exception {
        final PlayerMock operator = this.online("tpohereTellOperator", 0.5, 64.0, 0.5);
        final PlayerMock moved = this.online("tpohereTellMoved", 120.5, 70.0, -80.5);
        final Location before = moved.getLocation();
        this.teleports.refuse(moved.getName());
        drain(operator);
        drain(moved);

        this.runTpohere(operator, moved);

        assertEquals(before, moved.getLocation(),
                "the harness never refused the bring - the player moved - so this case cannot show what a refused"
                        + " /tpohere says");
        final String heard = drain(moved);
        assertTrue(heard.contains("did not happen"),
                "/tpohere was refused and the player who stayed where they were heard nothing, because the future the"
                        + " command hands the teleport is bound to the sender: [" + heard + "]");
    }

    @Test
    public void aRefusedBringIsAnnouncedToTheOperatorWhoAsked() throws Exception {
        final PlayerMock operator = this.online("tpohereTellBareOperator", 0.5, 64.0, 0.5);
        final PlayerMock moved = this.online("tpohereTellOtherMoved", 120.5, 70.0, -80.5);
        this.teleports.refuse(moved.getName());
        drain(operator);
        drain(moved);

        this.runTpohere(operator, moved);

        final String heard = drain(operator);
        assertTrue(heard.contains("did not happen"),
                "the operator asked for a bring that was refused and was told nothing, so they cannot tell it from a"
                        + " bring that worked: [" + heard + "]");
    }

    private void runTpohere(final PlayerMock operator, final PlayerMock moved) throws Exception {
        Essence.TESTING = false;
        try {
            this.command.run(this.server, this.ess.getUser(operator), "tpohere", new String[]{moved.getName()});
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final double x, final double y, final double z) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = new Location(this.world, x, y, z);
        this.world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        this.created.add(player);
        return player;
    }

    private static String drain(final PlayerMock player) {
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
            if (this.refused.contains(event.getTeleportee().getName())) {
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
