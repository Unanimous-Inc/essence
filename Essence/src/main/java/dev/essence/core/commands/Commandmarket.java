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
import dev.essence.core.EconomyGuard;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.market.Market;
import dev.essence.core.market.MarketEntry;
import dev.essence.core.market.MarketMenu;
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

/** Browses the player market, lists the item in hand, buys and cancels listings, and edits listing visibility. */
public class Commandmarket extends EssenceCommand {

    private static final String USE_NODE = "essence.market";
    private static final String SELL_NODE = "essence.market.sell";
    private static final String BUY_NODE = "essence.market.use";
    private static final String ADMIN_NODE = "essence.market.admin";
    private static final Map<String, String> SUBCOMMANDS = subcommands(
            "browse", "[page]",
            "sell", "<price>",
            "buy", "<id>",
            "cancel", "<id>",
            "claim", "",
            "mine", "",
            "permission", "<id> <node|none>",
            "reload", "");

    public Commandmarket() {
        super("market");
    }

    @Override
    public Map<String, String> getSubcommands() {
        return SUBCOMMANDS;
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        EconomyGuard.requireEnabled(this.ess);
        final Market market = ((Essence) this.ess).getMarket();
        if (args.length < 1) {
            this.browse(sender, commandLabel, 0);
            return;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("browse".equals(action)) {
            this.browse(sender, commandLabel, args.length > 1 ? page(args[1]) : 0);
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
                throw new TranslatableException("marketNothingInHand");
            }
            final User user = this.ess.getUser(player);
            if (market.lotsOf(player.getUniqueId()) >= market.maxLotsPerPlayer()) {
                throw new TranslatableException("marketTooManyLots", market.maxLotsPerPlayer());
            }
            final BigDecimal fee = percentOf(price, market.listingFeePercent());
            if (fee.signum() > 0 && !user.canAfford(fee)) {
                throw new TranslatableException("marketNotEnoughMoney", NumberUtil.displayCurrency(fee, this.ess));
            }
            final ItemStack listed = hand.clone();
            final MarketEntry entry;
            try {
                entry = market.create(player.getUniqueId(), player.getName(), listed, price,
                        System.currentTimeMillis());
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("marketWriteRefused", refused.getMessage());
            }
            player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            if (fee.signum() > 0) {
                user.takeMoney(fee, null, UserBalanceUpdateEvent.Cause.SPECIAL);
            }
            sender.sendTl("marketListed", entry.getId(), describe(listed), format(price));
            return;
        }

        if ("buy".equals(action)) {
            requireAuth(sender, BUY_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final MarketEntry entry = requireListing(market, args[1]);
            market.buy(player, entry);
            return;
        }

        if ("cancel".equals(action)) {
            requireAuth(sender, USE_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final MarketEntry entry = requireListing(market, args[1]);
            if (!entry.getSeller().equals(player.getUniqueId()) && !sender.isAuthorized(ADMIN_NODE)) {
                throw new TranslatableException("marketNotYours", entry.getId());
            }
            requireRoom(player, entry.getItem());
            try {
                market.remove(entry.getId());
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("marketWriteRefused", refused.getMessage());
            }
            player.getInventory().addItem(entry.getItem().clone());
            sender.sendTl("marketCancelled", entry.getId());
            return;
        }

        if ("claim".equals(action)) {
            requireAuth(sender, USE_NODE);
            final Player player = requirePlayer(sender, commandLabel);
            final List<ItemStack> waiting = market.claims(player.getUniqueId());
            if (waiting.isEmpty()) {
                sender.sendTl("marketClaimNone");
                return;
            }
            for (final ItemStack item : waiting) {
                requireRoom(player, item);
            }
            final List<ItemStack> taken = market.takeClaims(player.getUniqueId());
            for (final ItemStack item : taken) {
                player.getInventory().addItem(item);
            }
            sender.sendTl("marketClaimed", taken.size());
            return;
        }

        if ("mine".equals(action)) {
            requireAuth(sender, USE_NODE);
            final Player player = requirePlayer(sender, commandLabel);
            int shown = 0;
            for (final MarketEntry entry : market.all().values()) {
                if (entry.getSeller().equals(player.getUniqueId())) {
                    sender.sendTl("marketListEntry", entry.getId(), describe(entry.getItem()),
                            format(entry.getPrice()), entry.getPermission().isEmpty() ? "-" : entry.getPermission());
                    shown++;
                }
            }
            if (shown == 0) {
                sender.sendTl("marketListEmpty");
            }
            return;
        }

        if ("permission".equals(action)) {
            requireAuth(sender, USE_NODE);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final MarketEntry entry = requireListing(market, args[1]);
            if (!entry.getSeller().equals(player.getUniqueId()) && !sender.isAuthorized(ADMIN_NODE)) {
                throw new TranslatableException("marketNotYours", entry.getId());
            }
            final String node = "none".equalsIgnoreCase(args[2]) ? "" : args[2].toLowerCase(Locale.ENGLISH);
            final MarketEntry updated;
            try {
                updated = market.setPermission(entry.getId(), node);
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("marketWriteRefused", refused.getMessage());
            }
            if (updated == null) {
                throw new TranslatableException("marketMissing", entry.getId());
            }
            if (node.isEmpty()) {
                sender.sendTl("marketPermissionCleared", entry.getId());
            } else {
                sender.sendTl("marketPermissionSet", entry.getId(), node);
            }
            return;
        }

        if ("reload".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            market.reloadConfig();
            sender.sendTl("marketReloaded", market.all().size());
            return;
        }

        throw new NotEnoughArgumentsException();
    }

    /** Opens the browse screen: a player without the browse node is told so and sees only their own listings. */
    private void browse(final CommandSource sender, final String commandLabel, final int page) throws Exception {
        final Player player = requirePlayer(sender, commandLabel);
        if (!sender.isAuthorized(USE_NODE)) {
            sender.sendTl("noPerm", USE_NODE);
        }
        player.openInventory(MarketMenu.browse((Essence) this.ess, player, page).getInventory());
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

    private static MarketEntry requireListing(final Market market, final String id) throws TranslatableException {
        final MarketEntry entry = market.get(id);
        if (entry == null) {
            throw new TranslatableException("marketMissing", id);
        }
        return entry;
    }

    private static void requireRoom(final Player player, final ItemStack item) throws TranslatableException {
        final Inventory inventory = player.getInventory();
        if (inventory.firstEmpty() == -1) {
            throw new TranslatableException("marketInventoryFull", describe(item));
        }
    }

    private BigDecimal price(final String raw) throws TranslatableException {
        try {
            final BigDecimal value = new BigDecimal(raw);
            if (value.signum() <= 0) {
                throw new TranslatableException("marketBadPrice", raw);
            }
            return value.setScale(2, RoundingMode.HALF_UP);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("marketBadPrice", raw);
        }
    }

    private static int page(final String raw) throws TranslatableException {
        try {
            return Math.max(0, Integer.parseInt(raw) - 1);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("marketBadPage", raw);
        }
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
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender,
                                                 final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            options.add("browse");
            if (sender.isAuthorized(SELL_NODE)) {
                options.add("sell");
            }
            if (sender.isAuthorized(BUY_NODE)) {
                options.add("buy");
            }
            if (sender.isAuthorized(USE_NODE)) {
                options.add("cancel");
                options.add("claim");
                options.add("mine");
                options.add("permission");
            }
            if (sender.isAuthorized(ADMIN_NODE)) {
                options.add("reload");
            }
            return options;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        if (args.length == 2 && ("buy".equals(action) || "cancel".equals(action) || "permission".equals(action))) {
            final Market market = ((Essence) this.ess).getMarket();
            final String required = "buy".equals(action) ? BUY_NODE : USE_NODE;
            if (market == null || !sender.isAuthorized(required)) {
                return new ArrayList<>();
            }
            final Player viewer = sender.isPlayer() ? sender.getPlayer() : null;
            final List<String> options = new ArrayList<>();
            for (final MarketEntry entry : market.all().values()) {
                if ("buy".equals(action)) {
                    if (viewer == null || entry.isVisibleTo(viewer)) {
                        options.add(entry.getId());
                    }
                } else if (viewer == null || entry.getSeller().equals(viewer.getUniqueId())
                        || sender.isAuthorized(ADMIN_NODE)) {
                    options.add(entry.getId());
                }
            }
            return options;
        }
        if (args.length == 3 && "permission".equals(action)) {
            final List<String> scopes = new ArrayList<>();
            scopes.add("none");
            return scopes;
        }
        return new ArrayList<>();
    }
}
