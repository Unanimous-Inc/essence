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
package dev.essence.core.shops;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Sells out of chest shops on right-click and drops the shop when its chest is broken. */
public final class ChestShopsListener implements Listener {

    private static final String USE_NODE = "essence.chestshops.use";

    private final Essence ess;

    /**
     * Listens for the clicks and breaks the chest shops follow.
     *
     * @param ess the plugin, for the chest-shop store
     */
    public ChestShopsListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerInteract(final PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        final Block clicked = event.getClickedBlock();
        if (clicked == null || this.ess.getChestShops() == null) {
            return;
        }
        final ChestShops shops = this.ess.getChestShops();
        final ShopRecord shop = shops.get(ChestShops.keyOf(clicked));
        if (shop == null) {
            return;
        }
        event.setCancelled(true);
        final Player player = event.getPlayer();
        final User buyer = this.ess.getUser(player);
        if (shop.getOwner().equals(player.getUniqueId())) {
            buyer.sendTl("chestshopOwnerCannotBuy");
            return;
        }
        if (!player.hasPermission(USE_NODE)) {
            buyer.sendTl("noPerm", USE_NODE);
            return;
        }
        final BigDecimal price = shop.getPrice();
        if (!buyer.canAfford(price)) {
            buyer.sendTl("chestshopNotEnoughMoney", NumberUtil.displayCurrency(price, this.ess));
            return;
        }
        if (player.getInventory().firstEmpty() == -1) {
            buyer.sendTl("chestshopInventoryFull", shop.getItem().getType().name());
            return;
        }
        final Inventory stock = inventoryOf(clicked);
        if (stock == null || countOf(stock, shop.getItem()) < 1) {
            buyer.sendTl("chestshopOutOfStock", shop.getItem().getType().name());
            return;
        }
        final User seller = this.ess.getUser(shop.getOwner());
        final BigDecimal tax = percentOf(price, shops.taxPercent());
        final BigDecimal net = price.subtract(tax);
        if (tax.signum() > 0) {
            buyer.takeMoney(tax, null, UserBalanceUpdateEvent.Cause.SPECIAL);
        }
        try {
            buyer.payUser(seller, net, UserBalanceUpdateEvent.Cause.COMMAND_SELL);
        } catch (final Exception refused) {
            refundTax(buyer, tax);
            buyer.sendTl("chestshopSaleFailed");
            return;
        }
        removeOne(stock, shop.getItem());
        player.getInventory().addItem(shop.getItem().clone());
        buyer.sendTl("chestshopBought", shop.getItem().getType().name(), NumberUtil.displayCurrency(price, this.ess),
                shop.getOwnerName());
        seller.sendTl("chestshopSold", player.getName(), shop.getItem().getType().name(),
                NumberUtil.displayCurrency(net, this.ess));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        if (this.ess.getChestShops() == null) {
            return;
        }
        final ChestShops shops = this.ess.getChestShops();
        if (shops.get(ChestShops.keyOf(event.getBlock())) == null) {
            return;
        }
        try {
            shops.remove(event.getBlock());
        } catch (final IllegalStateException refused) {
            this.ess.getUser(event.getPlayer()).sendTl("chestshopWriteRefused", refused.getMessage());
            return;
        }
        this.ess.getUser(event.getPlayer()).sendTl("chestshopRemoved");
    }

    private static Inventory inventoryOf(final Block block) {
        if (block.getState() instanceof Chest) {
            return ((Chest) block.getState()).getInventory();
        }
        return null;
    }

    private static boolean matches(final ItemStack stack, final ItemStack sample) {
        if (stack == null || sample == null || stack.getType() != sample.getType()) {
            return false;
        }
        final ItemStack one = stack.clone();
        one.setAmount(1);
        final ItemStack wanted = sample.clone();
        wanted.setAmount(1);
        return one.isSimilar(wanted);
    }

    private static int countOf(final Inventory inventory, final ItemStack sample) {
        int count = 0;
        for (final ItemStack stack : inventory.getContents()) {
            if (matches(stack, sample)) {
                count += stack.getAmount();
            }
        }
        return count;
    }

    private static void removeOne(final Inventory inventory, final ItemStack sample) {
        final ItemStack[] contents = inventory.getContents();
        for (int index = 0; index < contents.length; index++) {
            final ItemStack stack = contents[index];
            if (matches(stack, sample)) {
                if (stack.getAmount() > 1) {
                    stack.setAmount(stack.getAmount() - 1);
                    inventory.setItem(index, stack);
                } else {
                    inventory.setItem(index, null);
                }
                return;
            }
        }
    }

    private static void refundTax(final User buyer, final BigDecimal tax) {
        if (tax.signum() <= 0) {
            return;
        }
        try {
            buyer.giveMoney(tax, null, UserBalanceUpdateEvent.Cause.SPECIAL);
        } catch (final MaxMoneyException cannotRefund) {
            Essence.getWrappedLogger().warning("the chest-shop tax of " + tax + " for " + buyer.getName()
                    + " could not be refunded: " + cannotRefund.getMessage());
        }
    }

    private static BigDecimal percentOf(final BigDecimal price, final double percent) {
        if (percent <= 0D) {
            return BigDecimal.ZERO;
        }
        return price.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100D), 2, RoundingMode.HALF_UP);
    }
}
