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
import dev.essence.core.EconomyGuard;
import dev.essence.core.User;
import dev.essence.core.auction.AuctionEntry;
import dev.essence.core.auction.AuctionHouse;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Sells, browses, buys, cancels and claims listed items through the auction house. */
public class Commandah extends EssenceCommand {

    private static final String USE_NODE = "essence.auctionhouse.use";
    private static final String SELL_NODE = "essence.auctionhouse.sell";
    private static final String ADMIN_NODE = "essence.auctionhouse.admin";
    private static final Map<String, String> SUBCOMMANDS = subcommands(
            "sell", "<price>",
            "browse", "",
            "buy", "<id>",
            "cancel", "<id>",
            "claim", "",
            "info", "<id>",
            "reload", "");

    public Commandah() {
        super("ah");
    }

    @Override
    public Map<String, String> getSubcommands() {
        return SUBCOMMANDS;
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        EconomyGuard.requireEnabled(this.ess);
        final AuctionHouse house = ((Essence) this.ess).getAuctionHouse();
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("browse".equals(action)) {
            final boolean canBrowse = sender.isAuthorized(USE_NODE);
            final Player viewer = sender.getSender() instanceof Player ? sender.getPlayer() : null;
            final List<AuctionEntry> entries = new ArrayList<>();
            for (final AuctionEntry entry : house.all().values()) {
                if (canBrowse || (viewer != null && entry.getSeller().equals(viewer.getUniqueId()))) {
                    entries.add(entry);
                }
            }
            if (!canBrowse) {
                sender.sendTl("noPerm", USE_NODE);
            }
            if (entries.isEmpty()) {
                sender.sendTl("ahListEmpty");
                return;
            }
            sender.sendTl("ahList", entries.size());
            for (final AuctionEntry entry : entries) {
                sender.sendTl("ahListEntry", entry.getId(), describe(entry.getItem()), format(entry.getPrice()),
                        entry.getSellerName());
            }
            return;
        }

        if ("sell".equals(action)) {
            requireAuth(sender, SELL_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final BigDecimal price = price(args[1]);
            final ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null || hand.getType() == Material.AIR) {
                throw new TranslatableException("ahNothingInHand");
            }
            final User user = this.ess.getUser(player);
            if (house.lotsOf(player.getUniqueId()) >= house.maxLotsPerPlayer()) {
                throw new TranslatableException("ahTooManyLots", house.maxLotsPerPlayer());
            }
            final BigDecimal fee = feeOf(house, price);
            if (fee.signum() > 0 && !user.canAfford(fee)) {
                throw new TranslatableException("ahNotEnoughMoney",
                        NumberUtil.displayCurrency(fee, this.ess));
            }
            final ItemStack listed = hand.clone();
            final AuctionEntry entry;
            try {
                entry = house.create(player.getUniqueId(), player.getName(), listed, price,
                        System.currentTimeMillis());
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("ahWriteRefused", refused.getMessage());
            }
            player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            if (fee.signum() > 0) {
                user.takeMoney(fee, null, UserBalanceUpdateEvent.Cause.SPECIAL);
            }
            sender.sendTl("ahListed", entry.getId(), describe(listed), format(price));
            return;
        }

        if ("buy".equals(action)) {
            requireAuth(sender, USE_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final AuctionEntry entry = requireListing(house, args[1]);
            if (entry.getSeller().equals(player.getUniqueId())) {
                throw new TranslatableException("ahOwnListing");
            }
            final User buyer = this.ess.getUser(player);
            if (!buyer.canAfford(entry.getPrice())) {
                throw new TranslatableException("ahNotEnoughMoney",
                        NumberUtil.displayCurrency(entry.getPrice(), this.ess));
            }
            requireRoom(player, entry.getItem());
            final User seller = this.ess.getUser(entry.getSeller());
            final BigDecimal tax = taxOf(house, entry.getPrice());
            final BigDecimal net = entry.getPrice().subtract(tax);
            try {
                house.remove(entry.getId());
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("ahWriteRefused", refused.getMessage());
            }
            buyer.payUser(seller, net, UserBalanceUpdateEvent.Cause.COMMAND_SELL);
            if (tax.signum() > 0) {
                buyer.takeMoney(tax, null, UserBalanceUpdateEvent.Cause.SPECIAL);
            }
            player.getInventory().addItem(entry.getItem());
            sender.sendTl("ahBought", entry.getId(), describe(entry.getItem()), format(entry.getPrice()),
                    entry.getSellerName());
            return;
        }

        if ("cancel".equals(action)) {
            requireAuth(sender, USE_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final AuctionEntry entry = requireListing(house, args[1]);
            if (!entry.getSeller().equals(player.getUniqueId())) {
                throw new TranslatableException("ahNotYours", entry.getId());
            }
            requireRoom(player, entry.getItem());
            house.remove(entry.getId());
            player.getInventory().addItem(entry.getItem());
            sender.sendTl("ahCancelled", entry.getId());
            return;
        }

        if ("claim".equals(action)) {
            requireAuth(sender, USE_NODE);
            final Player player = requirePlayer(sender, commandLabel);
            final List<ItemStack> waiting = house.claims(player.getUniqueId());
            if (waiting.isEmpty()) {
                sender.sendTl("ahClaimNone");
                return;
            }
            for (final ItemStack item : waiting) {
                requireRoom(player, item);
            }
            final List<ItemStack> taken = house.takeClaims(player.getUniqueId());
            for (final ItemStack item : taken) {
                player.getInventory().addItem(item);
            }
            sender.sendTl("ahClaimed", taken.size());
            return;
        }

        if ("info".equals(action)) {
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final AuctionEntry entry = requireListing(house, args[1]);
            final Player viewer = sender.getSender() instanceof Player ? sender.getPlayer() : null;
            if (!sender.isAuthorized(USE_NODE)
                    && (viewer == null || !entry.getSeller().equals(viewer.getUniqueId()))) {
                throw new TranslatableException("noPerm", USE_NODE);
            }
            sender.sendTl("ahInfoItem", entry.getId(), describe(entry.getItem()));
            sender.sendTl("ahInfoPrice", format(entry.getPrice()));
            sender.sendTl("ahInfoSeller", entry.getSellerName());
            sender.sendTl("ahInfoExpires", String.valueOf(entry.getExpiresAt()));
            return;
        }

        if ("reload".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            house.reloadConfig();
            sender.sendTl("ahReloaded", house.all().size());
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

    private static AuctionEntry requireListing(final AuctionHouse house, final String id) throws TranslatableException {
        final AuctionEntry entry = house.get(id);
        if (entry == null) {
            throw new TranslatableException("ahMissing", id);
        }
        return entry;
    }

    private static void requireRoom(final Player player, final ItemStack item) throws TranslatableException {
        final Inventory inventory = player.getInventory();
        if (inventory.firstEmpty() == -1) {
            throw new TranslatableException("ahInventoryFull", describe(item));
        }
    }

    private BigDecimal price(final String raw) throws TranslatableException {
        try {
            final BigDecimal value = new BigDecimal(raw);
            if (value.signum() <= 0) {
                throw new TranslatableException("ahBadPrice", raw);
            }
            return value.setScale(2, RoundingMode.HALF_UP);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("ahBadPrice", raw);
        }
    }

    private static BigDecimal feeOf(final AuctionHouse house, final BigDecimal price) {
        return percentOf(price, house.listingFeePercent());
    }

    private static BigDecimal taxOf(final AuctionHouse house, final BigDecimal price) {
        return percentOf(price, house.saleTaxPercent());
    }

    private static BigDecimal percentOf(final BigDecimal price, final double percent) {
        if (percent <= 0D) {
            return BigDecimal.ZERO;
        }
        return price.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100D), 2, RoundingMode.HALF_UP);
    }

    private static String describe(final ItemStack item) {
        if (item == null) {
            return "";
        }
        return item.getType().name() + " x" + item.getAmount();
    }

    private static String format(final BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            if (sender.isAuthorized(SELL_NODE)) {
                options.add("sell");
            }
            options.add("browse");
            if (sender.isAuthorized(USE_NODE)) {
                options.add("buy");
                options.add("cancel");
                options.add("claim");
            }
            options.add("info");
            if (sender.isAuthorized(ADMIN_NODE)) {
                options.add("reload");
            }
            return options;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        if (args.length == 2 && ("buy".equals(action) || "cancel".equals(action) || "info".equals(action))) {
            final AuctionHouse house = ((Essence) this.ess).getAuctionHouse();
            if (house == null) {
                return new ArrayList<>();
            }
            final Player viewer = sender.isPlayer() ? sender.getPlayer() : null;
            final List<String> options = new ArrayList<>();
            for (final AuctionEntry entry : house.all().values()) {
                if ("buy".equals(action)) {
                    if (sender.isAuthorized(USE_NODE)
                            && (viewer == null || !entry.getSeller().equals(viewer.getUniqueId()))) {
                        options.add(entry.getId());
                    }
                } else if ("cancel".equals(action)) {
                    if (sender.isAuthorized(USE_NODE)
                            && (viewer == null || entry.getSeller().equals(viewer.getUniqueId()))) {
                        options.add(entry.getId());
                    }
                } else if (sender.isAuthorized(USE_NODE) || viewer == null
                        || entry.getSeller().equals(viewer.getUniqueId())) {
                    options.add(entry.getId());
                }
            }
            return options;
        }
        return new ArrayList<>();
    }
}
