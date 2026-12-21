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

import dev.essence.api.v2.events.TeleportRequestResponseEvent;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tpaccept} says when a plugin refuses the accept.
 *
 * <p>{@code Commandtpaccept} tells the player {@code requestAccepted} <em>before</em> it builds the response event, so
 * a cancelled event leaves a player who was told the request was accepted holding a request that is still pending, with
 * nothing said about the refusal. The same door also inflates {@code /tpaccept *}: {@code acceptAllRequests} counts a
 * target whose accept was refused, because the refusal returns as quietly as a success.</p>
 *
 * <p>The accept arm is <strong>read rather than run</strong>: a {@code PlayerTarget} teleport does not complete in this
 * suite (see {@code TpacceptRefusedTeleportTest}), so no case here observes a completed move. What is asserted is what
 * each player was told and what the pending-request set holds.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpacceptCancelledTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();
    private final Map<String, PlayerMock> byName = new HashMap<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("tpacceptCancelledWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.server.getPluginManager().registerEvents(
                new RefuseAcceptFor("acceptRefusedRequester", "acceptRefusedRequester2", "acceptAllRefusedRequester"), this.ess);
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
        this.byName.clear();
    }

    @Test
    public void aCancelledAcceptIsNotAnnouncedAsAccepted() throws Exception {
        final User target = this.user("acceptRefused", "essence.tpaccept");
        final User requester = this.user("acceptRefusedRequester", "essence.tpa");
        target.requestTeleport(requester, false);
        assertTrue(target.hasPendingTpaRequests(false, false), "the fixture set no pending request to accept");

        this.dispatch("acceptRefused", "tpaccept");

        final String said = messages("acceptRefused");
        assertFalse(said.contains("Teleport request accepted"),
                "the player was told the request was accepted although the accept was refused: [" + said + "]");
        assertTrue(target.hasPendingTpaRequests(false, false),
                "the request was spent even though the accept was refused, so this case cannot say what was told");
    }

    @Test
    public void aCancelledAcceptIsToldWhyItDidNothing() throws Exception {
        final User target = this.user("acceptRefusedToo", "essence.tpaccept");
        final User requester = this.user("acceptRefusedRequester2", "essence.tpa");
        target.requestTeleport(requester, false);

        this.dispatch("acceptRefusedToo", "tpaccept");

        final String said = messages("acceptRefusedToo");
        assertTrue(said.contains("another plugin refused it"),
                "a plugin cancelled the accept and the player was told nothing: [" + said + "]");
    }

    @Test
    public void anAcceptThatHappensIsStillAnnounced() throws Exception {
        final User target = this.user("acceptAllowed", "essence.tpaccept");
        final User requester = this.user("acceptAllowedRequester", "essence.tpa");
        target.requestTeleport(requester, false);

        this.dispatch("acceptAllowed", "tpaccept");

        final String said = messages("acceptAllowed");
        assertTrue(said.contains("Teleport request accepted"),
                "an accept that happened was not announced: [" + said + "]");
        assertFalse(said.contains("another plugin refused it"),
                "an accept that happened was reported as refused: [" + said + "]");
    }

    @Test
    public void acceptAllCountsOnlyTheAcceptsThatHappened() throws Exception {
        final User target = this.user("acceptAllSender", "essence.tpaccept");
        final User allowed = this.user("acceptAllAllowedRequester", "essence.tpa");
        final User refused = this.user("acceptAllRefusedRequester", "essence.tpa");
        target.requestTeleport(allowed, false);
        target.requestTeleport(refused, false);
        assertEquals(2, target.getPendingTpaKeys().size(), "the fixture set the wrong number of pending requests");

        this.dispatch("acceptAllSender", "tpaccept", "*");

        final String said = messages("acceptAllSender");
        assertTrue(said.contains("Accepted 1 pending teleport request"),
                "the count included an accept a plugin refused, so /tpaccept * claims a move it never started: ["
                        + said + "]");
    }

    private User user(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        this.byName.put(name, player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return this.ess.getUser(player);
    }

    private void dispatch(final String playerName, final String commandName, final String... args) throws Exception {
        final PlayerMock player = this.byName.get(playerName);
        assertNotNull(player, "the case's player left the server");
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

    private String messages(final String playerName) {
        final PlayerMock player = this.byName.get(playerName);
        assertNotNull(player, "the case's player left the server");
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /** Cancels an accept for the named requesters only, so one target can hold a refused and an allowed accept. */
    private static final class RefuseAcceptFor implements Listener {

        private final List<String> names;

        RefuseAcceptFor(final String... names) {
            this.names = Arrays.asList(names);
        }

        @EventHandler
        public void onTeleportResponse(final TeleportRequestResponseEvent event) {
            if (event.isAccept() && event.getRequester() != null
                    && this.names.contains(event.getRequester().getName())) {
                event.setCancelled(true);
            }
        }
    }
}
