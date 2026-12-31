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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.shops.ChestShops;
import dev.essence.core.shops.ShopRecord;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Creates, inspects, lists and removes the chest shops. */
public class Commandchestshop extends EssenceCommand {

    private static final String USE_NODE = "essence.chestshops.use";
    private static final String CREATE_NODE = "essence.chestshops.create";
    private static final String ADMIN_NODE = "essence.chestshops.admin";

    public Commandchestshop() {
        super("chestshop");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        final ChestShops shops = ((Essence) this.ess).getChestShops();
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("create".equals(action)) {
            requireAuth(sender, CREATE_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final Block block = requireChest(player);
            final ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null || hand.getType() == Material.AIR) {
                throw new TranslatableException("chestshopNothingInHand");
            }
            final BigDecimal price = price(shops, args[1]);
            final ItemStack unit = hand.clone();
            unit.setAmount(1);
            final ShopRecord created;
            try {
                created = shops.create(player.getUniqueId(), player.getName(), block, unit, price);
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("chestshopWriteRefused", refused.getMessage());
            }
            sender.sendTl("chestshopCreated", created.getId(), unit.getType().name(),
                    NumberUtil.displayCurrency(price, this.ess));
            return;
        }

        if ("remove".equals(action)) {
            final Player player = requirePlayer(sender, commandLabel);
            final Block block = requireChest(player);
            final ShopRecord shop = shops.get(ChestShops.keyOf(block));
            if (shop == null) {
                throw new TranslatableException("chestshopMissing");
            }
            if (!shop.getOwner().equals(player.getUniqueId()) && !sender.isAuthorized(ADMIN_NODE)) {
                throw new TranslatableException("chestshopNotYours");
            }
            try {
                shops.remove(block);
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("chestshopWriteRefused", refused.getMessage());
            }
            sender.sendTl("chestshopRemoved");
            return;
        }

        if ("info".equals(action)) {
            final Player player = requirePlayer(sender, commandLabel);
            final Block block = requireChest(player);
            final ShopRecord shop = shops.get(ChestShops.keyOf(block));
            if (shop == null) {
                throw new TranslatableException("chestshopMissing");
            }
            if (!sender.isAuthorized(USE_NODE) && !shop.getOwner().equals(player.getUniqueId())) {
                throw new TranslatableException("noPerm", USE_NODE);
            }
            sender.sendTl("chestshopInfoItem", shop.getItem().getType().name());
            sender.sendTl("chestshopInfoPrice", NumberUtil.displayCurrency(shop.getPrice(), this.ess));
            sender.sendTl("chestshopInfoOwner", shop.getOwnerName());
            return;
        }

        if ("list".equals(action)) {
            final Player player = requirePlayer(sender, commandLabel);
            final boolean canBrowse = sender.isAuthorized(USE_NODE);
            final List<ShopRecord> owned = new ArrayList<>();
            for (final ShopRecord shop : shops.all().values()) {
                if (canBrowse || shop.getOwner().equals(player.getUniqueId())) {
                    owned.add(shop);
                }
            }
            if (!canBrowse) {
                sender.sendTl("noPerm", USE_NODE);
            }
            if (owned.isEmpty()) {
                sender.sendTl("chestshopListEmpty");
                return;
            }
            sender.sendTl("chestshopList", owned.size());
            for (final ShopRecord shop : owned) {
                sender.sendTl("chestshopListEntry", shop.getId(), shop.getItem().getType().name(),
                        NumberUtil.displayCurrency(shop.getPrice(), this.ess));
            }
            return;
        }

        if ("reload".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            shops.reloadConfig();
            sender.sendTl("chestshopReloaded", shops.all().size());
            return;
        }

        throw new NotEnoughArgumentsException();
    }

    private void requireAuth(final CommandSource sender, final String node) throws TranslatableException {
        if (!sender.isAuthorized(node)) {
            throw new TranslatableException("noPerm", node);
        }
    }

    private Player requirePlayer(final CommandSource sender, final String commandLabel) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }
        return sender.getPlayer();
    }

    private static Block requireChest(final Player player) throws TranslatableException {
        final Block block = ChestShops.lookedAt(player);
        if (block == null || !(block.getState() instanceof Chest)) {
            throw new TranslatableException("chestshopNoChest");
        }
        return block;
    }

    private BigDecimal price(final ChestShops shops, final String raw) throws TranslatableException {
        final BigDecimal value;
        try {
            value = new BigDecimal(raw).setScale(2, RoundingMode.HALF_UP);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("chestshopBadPrice", raw);
        }
        if (value.doubleValue() < shops.minPrice() || value.doubleValue() > shops.maxPrice()) {
            throw new TranslatableException("chestshopBadPrice", raw);
        }
        return value;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            if (sender.isAuthorized(CREATE_NODE)) {
                options.add("create");
            }
            options.add("remove");
            options.add("info");
            options.add("list");
            if (sender.isAuthorized(ADMIN_NODE)) {
                options.add("reload");
            }
            return options;
        }
        return new ArrayList<>();
    }
}
