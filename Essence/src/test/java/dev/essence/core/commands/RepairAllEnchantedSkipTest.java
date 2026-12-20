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
import dev.essence.core.I18n;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.utils.MaterialUtil;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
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
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /repair all} tells a player when part of the inventory is refused.
 *
 * <p>{@code /repair hand} refuses an enchanted item by throwing {@code repairEnchanted}, so the player is told why.
 * {@code /repair all} walks the inventory instead and {@code Commandrepair#repairItems} silently skips every enchanted
 * item when {@code repair-enchanted} is off and the player lacks {@code essence.repair.enchanted}, so the reply lists
 * the items it repaired and never mentions the ones it would not — a player with one plain and one enchanted damaged
 * sword is told about half of what happened, and the half it says nothing about is the half that was refused.</p>
 *
 * <p>The setting is written into the configuration {@code Settings#getRepairEnchanted} reads, the same way
 * {@code ChatPathTest} writes the chat format, because the command reads it per call. {@code Essence.TESTING} is
 * cleared around each dispatch, because the TESTING override makes every authorization fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RepairAllEnchantedSkipTest {

    private static final String REPAIR_NODE = "essence.repair";
    private static final String REPAIR_ALL_NODE = "essence.repair.all";
    private static final String ENCHANTED_EXEMPT_NODE = "essence.repair.enchanted";

    private Essence ess;
    private ServerMock server;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("repairWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerWhoMayNotRepairEnchantedItemsIsToldTheyWereSkipped() {
        setRepairEnchanted(false);
        final PlayerMock player = this.player("repairEnchantedRefused", REPAIR_NODE, REPAIR_ALL_NODE);
        player.getInventory().addItem(damaged(Material.DIAMOND_SWORD, false));
        player.getInventory().addItem(damaged(Material.IRON_SWORD, true));

        this.dispatch(player);

        final String said = ChatColor.stripColor(messages(player));
        assertFalse(said.contains(ChatColor.stripColor(I18n.tlLiteral("internalError"))),
                "/repair all threw instead of walking the inventory, so nothing was proved about what the player is"
                        + " told: [" + said + "]");
        assertTrue(said.contains("You are not allowed to repair enchanted items."),
                "/repair all skipped an enchanted item without saying so: a player with one plain and one enchanted"
                        + " damaged sword is told the plain one was repaired and never learns the enchanted one was"
                        + " refused, while /repair hand refuses the same item with an explanation. The player was"
                        + " told: [" + said + "]");
        assertTrue(said.contains("diamond sword"),
                "the plain item was not reported as repaired, so the case proves nothing about a partial run: ["
                        + said + "]");
    }

    @Test
    public void anInventoryOfOnlyEnchantedItemsIsRefusedRatherThanReportedEmpty() {
        setRepairEnchanted(false);
        final PlayerMock player = this.player("repairEnchantedOnly", REPAIR_NODE, REPAIR_ALL_NODE);
        player.getInventory().addItem(damaged(Material.DIAMOND_SWORD, true));

        this.dispatch(player);

        final String said = ChatColor.stripColor(messages(player));
        assertTrue(said.contains("You are not allowed to repair enchanted items."),
                "/repair all answered \"nothing to repair\" for an inventory whose only damaged item was refused for"
                        + " being enchanted: the reason the player carries away is the wrong one, and it invites them to"
                        + " look for a fault in their own gear. The player was told: [" + said + "]");
        assertFalse(said.contains("There were no items that needed repairing"),
                "/repair all told the player their gear needed no repair when the truth is that the item it found was"
                        + " refused: the item was damaged and it was skipped, which is not the same thing. The player"
                        + " was told: [" + said + "]");
    }

    @Test
    public void aServerThatAllowsRepairingEnchantedItemsRepairsThem() {
        setRepairEnchanted(true);
        final PlayerMock player = this.player("repairEnchantedAllowed", REPAIR_NODE, REPAIR_ALL_NODE,
                ENCHANTED_EXEMPT_NODE);
        player.getInventory().addItem(damaged(Material.DIAMOND_SWORD, false));

        this.dispatch(player);

        final String said = ChatColor.stripColor(messages(player));
        assertTrue(said.contains("diamond sword"),
                "a server that allows repairing enchanted items did not repair the enchanted sword, so the skip this"
                        + " case guards against is not the setting: [" + said + "]");
        assertFalse(said.contains("You are not allowed to repair enchanted items."),
                "a server that allows repairing enchanted items told the player they may not: [" + said + "]");
    }

    /**
     * A run whose only damaged item was refused repairs nothing, and the {@code repair-all} price is not owed: the
     * command charges after {@code repairAll} returns and that method answered {@code repairEnchanted} without
     * repairing anything, so the player pays for work nobody did.
     */
    @Test
    public void aRepairAllWhoseOnlyItemWasRefusedTakesNothing() throws Exception {
        setRepairEnchanted(false);
        setCommandCost("repair-all", BigDecimal.TEN);
        final PlayerMock player = this.player("repairAllNothingCharged", REPAIR_NODE, REPAIR_ALL_NODE);
        final User user = this.ess.getUser(player);
        player.getInventory().addItem(damaged(Material.DIAMOND_SWORD, true));
        user.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(player);

        final String said = ChatColor.stripColor(messages(player));
        assertTrue(said.contains("You are not allowed to repair enchanted items."),
                "the run never answered the enchanted refusal, so this case cannot say what it cost: [" + said + "]");
        assertEquals(10, MaterialUtil.getDamage(player.getInventory().getItem(0)),
                "the refused item was repaired anyway, so this case cannot say what the run cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(user.getMoney()),
                "the player paid " + BigDecimal.valueOf(100.0D).subtract(user.getMoney()) + " for a /repair all that"
                        + " repaired nothing: every item in the run was refused as enchanted, and the balance is "
                        + user.getMoney());
    }

    /** The control: a run that repaired an item takes the one {@code repair-all} price, exactly once. */
    @Test
    public void aRepairAllThatRepairedAnItemTakesTheFeeOnce() throws Exception {
        setRepairEnchanted(true);
        setCommandCost("repair-all", BigDecimal.TEN);
        final PlayerMock player = this.player("repairAllChargedOnce", REPAIR_NODE, REPAIR_ALL_NODE);
        final User user = this.ess.getUser(player);
        player.getInventory().addItem(damaged(Material.DIAMOND_SWORD, false));
        user.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(player);

        assertEquals(0, MaterialUtil.getDamage(player.getInventory().getItem(0)),
                "the item was not repaired, so this control proves nothing about the price");
        assertEquals(0, BigDecimal.valueOf(90.0D).compareTo(user.getMoney()),
                "a run that repaired one item was charged "
                        + BigDecimal.valueOf(100.0D).subtract(user.getMoney()) + " where the repair-all price is one fee"
                        + " of 10, so the balance should be 90 and is " + user.getMoney());
    }

    /**
     * A command price is global to the plugin, so a case that prices one would leak the price into every case that
     * runs after it: the refused-enchanted cases in this class have no balance, and would then be refused for want of
     * money instead of for the rule they are about.
     */
    @AfterEach
    public void clearPricedCommand() throws Exception {
        clearCommandCost("repair-all");
    }

    /**
     * Prices one command the way {@code command-costs} does at startup, and proves the charge gate reads that price -
     * the shipped config leaves the section empty, so the cache is null until a server prices something.
     */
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
                        + ", so this case cannot say what the run cost");
    }

    /** Drops the price a case set, so the next case reads the configuration the server shipped with. */
    @SuppressWarnings("unchecked")
    private void clearCommandCost(final String command) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        final Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
        if (costs != null) {
            costs.remove(command);
        }
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return player;
    }

    private void dispatch(final PlayerMock player) {
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, "repair all");
        } finally {
            Essence.TESTING = testing;
        }
    }

    private static ItemStack damaged(final Material material, final boolean enchanted) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        ((Damageable) meta).setDamage(10);
        if (enchanted) {
            meta.addEnchant(Enchantment.SHARPNESS, 1, true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private void setRepairEnchanted(final boolean allowed) {
        try {
            final Field configField = dev.essence.core.Settings.class.getDeclaredField("config");
            configField.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) configField.get(this.ess.getSettings());
            config.setProperty("repair-enchanted", allowed);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its configuration in a config field, so the"
                    + " repair-enchanted setting cannot be written for this test", ex);
        }
    }
}
