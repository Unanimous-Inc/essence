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
import dev.essence.core.User;
import dev.essence.core.utils.MaterialUtil;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterAll;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /repair} leaves behind when the charge refuses after the item was already repaired.
 *
 * <p>Both paths run the same three steps and they can disagree: {@code charge.isAffordableFor} passes, the item is
 * repaired, and {@code charge.charge} refuses — {@code Trade#charge} re-reads the balance and the command cost, so a
 * withdrawal in that window is enough. The repair is already granted at that point, which makes a refused charge a free
 * repair on the server's money: on {@code /repair hand} the player keeps it silently, and on {@code /repair all} the
 * item is also added to the reported list.</p>
 *
 * <p>{@link MovingBalanceUser} stands in for that window without threads: it answers the affordability check and then
 * refuses, which is exactly what a balance withdrawn between the two calls does. {@code Essence.TESTING} is cleared for
 * nothing here — the command body is driven directly through its public {@code repairHand}/{@code repairAll}, so no
 * permission gate stands between the case and the repair.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RepairChargeRefusalTest {

    private static final int DAMAGE = 10;
    private static final double COST = 100.0;

    private Essence ess;
    private ServerMock server;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("repairChargeWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        setCommandCost();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aRefusedChargeLeavesTheHandItemAsDamagedAsItWas() throws Exception {
        final PlayerMock player = this.server.addPlayer("repairChargeHand");
        final User user = new MovingBalanceUser(player, this.ess);
        player.getInventory().setItemInMainHand(damaged(Material.DIAMOND_SWORD));

        assertThrows(Exception.class, () -> this.command().repairHand(user),
                "the charge did not refuse, so this case never reached the window it describes: the command cost"
                        + " must be configured and the stand-in user must refuse the second affordability question");

        assertEquals(DAMAGE, MaterialUtil.getDamage(player.getInventory().getItemInMainHand()),
                "a charge that refused after the repair left the item repaired: the player paid nothing and kept the"
                        + " repair, which is free work on the server's money. Damage read back as ["
                        + MaterialUtil.getDamage(player.getInventory().getItemInMainHand()) + "]");
    }

    @Test
    public void aRefusedChargeAddsNoRepairedItemToTheAllReply() throws Exception {
        final PlayerMock player = this.server.addPlayer("repairChargeAll");
        final User user = new MovingBalanceUser(player, this.ess);
        final ItemStack sword = damaged(Material.DIAMOND_SWORD);
        player.getInventory().addItem(sword);

        this.repairAllIgnoringARefusal(user);

        final String said = ChatColor.stripColor(messages(player));
        assertEquals(DAMAGE, MaterialUtil.getDamage(player.getInventory().getItem(0)),
                "a charge that refused after the repair left the item repaired: /repair all walked the inventory,"
                        + " repaired the sword, failed to take the money and kept the repair. Damage read back as ["
                        + MaterialUtil.getDamage(player.getInventory().getItem(0)) + "]");
        assertFalse(said.contains("successfully repaired"),
                "/repair all named an item it was never paid for: with the damage put back, the reply must not list it,"
                        + " or the player is told about a repair that did not survive. The player was told: [" + said + "]");
    }

    @Test
    public void theCommandCostIsConfiguredSoTheChargeCanRefuse() {
        assertTrue(this.ess.getSettings().getCommandCost("repair-item").signum() > 0,
                "the harness could not write command-costs.repair-item, so no charge happens and the two cases above"
                        + " would pass without reaching the window they describe");
    }

    private static ItemStack damaged(final Material material) {
        final ItemStack item = new ItemStack(material);
        final ItemMeta meta = item.getItemMeta();
        ((Damageable) meta).setDamage(DAMAGE);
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

    /** A run that ends on {@code repairNone} is the command's existing shape for "nothing was repaired". */
    private void repairAllIgnoringARefusal(final User user) {
        try {
            this.command().repairAll(user);
        } catch (final Exception refused) {
            // This case is about what the run left behind, not about the refusal that ends it.
            assertTrue(true);
        }
    }

    private Commandrepair command() {
        final Commandrepair command = new Commandrepair();
        command.setEssence(this.ess);
        return command;
    }

    private void setCommandCost() {
        try {
            final Field field = dev.essence.core.Settings.class.getDeclaredField("commandCosts");
            field.setAccessible(true);
            final Map<String, BigDecimal> costs = new HashMap<>();
            costs.put("repair-item", BigDecimal.valueOf(COST));
            field.set(this.ess.getSettings(), costs);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its command-cost cache in a commandCosts field, so a"
                    + " command cost cannot be set for this test", ex);
        }
    }

    /** Affords the repair when asked, and refuses the same question when the charge re-asks it. */
    private static final class MovingBalanceUser extends User {
        private int asked;

        private MovingBalanceUser(final PlayerMock base, final Essence ess) {
            super(base, ess);
        }

        @Override
        public boolean canAfford(final BigDecimal cost) {
            this.asked++;
            return this.asked <= 1;
        }

        @Override
        public boolean canAfford(final BigDecimal cost, final boolean permcheck) {
            this.asked++;
            return this.asked <= 1;
        }
    }
}
