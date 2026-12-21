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
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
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
 * Pins that {@code /hat} takes nothing for the three hats it refuses.
 *
 * <p>The refusals differ in kind, not only in wording, so one case each: nothing in hand, an item too hard-wearing to
 * wear, and a helmet the curse of binding keeps on. Each answers its sentence and returns, so the gate charged the
 * {@code command-costs.hat} price for a run that put no hat on and took none off.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HatChargeTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("hatChargeWorld");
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
        this.clearCommandCost("hat");
    }

    @Test
    public void anEmptyHandIsRefusedAndTakesNothing() throws Exception {
        final PlayerMock holder = this.player("hatEmptyHand", "essence.hat");
        final User holderUser = this.ess.getUser(holder);
        this.setCommandCost("hat", BigDecimal.TEN);
        holderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(holder, "hat");

        final String said = messages(holder);
        assertTrue(said.contains("You must have something to wear in your hand"),
                "the empty hand was not refused, so this case cannot say what the refusal cost: [" + said + "]");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(holderUser.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(holderUser.getMoney()) + " for a /hat that"
                        + " put nothing on: the balance is " + holderUser.getMoney());
    }

    @Test
    public void anItemTooHardWearingIsRefusedAndTakesNothing() throws Exception {
        final PlayerMock holder = this.player("hatArmorItem", "essence.hat");
        final User holderUser = this.ess.getUser(holder);
        holder.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        this.setCommandCost("hat", BigDecimal.TEN);
        holderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(holder, "hat");

        final String said = messages(holder);
        assertTrue(said.contains("You cannot use this item as a hat"),
                "the sword was not refused as a hat, so this case cannot say what the refusal cost: [" + said + "]");
        final ItemStack worn = holder.getInventory().getHelmet();
        assertTrue(worn == null || worn.getType() != Material.DIAMOND_SWORD,
                "the sword was worn as a hat, so this case cannot say what the refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(holderUser.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(holderUser.getMoney()) + " for a /hat that"
                        + " wore nothing: the balance is " + holderUser.getMoney());
    }

    @Test
    public void aBoundHatIsNotRemovedAndTakesNothing() throws Exception {
        final PlayerMock holder = this.player("hatBound", "essence.hat");
        final User holderUser = this.ess.getUser(holder);
        final ItemStack bound = new ItemStack(Material.DIAMOND_HELMET);
        final ItemMeta meta = bound.getItemMeta();
        assertNotNull(meta, "the fixture could not read the helmet's meta, so the curse cannot be set");
        meta.addEnchant(Enchantment.BINDING_CURSE, 1, true);
        bound.setItemMeta(meta);
        holder.getInventory().setHelmet(bound);
        this.setCommandCost("hat", BigDecimal.TEN);
        holderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(holder, "hat", "rem");

        final String said = messages(holder);
        assertTrue(said.contains("You cannot remove a hat with the curse of binding"),
                "the bound hat was not refused, so this case cannot say what the refusal cost: [" + said + "]");
        final ItemStack stillWorn = holder.getInventory().getHelmet();
        assertTrue(stillWorn != null && stillWorn.getType() == Material.DIAMOND_HELMET,
                "the bound hat was taken off, so this case cannot say what the refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(holderUser.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(holderUser.getMoney()) + " for a /hat rem"
                        + " that removed nothing: the balance is " + holderUser.getMoney());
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
