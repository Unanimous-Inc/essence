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
import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.inventory.ItemStack;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /clearinventory} costs when it asks for confirmation and when the confirmation clears.
 *
 * <p>The command gate charges after {@code run} returns, so the confirmation prompt — a run in which no slot is
 * touched — took the same {@code command-costs.clearinventory} price as the run that clears, and the run that clears
 * took it again. The pair is asserted together: the prompt costs nothing and the confirmed run costs the one price,
 * because charging only the second is what "one fee for one clear" means.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ClearInventoryChargeTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("clearChargeWorld");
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
            final User user = this.ess.getUser(player);
            user.setPromptingClearConfirm(false);
            user.setConfirmingClearCommand(null);
            player.disconnect();
        }
        this.created.clear();
        this.clearCommandCost("clearinventory");
    }

    @Test
    public void theConfirmationPromptTakesNothing() throws Exception {
        final PlayerMock holder = this.player("clearPromptHolder");
        final User holderUser = this.ess.getUser(holder);
        holder.getInventory().addItem(new ItemStack(Material.STONE, 5));
        holderUser.setPromptingClearConfirm(true);
        this.setCommandCost("clearinventory", BigDecimal.TEN);
        holderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(holder, "clearinventory");
        final String said = messages(holder);

        assertTrue(said.contains("To CONFIRM inventory clear, please repeat command"),
                "the confirmation prompt did not arrive, so this case cannot say what it cost: [" + said + "]");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(holderUser.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(holderUser.getMoney()) + " for a confirmation"
                        + " prompt that cleared nothing: the balance is " + holderUser.getMoney());
    }

    @Test
    public void theConfirmedRunTakesThePriceOnce() throws Exception {
        final PlayerMock holder = this.player("clearConfirmHolder");
        final User holderUser = this.ess.getUser(holder);
        holder.getInventory().addItem(new ItemStack(Material.STONE, 5));
        holderUser.setPromptingClearConfirm(true);
        this.setCommandCost("clearinventory", BigDecimal.TEN);
        holderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(holder, "clearinventory");
        messages(holder);
        this.dispatch(holder, "clearinventory");
        final String said = messages(holder);

        assertTrue(said.contains("Cleared all inventory items from"),
                "the confirmed clear never reported clearing, so this case cannot say what it cost: [" + said + "]");
        assertFalse(holder.getInventory().contains(Material.STONE),
                "the confirmed clear left the stone in the inventory, so nothing was cleared and the price proves"
                        + " nothing");
        assertEquals(0, BigDecimal.valueOf(90.0D).compareTo(holderUser.getMoney()),
                "the confirmed clear left " + holderUser.getMoney() + " of 100, so one clear cost "
                        + BigDecimal.valueOf(100.0D).subtract(holderUser.getMoney()) + " rather than the one 10 price"
                        + " once: the prompt must be free and the clear must cost the price once");
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        player.addAttachment(this.ess, "essence.clearinventory", true);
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
                        + ", so this case cannot say what the prompt cost");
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
