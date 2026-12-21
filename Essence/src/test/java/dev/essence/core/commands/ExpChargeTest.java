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
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /exp} takes nothing for a subcommand the sender may not run.
 *
 * <p>{@code Commandexp#run} answers {@code noAccessSubCommand} for a subcommand whose node the sender lacks and
 * returns, so the gate charged the {@code command-costs.exp} price for a run that changed no experience.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ExpChargeTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("expChargeWorld");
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
    public void resetState() throws Exception {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
        this.clearCommandCost("exp");
    }

    @Test
    public void aSubcommandWithoutItsNodeIsRefusedAndTakesNothing() throws Exception {
        final PlayerMock holder = this.player("expNoGive", "essence.exp");
        final User holderUser = this.ess.getUser(holder);
        this.setCommandCost("exp", BigDecimal.TEN);
        holderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(holder, "exp", "give", "100");

        final String said = messages(holder);
        assertTrue(said.contains("You do not have access to /exp give"),
                "the missing subcommand node was not refused, so this case cannot say what the refusal cost: ["
                        + said + "]");
        assertEquals(0, holder.getLevel(),
                "the experience was granted to a sender without the node, so this case cannot say what the refusal"
                        + " cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(holderUser.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(holderUser.getMoney()) + " for an /exp give"
                        + " they were refused: the balance is " + holderUser.getMoney());
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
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
}
