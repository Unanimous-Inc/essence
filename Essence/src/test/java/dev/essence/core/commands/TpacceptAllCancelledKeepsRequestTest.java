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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a {@code /tpaccept *} whose accept another plugin cancelled leaves that request pending.
 *
 * <p>{@code Commandtpaccept#acceptAllRequests} removes every request it visited in a {@code finally}, so a
 * {@code TeleportRequestResponseEvent} refused during the sweep silently deleted the request, while a cancelled
 * single {@code /tpaccept} leaves it pending. The request an accepter can still take later is the one this holds.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpacceptAllCancelledKeepsRequestTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();
    private final Map<String, PlayerMock> byName = new HashMap<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("acceptAllCancelWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.server.getPluginManager().registerEvents(new RefuseAcceptFor("acceptAllCancelRequester"), this.ess);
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
    public void aCancelledAcceptInTheSweepLeavesTheRequestPending() throws Exception {
        final User target = this.user("acceptAllCancelTarget", "essence.tpaccept");
        final User requester = this.user("acceptAllCancelRequester", "essence.tpa");
        target.requestTeleport(requester, false);
        assertTrue(target.hasPendingTpaRequests(false, false), "the fixture set no pending request for the sweep");

        this.dispatch("acceptAllCancelTarget", "tpaccept", "*");

        final String said = this.messages("acceptAllCancelTarget");
        assertTrue(said.contains("another plugin refused it"),
                "a plugin cancelled the accept during /tpaccept * and the accepter was not told: [" + said + "]");
        assertTrue(target.hasPendingTpaRequests(false, false),
                "the pending request whose accept a plugin cancelled was handed back to nobody: a cancelled single "
                        + "/tpaccept leaves the request pending, while /tpaccept * deleted it");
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

    /** Cancels an accept for the named requester only, the way another plugin refusing one would. */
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
