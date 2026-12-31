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
package dev.essence.core.placeholders;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.claims.Claim;
import dev.essence.core.crates.CrateKey;
import dev.essence.core.crates.Crates;
import dev.essence.core.enchants.EnchantItem;
import dev.essence.core.enchants.Enchants;
import dev.essence.core.market.Market;
import dev.essence.core.market.MarketEntry;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.timedranks.TimedRanks;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.warps.WarpCategories;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Optional PlaceholderAPI bridge. All PAPI classes are reached reflectively so
 * the core plugin still loads on servers without PlaceholderAPI installed.
 */
public final class PlaceholderSupport {

    private static final String API = "me.clip.placeholderapi.PlaceholderAPI";
    private static final String EXPANSION = "dev.essence.core.placeholders.EssencePlaceholderExpansion";
    private static Boolean available;

    private PlaceholderSupport() {
    }

    /**
     * Resolves one {@code %essence_<identifier>%} placeholder for a player, without touching PlaceholderAPI.
     *
     * <p>This is the whole expansion's answer table kept free of PAPI types so it can be driven from a unit test
     * on a server that has PlaceholderAPI only at compile time; {@code EssencePlaceholderExpansion} delegates
     * every request here.</p>
     *
     * @param plugin the plugin
     * @param player the player the placeholder is about
     * @param identifier the identifier after {@code %essence_}
     * @return the value, or null when the identifier names no Essence placeholder
     */
    public static String resolve(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (player == null) {
            return "";
        }
        if (identifier == null) {
            return null;
        }
        final User user = plugin.getUser(player.getUniqueId());
        final String requested = identifier.toLowerCase(Locale.ENGLISH);
        if (requested.startsWith("crate_keys_")) {
            return crateKeyCount(plugin, player.getPlayer(), requested.substring("crate_keys_".length()));
        }
        if (requested.startsWith("pvp_")) {
            return bool(plugin.getPvp().isAllowed(requested.substring("pvp_".length())));
        }
        if (requested.startsWith("enchant_level_")) {
            return enchantLevel(plugin, player.getPlayer(), requested.substring("enchant_level_".length()));
        }
        if (requested.startsWith("command_uses_")) {
            return commandUses(plugin, player, requested.substring("command_uses_".length()));
        }
        switch (requested) {
            case "name":
                return player.getName() == null ? "" : player.getName();
            case "balance":
            case "money":
                return user == null ? "0" : user.getMoney().toPlainString();
            case "balance_formatted":
                return plugin.getSettings().getCurrencySymbol() + (user == null ? "0" : user.getMoney().toPlainString());
            case "home_count":
                return user == null ? "0" : String.valueOf(user.getHomes().size());
            case "home_list":
                return user == null ? "" : String.join(", ", user.getHomes());
            case "warp_count":
                return String.valueOf(plugin.getWarps().getCount());
            case "warps":
                return visibleWarps(plugin, user, null);
            case "warp_categories":
                return visibleWarps(plugin, user, Boolean.TRUE);
            case "warp_list":
                return String.join(", ", plugin.getWarps().getList());
            case "kit_count":
                return String.valueOf(plugin.getKits().getKitKeys().size());
            case "kit_list":
                return String.join(", ", plugin.getKits().getKitKeys());
            case "afk":
                return bool(user != null && user.isAfk());
            case "vanished":
                return bool(user != null && user.isVanished());
            case "jailed":
                return bool(user != null && user.isJailed());
            case "muted":
                return bool(user != null && user.isMuted());
            case "nickname":
            case "display_name":
                return user == null ? "" : ChatColor.stripColor(user.getDisplayName());
            case "warn_count":
                return String.valueOf(plugin.getWarnings().get(player.getName()).size());
            case "rank_expiry":
                return TimedRanks.formatDuration(
                        plugin.getTimedRanks().remainingMillis(player.getUniqueId(), System.currentTimeMillis()));
            case "world_spawn":
                if (player.isOnline() && player.getPlayer() != null) {
                    final Location spawn = plugin.getWorldSpawns()
                            .spawn(player.getPlayer().getWorld().getName());
                    if (spawn != null) {
                        return spawn.getBlockX() + ", " + spawn.getBlockY() + ", " + spawn.getBlockZ();
                    }
                }
                return "";
            case "last_seen":
                if (player.isOnline()) {
                    return "online";
                }
                return user == null ? "" : DateUtil.formatDateDiff(user.getLastOnlineActivity());
            case "god":
                return bool(user != null && user.isGodModeEnabled());
            case "fly":
                return bool(user != null && user.isFlyModeEnabled());
            case "mail_count":
                return user == null ? "0" : String.valueOf(user.getMails().size());
            case "bounty":
                return plugin.getBounties().get(player.getName()).toPlainString();
            case "claim_count":
                return String.valueOf(plugin.getClaims() == null ? 0 : plugin.getClaims().ownedBy(player.getUniqueId()).size());
            case "claim_blocks": {
                long blocks = 0L;
                if (plugin.getClaims() != null) {
                    for (final Claim claim : plugin.getClaims().ownedBy(player.getUniqueId())) {
                        blocks += claim.blocks();
                    }
                }
                return String.valueOf(blocks);
            }
            case "claim_at":
                if (plugin.getClaims() == null || !player.isOnline() || player.getPlayer() == null) {
                    return "";
                }
                final Claim atClaim = plugin.getClaims().at(player.getPlayer().getLocation());
                return atClaim == null ? "" : atClaim.getName();
            case "crate_count":
                return crates(plugin) == null ? "0" : String.valueOf(crates(plugin).all().size());
            case "crate_list":
                return crates(plugin) == null ? "" : String.join(", ", crates(plugin).all().keySet());
            case "crate_key_total":
                return crateKeyTotal(plugin, player.getPlayer());
            case "enchant_count":
                return enchants(plugin) == null ? "0" : String.valueOf(enchants(plugin).all().size());
            case "enchant_list":
                return enchants(plugin) == null ? "" : String.join(", ", enchants(plugin).all().keySet());
            case "blocklog_count":
                return String.valueOf(plugin.getBlockLog() == null ? 0 : plugin.getBlockLog().entries().size());
            case "hud_visible":
            case "hud_enabled":
                return bool(plugin.getHud() != null && player.isOnline() && player.getPlayer() != null
                        && plugin.getHud().anyVisible(player.getPlayer()));
            case "daily_streak":
            case "votes":
            case "vote_count":
            case "daily_ready":
                return reward(plugin, player, identifier);
            case "votes_total":
            case "votes_streak":
                return voting(plugin, player, identifier);
            case "market_listings":
                return marketListings(plugin, player);
            case "market_lots":
                return market(plugin) == null ? "0" : String.valueOf(market(plugin).lotsOf(player.getUniqueId()));
            case "market_cooldown":
                return market(plugin) == null ? "0" : String.valueOf(market(plugin).cooldownRemaining(player.getUniqueId()));
            case "market_total":
                return market(plugin) == null ? "0" : String.valueOf(market(plugin).all().size());
            case "market_value":
                return marketValue(plugin, player);
            case "reports_open":
            case "reports_mine":
            case "reports_cooldown":
                return reports(plugin, player, identifier);
            case "tickets_open":
                return tickets(plugin, player, identifier);
            case "anticheat_frozen":
            case "anticheat_frozen_count":
            case "anticheat_hooks":
                return anticheat(plugin, player, identifier);
            default:
                final String module = ModulePlaceholders.resolve(plugin, player, requested);
                final String fallback = module != null ? module : questPlaceholder(plugin, player, identifier);
                return fallback != null ? fallback : bank(plugin, player, identifier);
        }
    }

    /**
     * The reward placeholders: a player's daily streak, their vote count and whether their daily reward is ready.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no reward placeholder
     */
    public static String reward(final Essence ess, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.rewards.Rewards rewards = ess.getRewards();
        if (rewards == null || identifier == null) {
            return null;
        }
        final java.util.UUID id = player.getUniqueId();
        switch (identifier.toLowerCase(java.util.Locale.ENGLISH)) {
            case "daily_streak":
                return String.valueOf(rewards.get(id).getStreak());
            case "votes":
            case "vote_count":
                return String.valueOf(rewards.get(id).getVotes());
            case "daily_ready":
                return rewards.dailyCooldownRemaining(id) == 0L ? "true" : "false";
            default:
                return null;
        }
    }

    /**
     * The voting placeholders: a player's total votes and their current vote streak, zero while the module is off.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no voting placeholder
     */
    public static String voting(final Essence ess, final OfflinePlayer player, final String identifier) {
        if (identifier == null || player == null) {
            return null;
        }
        final String key = identifier.toLowerCase(java.util.Locale.ENGLISH);
        if (!"votes_total".equals(key) && !"votes_streak".equals(key)) {
            return null;
        }
        if (!ess.getModules().isEnabled(dev.essence.core.modules.CoreModule.VOTING) || ess.getVoting() == null) {
            return "0";
        }
        final dev.essence.core.voting.Voting.Record record = ess.getVoting().get(player.getUniqueId());
        return "votes_streak".equals(key) ? String.valueOf(record.getStreak()) : String.valueOf(record.getTotal());
    }

    /**
     * The command-usage placeholder: how many times the player has run a command, or 0 when the cmdstats module is
     * off, the command has not been run, or the player's permissions do not include that command.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param command the command name
     * @return the player's run count
     */
    public static String commandUses(final Essence ess, final OfflinePlayer player, final String command) {
        if (ess == null || player == null || command == null) {
            return "0";
        }
        if (!ess.getModules().isEnabled(dev.essence.core.modules.CoreModule.CMDSTATS) || ess.getCmdStats() == null) {
            return "0";
        }
        final String name = command.toLowerCase(java.util.Locale.ENGLISH);
        final String node = "essence." + ("r".equals(name) ? "msg" : name);
        final org.bukkit.entity.Player online = player.isOnline() ? player.getPlayer() : null;
        if (online != null && !online.hasPermission(node)) {
            return "0";
        }
        return String.valueOf(ess.getCmdStats().playerUses(player.getUniqueId(), name));
    }

    /**
     * The ticket placeholders: how many tickets are still waiting for a staff member, zero while the module is off.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about, unused by the queue count but part of the seam
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no ticket placeholder
     */
    public static String tickets(final Essence ess, final OfflinePlayer player, final String identifier) {
        if (identifier == null || !"tickets_open".equals(identifier.toLowerCase(java.util.Locale.ENGLISH))) {
            return null;
        }
        if (!ess.getModules().isEnabled(dev.essence.core.modules.CoreModule.TICKETS)) {
            return "0";
        }
        return String.valueOf(ess.getTickets().openCount());
    }

    /**
     * The anticheat placeholders: whether the player is frozen, how many online players are frozen, and how many
     * anti-cheat plugins are hooked.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no anticheat placeholder
     */
    public static String anticheat(final Essence ess, final OfflinePlayer player, final String identifier) {
        if (ess.getAnticheat() == null || identifier == null
                || !ess.getModules().isEnabled(dev.essence.core.modules.CoreModule.ANTICHEAT)) {
            return null;
        }
        switch (identifier.toLowerCase(java.util.Locale.ENGLISH)) {
            case "anticheat_frozen": {
                final User user = player == null ? null : ess.getUser(player.getUniqueId());
                return user != null && user.isFreeze() ? "true" : "false";
            }
            case "anticheat_frozen_count":
                return String.valueOf(ess.getAnticheat().frozenCount());
            case "anticheat_hooks":
                return String.valueOf(ess.getAnticheat().getHooks().hooked().size());
            default:
                return null;
        }
    }

    /**
     * The report placeholders: how many reports are still waiting for a staff member, how many this player filed and
     * how long until the player may file another.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the value, or null when the identifier names no report placeholder
     */
    public static String reports(final Essence ess, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.reports.Reports reports = ess.getReports();
        if (reports == null || identifier == null) {
            return null;
        }
        switch (identifier.toLowerCase(java.util.Locale.ENGLISH)) {
            case "reports_open":
                return String.valueOf(reports.openCount());
            case "reports_mine":
                return String.valueOf(reportsMine(reports, player));
            case "reports_cooldown":
                return String.valueOf(reports.cooldownRemaining(player.getUniqueId()) / 1000L);
            default:
                return null;
        }
    }

    /**
     * The bank placeholders: a player's balance in one of the bank's currencies, named {@code bank_<currency>}.
     *
     * @param ess the plugin
     * @param player the player the placeholder is about
     * @param identifier the placeholder name without the {@code essence_} prefix
     * @return the balance, or null when the identifier names no currency
     */
    public static String bank(final Essence ess, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.banks.Banks banks = ess.getBanks();
        if (banks == null || identifier == null || !identifier.toLowerCase(java.util.Locale.ENGLISH).startsWith("bank_")) {
            return null;
        }
        final String currency = identifier.substring("bank_".length());
        if (banks.currency(currency) == null) {
            return null;
        }
        return banks.balance(player.getUniqueId(), currency).toPlainString();
    }

    private static int reportsMine(final dev.essence.core.reports.Reports reports, final OfflinePlayer player) {
        int count = 0;
        for (final dev.essence.core.reports.Reports.Report report : reports.all()) {
            if (report.getReporter().equals(player.getUniqueId())) {
                count++;
            }
        }
        return count;
    }

    public static boolean isAvailable() {
        if (available == null) {
            try {
                Class.forName(API);
                available = Boolean.TRUE;
            } catch (final Throwable ignored) {
                available = Boolean.FALSE;
            }
        }
        return available.booleanValue();
    }

    /** Replaces %placeholders% in text for the given player, if PAPI is present. */
    public static String setPlaceholders(final OfflinePlayer player, final String input) {
        if (!isAvailable() || input == null || input.indexOf('%') < 0) {
            return input;
        }
        try {
            final Method method = Class.forName(API).getMethod("setPlaceholders", OfflinePlayer.class, String.class);
            return (String) method.invoke(null, player, input);
        } catch (final Throwable ignored) {
            return input;
        }
    }

    /** Registers the Essence expansion when PlaceholderAPI is installed. */
    public static void register(final Essence ess) {
        if (!isAvailable()) {
            return;
        }
        try {
            final Class<?> type = Class.forName(EXPANSION);
            final Method method = type.getMethod("register", Plugin.class);
            method.invoke(null, ess);
            ess.getLogger().info("PlaceholderAPI support enabled.");
        } catch (final Throwable e) {
            ess.getLogger().warning("Unable to register Essence PlaceholderAPI expansion: " + e.getMessage());
        }
    }

    private static Enchants enchants(final Essence plugin) {
        if (!plugin.getModules().isEnabled(CoreModule.ENCHANTS)) {
            return null;
        }
        return plugin.getEnchants();
    }

    private static String enchantLevel(final Essence plugin, final Player online, final String enchantId) {
        if (online == null || enchants(plugin) == null || enchants(plugin).get(enchantId) == null) {
            return "0";
        }
        return String.valueOf(EnchantItem.levelOf(plugin, online.getInventory().getItemInMainHand(), enchantId));
    }

    private static Market market(final Essence plugin) {
        if (!plugin.getModules().isEnabled(CoreModule.MARKET)) {
            return null;
        }
        return plugin.getMarket();
    }

    private static String marketValue(final Essence plugin, final OfflinePlayer player) {
        final Market store = market(plugin);
        if (store == null) {
            return "0";
        }
        BigDecimal total = BigDecimal.ZERO;
        for (final MarketEntry entry : store.all().values()) {
            if (entry.getSeller().equals(player.getUniqueId())) {
                total = total.add(entry.getPrice());
            }
        }
        return total.stripTrailingZeros().toPlainString();
    }

    private static String marketListings(final Essence plugin, final OfflinePlayer player) {
        final Market store = market(plugin);
        if (store == null) {
            return "0";
        }
        final Player online = player.isOnline() ? player.getPlayer() : null;
        int count = 0;
        for (final MarketEntry entry : store.all().values()) {
            if (online == null ? entry.getPermission().isEmpty() : entry.isVisibleTo(online)) {
                count++;
            }
        }
        return String.valueOf(count);
    }

    private static String visibleWarps(final Essence plugin, final User user, final Boolean categoriesOnly) {
        if (!plugin.getModules().isEnabled(CoreModule.WARPS)) {
            return "";
        }
        final Map<String, List<String>> visible = new WarpCategories(plugin).visible(user);
        return String.join(", ", Boolean.TRUE.equals(categoriesOnly)
                ? visible.keySet() : visible.values().stream()
                        .flatMap(List::stream).collect(Collectors.toList()));
    }

    private static Crates crates(final Essence plugin) {
        if (!plugin.getModules().isEnabled(CoreModule.CRATES)) {
            return null;
        }
        return plugin.getCrates();
    }

    private static String crateKeyCount(final Essence plugin, final Player online, final String crateId) {
        if (online == null || crates(plugin) == null || crates(plugin).get(crateId) == null) {
            return "0";
        }
        int count = 0;
        for (final ItemStack item : online.getInventory().getContents()) {
            if (crateId.equals(CrateKey.crateIdOf(plugin, item))) {
                count += item.getAmount();
            }
        }
        return String.valueOf(count);
    }

    private static String crateKeyTotal(final Essence plugin, final Player online) {
        if (online == null || crates(plugin) == null) {
            return "0";
        }
        int count = 0;
        for (final ItemStack item : online.getInventory().getContents()) {
            final String crateId = CrateKey.crateIdOf(plugin, item);
            if (crateId != null && crates(plugin).get(crateId) != null) {
                count += item.getAmount();
            }
        }
        return String.valueOf(count);
    }

    private static String questPlaceholder(final Essence plugin, final OfflinePlayer player, final String identifier) {
        final dev.essence.core.quests.Quests quests = plugin.getQuests();
        return quests == null ? null : quests.placeholder(player.getUniqueId(), identifier);
    }

    private static String bool(final boolean value) {
        return value ? "true" : "false";
    }
}
