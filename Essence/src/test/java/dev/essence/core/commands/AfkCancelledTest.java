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
import dev.essence.legacy.api.events.AfkStatusChangeEvent;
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
 * Pins that {@code /afk} answers a status change another plugin refused.
 *
 * <p>{@code User#setAfk} returns without a word when {@link AfkStatusChangeEvent} is cancelled, so {@code /afk} reached
 * the end of {@code toggleAfk} with the status exactly as it was and said nothing at all: the player typed the command,
 * nothing happened, and nothing told them why. The second case is the guard — a change that does happen is still
 * announced, so the answer cannot become a blanket refusal notice.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AfkCancelledTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("afkCancelledWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.server.getPluginManager().registerEvents(new RefuseAfkFor("afkRefused", "afkRefusedPaying"), this.ess);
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
        this.clearCommandCost("afk");
    }

    @Test
    public void aCancelledAfkIsToldSo() throws Exception {
        final PlayerMock player = this.player("afkRefused");
        final User user = this.ess.getUser(player);

        this.dispatch(player, "afk");

        final String said = messages(player);
        assertTrue(said.contains("another plugin refused it"),
                "a plugin cancelled the AFK change and the player was told nothing: [" + said + "]");
        assertFalse(user.isAfk(),
                "the AFK status changed even though the change was cancelled, so this case cannot say what was told");
    }

    @Test
    public void anAfkThatHappensIsStillAnnounced() throws Exception {
        final PlayerMock player = this.player("afkAllowed");
        final User user = this.ess.getUser(player);

        this.dispatch(player, "afk");

        final String said = messages(player);
        assertTrue(user.isAfk(), "the AFK change did not happen, so the announcement cannot be read: [" + said + "]");
        assertTrue(said.contains("You are now AFK"),
                "a change that happened was answered with the refusal notice or with nothing: [" + said + "]");
        assertFalse(said.contains("another plugin refused it"),
                "a change that happened was reported as refused: [" + said + "]");
    }

    @Test
    public void aCancelledAfkTakesNothing() throws Exception {
        final PlayerMock player = this.player("afkRefusedPaying");
        final User user = this.ess.getUser(player);
        this.setCommandCost("afk", BigDecimal.TEN);
        user.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(player, "afk");

        final String said = messages(player);
        // The balance first: the refusal answer is case one's evidence, and this case has to fail on the money.
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(user.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(user.getMoney()) + " for an /afk that another"
                        + " plugin refused: the balance is " + user.getMoney());
        assertFalse(user.isAfk(), "the AFK status changed even though the change was cancelled");
        assertTrue(said.contains("another plugin refused it"),
                "the cancelled AFK was not answered, so this case cannot say what it cost: [" + said + "]");
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        player.addAttachment(this.ess, "essence.afk", true);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        this.ess.getUser(player);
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

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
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

    /** Cancels the AFK change for the named players only, so the case whose change must land is unaffected. */
    private static final class RefuseAfkFor implements Listener {

        private final List<String> names;

        RefuseAfkFor(final String... names) {
            this.names = Arrays.asList(names);
        }

        @EventHandler
        public void onAfkStatusChange(final AfkStatusChangeEvent event) {
            if (event.getAffected() != null && this.names.contains(event.getAffected().getName())) {
                event.setCancelled(true);
            }
        }
    }
}
