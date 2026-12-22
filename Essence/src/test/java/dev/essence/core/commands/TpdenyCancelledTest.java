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
import dev.essence.core.Settings;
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
import java.lang.reflect.Field;
import java.math.BigDecimal;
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
 * Pins that {@code /tpdeny} answers a response another plugin refused.
 *
 * <p>{@code Commandtpdeny#sendEvent} calls {@link TeleportRequestResponseEvent} and the caller returns when it was
 * cancelled, before its own refusal line and before the request is spent: the player believes they denied a teleport
 * that is still outstanding, the requester is told nothing, and a server that prices {@code tpdeny} charged for it. The
 * guard case keeps the answer honest — a deny that does happen still says so and still spends the request.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpdenyCancelledTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();
    private final Map<String, PlayerMock> byName = new HashMap<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("tpdenyCancelledWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.server.getPluginManager().registerEvents(
                new RefuseDenyFor("tpdenyRefused", "tpdenyPaying", "tpdenyOnce"), this.ess);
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
    public void resetState() throws Exception {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
        this.byName.clear();
        this.clearCommandCost("tpdeny");
    }

    @Test
    public void aCancelledDenyIsToldSo() throws Exception {
        final User target = this.user("tpdenyRefused");
        final User requester = this.user("tpdenyRequester");
        target.requestTeleport(requester, false);
        assertTrue(target.hasPendingTpaRequests(false, false), "the fixture set no pending request to deny");

        this.dispatch("tpdenyRefused", "tpdeny");

        final String said = messages("tpdenyRefused");
        assertTrue(said.contains("another plugin refused it"),
                "a plugin cancelled the deny and the player was told nothing: [" + said + "]");
        assertTrue(target.hasPendingTpaRequests(false, false),
                "the request was spent even though the deny was refused, so this case cannot say what was told");
    }

    /**
     * One refused deny is one sentence. The helper answers the refusal and the caller answered it again, so the player
     * read the same notice twice and a single refusal looked like a repeated one.
     *
     * @throws Exception when the fixture itself fails: the case fails on its own assertion otherwise
     */
    @Test
    public void aCancelledDenyIsAnsweredOnce() throws Exception {
        final User target = this.user("tpdenyOnce");
        final User requester = this.user("tpdenyOnceRequester");
        target.requestTeleport(requester, false);

        this.dispatch("tpdenyOnce", "tpdeny");

        final String said = messages("tpdenyOnce");
        final int times = occurrences(said, "another plugin refused it");
        assertEquals(1, times,
                "the player read the refusal " + times + " times for one cancelled deny, so one refusal is reported"
                        + " as several: [" + said + "]");
    }

    private static int occurrences(final String haystack, final String needle) {
        int seen = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0) {
            seen++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return seen;
    }

    @Test
    public void aCancelledDenyTakesNothing() throws Exception {
        final User target = this.user("tpdenyPaying");
        final User requester = this.user("tpdenyPayingRequester");
        this.setCommandCost("tpdeny", BigDecimal.TEN);
        target.setMoney(BigDecimal.valueOf(100.0D));
        target.requestTeleport(requester, false);

        this.dispatch("tpdenyPaying", "tpdeny");

        final String said = messages("tpdenyPaying");
        // The balance first: the refusal answer is case one's evidence, and this case has to fail on the money.
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(target.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(target.getMoney()) + " for a /tpdeny that"
                        + " another plugin refused: the balance is " + target.getMoney());
        assertTrue(said.contains("another plugin refused it"),
                "the cancelled deny was not answered, so this case cannot say what it cost: [" + said + "]");
        assertTrue(target.hasPendingTpaRequests(false, false), "the request was spent even though the deny was refused");
    }

    @Test
    public void aDenyThatHappensIsStillAnnounced() throws Exception {
        final User target = this.user("tpdenyAllowed");
        final User requester = this.user("tpdenyAllowedRequester");
        target.requestTeleport(requester, false);

        this.dispatch("tpdenyAllowed", "tpdeny");

        final String said = messages("tpdenyAllowed");
        assertTrue(said.contains("Teleport request denied"),
                "a deny that happened was answered with the refusal notice or with nothing: [" + said + "]");
        assertFalse(said.contains("another plugin refused it"),
                "a deny that happened was reported as refused: [" + said + "]");
        assertFalse(target.hasPendingTpaRequests(false, false), "the denied request is still pending");
    }

    private User user(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        this.byName.put(name, player);
        player.addAttachment(this.ess, "essence.tpdeny", true);
        player.addAttachment(this.ess, "essence.tpa", true);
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
        final StringBuilder said = new StringBuilder();
        final PlayerMock player = this.byName.get(playerName);
        assertNotNull(player, "the case's player left the server");
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    @SuppressWarnings("unchecked")
    private void setCommandCost(final String command, final BigDecimal cost) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
        if (costs == null) {
            costs = new HashMap<>();
            field.set(this.ess.getSettings(), costs);
        }
        costs.put(command, cost);
        assertEquals(0, cost.compareTo(this.ess.getSettings().getCommandCost(command)),
                "the gate reads " + this.ess.getSettings().getCommandCost(command) + " for " + command
                        + ", so this case cannot say what the refusal cost");
    }

    @SuppressWarnings("unchecked")
    private void clearCommandCost(final String command) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        final Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
        if (costs != null) {
            costs.remove(command);
        }
    }

    /** Cancels a deny for the named requestees only, so the case whose deny must land is unaffected. */
    private static final class RefuseDenyFor implements Listener {

        private final List<String> names;

        RefuseDenyFor(final String... names) {
            this.names = Arrays.asList(names);
        }

        @EventHandler
        public void onTeleportResponse(final TeleportRequestResponseEvent event) {
            if (event.isDeny() && event.getRequestee() != null
                    && this.names.contains(event.getRequestee().getName())) {
                event.setCancelled(true);
            }
        }
    }
}
