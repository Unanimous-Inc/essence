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
import dev.essence.core.TestTeardown;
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
 * Pins that {@code /kickall} says how much of the sweep it did instead of claiming the server was emptied.
 *
 * <p>{@code Commandkickall} sends "Kicked all players from server." after passing over every holder of
 * {@code essence.kickall.exempt} and the sender without a word, so a run that left staff online reads exactly like one
 * that emptied the server. The counted sentence replaces the claim: how many were kicked, how many were considered, and
 * - only when something was passed over - the names that were exempt.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so the exemption is
 * granted on a real attachment around each case and {@code Essence.TESTING} is cleared while the command runs. The
 * sender is excluded from the population {@code /kickall} reports, because the command passes over them deliberately
 * rather than exempting them - which is why the none-skipped case gives the sender the exempt node itself: if the
 * self-skip were reported as an exemption, that case would read "Kicked 2 of 2 - exempt: kickAllSender".</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KickAllCountsTheExemptTest {

    private Essence ess;
    private ServerMock server;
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
    public void anExemptPlayerIsCountedAndNamed() throws Exception {
        final PlayerMock sender = this.online("kickAllSender", false);
        this.online("kickAllExempt", true);
        this.online("kickAllNormal", false);

        this.runKickall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Kicked 1 of 2"),
                "the sender was never told how much of the sweep happened: one of the two considered players was kicked "
                        + "and the sender read [" + said + "]");
        assertTrue(said.contains("kickAllExempt"),
                "the player left online was not named, so the sender cannot tell who is still standing: [" + said + "]");
    }

    @Test
    public void aSweepThatKickedNobodySaysZero() throws Exception {
        final PlayerMock sender = this.online("kickAllZeroSender", false);
        this.online("kickAllLeftOne", true);
        this.online("kickAllLeftTwo", true);

        this.runKickall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Kicked 0 of 2"),
                "a sweep that could not kick anyone still read as a kick of the whole server: [" + said + "]");
        assertTrue(said.contains("kickAllLeftOne") && said.contains("kickAllLeftTwo"),
                "both exempt players were not named: [" + said + "]");
    }

    @Test
    public void aSweepWithNothingSkippedReadsAsACountAndLeavesTheSenderOut() throws Exception {
        final PlayerMock sender = this.online("kickAllCleanSender", true);
        this.online("kickAllCleanOne", false);
        this.online("kickAllCleanTwo", false);

        this.runKickall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Kicked 2 of 2 players"),
                "the sweep considered the sender, or did not report what it did: [" + said + "]");
        assertFalse(said.contains("kickAllCleanSender"),
                "the sender was named among the players passed over, so the deliberate self-skip was reported as an "
                        + "exemption: [" + said + "]");
        assertFalse(said.contains("exempt"),
                "nothing was passed over, so the sender must not read a skipped clause: [" + said + "]");
    }

    private void runKickall(final PlayerMock sender) throws Exception {
        final Commandkickall command = new Commandkickall();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, new CommandSource(this.ess, sender), "kickall", new String[0]);
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final boolean exempt) {
        final PlayerMock player = this.server.addPlayer(name);
        if (exempt) {
            player.addAttachment(this.ess, "essence.kickall.exempt", true);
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
