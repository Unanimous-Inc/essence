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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpall} says how much of the run it actually did instead of announcing one and staying silent about
 * the players it left behind.
 *
 * <p>{@code Commandtpall#teleportAllPlayers} sends "Teleporting all players..." and then {@code continue}s past every
 * player who lacks {@code essence.worlds.<world>} while {@code world-teleport-permissions} is on. The sender reads the
 * announcement and nothing else, so a run that moved one player of three is indistinguishable from a run that moved
 * all three. The sentence the fix sends is JoJo's count wording: how many moved, how many were selected, and the names
 * that were skipped.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so a player standing
 * in another world is always the skipped one here - the case drives the real gate, not a stub of it. Every player is
 * disconnected between cases so that {@code /tpall}'s run over the online users sees only the players the case made.</p>
 *
 * <p>The teleports themselves are refused by a {@code PreTeleportEvent} listener, the seam {@code CommandtpposTest}
 * uses: a move this mock server cannot carry through throws out of the dispatch and would end the run before the
 * sentence under test is reachable. The command now counts the moves that settled, so every dispatched mover here is
 * counted as refused rather than teleported, which is why each case reads "Teleported 0 of ...": the skip is what the
 * case is about, and a run that reported a refused mover as moved would be the lie the other sentence now rules out.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpallNamesTheSkippedWorldTest {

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

        this.here = this.server.addSimpleWorld("tpallHere");
        this.elsewhere = this.server.addSimpleWorld("tpallElsewhere");

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.server.getPluginManager().registerEvents(new RefusingTeleports(), this.ess);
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
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aSkippedPlayerIsCountedAndNamed() throws Exception {
        final PlayerMock sender = this.online("tpallSender", this.here);
        this.online("tpallMoved", this.here);
        this.online("tpallSkipped", this.elsewhere);

        this.runTpall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Teleported 0 of 2"),
                "the sender was told a player moved when the mock refused the only move it attempted: one of the two "
                        + "selected players was dispatched and stayed put, and the sender read [" + said + "]");
        assertTrue(said.contains("tpallSkipped"),
                "the player left behind was not named, so the sender cannot tell who is still standing in the other "
                        + "world: [" + said + "]");
    }

    @Test
    public void aRunThatMovedNobodySaysZero() throws Exception {
        final PlayerMock sender = this.online("tpallZeroSender", this.here);
        this.online("tpallLeftOne", this.elsewhere);
        this.online("tpallLeftTwo", this.elsewhere);

        this.runTpall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Teleported 0 of 2"),
                "a run that could not move anyone still read as a teleport of the whole server: [" + said + "]");
        assertTrue(said.contains("tpallLeftOne") && said.contains("tpallLeftTwo"),
                "both players who stayed behind were not named: [" + said + "]");
    }

    @Test
    public void aRunWithoutSkipsAddsNoCountSentence() throws Exception {
        final PlayerMock sender = this.online("tpallCleanSender", this.here);
        this.online("tpallCleanOne", this.here);
        this.online("tpallCleanTwo", this.here);

        this.runTpall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Teleporting all players"),
                "the run did not announce itself at all: [" + said + "]");
        assertFalse(said.contains("no permission for that world"),
                "nothing was skipped, so the sender must not read a skipped count: [" + said + "]");
    }

    private void runTpall(final PlayerMock sender) throws Exception {
        final Commandtpall command = new Commandtpall();
        command.setEssence(this.ess);
        command.run(this.server, new CommandSource(this.ess, sender), "tpall", new String[0]);
    }

    private PlayerMock online(final String name, final World world) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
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

    /**
     * Refuses every teleport before it starts, so a move the mock server cannot finish never ends the run.
     */
    private static final class RefusingTeleports implements Listener {

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            event.setCancelled(true);
        }
    }
}
