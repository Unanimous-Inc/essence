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
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /sudo} does not claim a sudo it then refuses.
 *
 * <p>{@code Commandsudo#run} sends {@code sudoRun} ("Forcing X to run: /Y") before the target loop, and the loop's
 * {@code updatePlayer} answers {@code sudoSelf} or {@code sudoExempt} for a target it will not touch. A staffer who
 * sudo's an exempt player is therefore told the sudo was issued to a player nothing ever reached.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SudoRefusalClaimTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("sudoClaimWorld");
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

    /** A wildcard sudo reaches every online player, so a player left online by an earlier case would be claimed too. */
    @AfterEach
    public void disconnectCreatedPlayers() {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void anExemptTargetIsRefusedInsteadOfClaimed() throws Exception {
        final PlayerMock exempt = this.player("sudoClaimExempt", "essence.sudo.exempt");
        final PlayerMock staffer = this.player("sudoClaimStaffer", "essence.sudo");
        messages(staffer);

        this.dispatch(staffer, "sudo", "sudoClaimExempt", "say hello");

        final String said = messages(staffer);
        assertTrue(said.contains("You cannot sudo sudoClaimExempt"),
                "the exempt player was not refused, so this case cannot say whether a sudo was claimed: [" + said + "]");
        assertFalse(said.contains("Forcing"),
                "the staffer was told the sudo was issued for a target the command refused: the claim is false and "
                        + "the exempt player was never touched: [" + said + "]");
        assertEquals("", messages(exempt),
                "the exempt player was reached by a sudo the command refused: [" + messages(exempt) + "]");
    }

    @Test
    public void aWildcardSudoClaimsOnlyTheAcceptedTarget() throws Exception {
        this.player("sudoClaimAccepted", "essence.sudo");
        this.player("sudoClaimExemptTwo", "essence.sudo.exempt");
        final PlayerMock staffer = this.player("sudoClaimWildcard", "essence.sudo", "essence.sudo.multiple");
        messages(staffer);

        this.dispatch(staffer, "sudo", "*", "say hello");

        final String said = messages(staffer);
        assertTrue(said.contains("Forcing sudoClaimAccepted"),
                "the accepted player was not told the sudo was issued, so this case cannot say what a refused "
                        + "target claims: [" + said + "]");
        assertTrue(said.contains("You cannot sudo sudoClaimExemptTwo"),
                "the exempt player was not refused inside a wildcard sudo: [" + said + "]");
        assertFalse(said.contains("Forcing sudoClaimExemptTwo"),
                "a wildcard sudo claimed a target it refused: [" + said + "]");
        assertEquals(1, count(said, "Forcing"),
                "the wildcard sudo claimed " + count(said, "Forcing") + " sodos for three online players: one claim "
                        + "per accepted target is the point, and a refused target must not add one: [" + said + "]");
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        this.ess.getUser(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return player;
    }

    private void dispatch(final PlayerMock player, final String commandName, final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(player, command, commandName, args);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private static int count(final String text, final String needle) {
        int seen = 0;
        int at = text.indexOf(needle);
        while (at >= 0) {
            seen++;
            at = text.indexOf(needle, at + needle.length());
        }
        return seen;
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
