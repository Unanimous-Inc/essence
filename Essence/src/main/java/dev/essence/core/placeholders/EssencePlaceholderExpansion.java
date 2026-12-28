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
import dev.essence.core.crates.CrateKey;
import dev.essence.core.crates.Crates;
import dev.essence.core.enchants.EnchantItem;
import dev.essence.core.enchants.Enchants;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.DateUtil;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.Locale;

/** Provides %essence_*% placeholders through PlaceholderAPI. */
public final class EssencePlaceholderExpansion extends PlaceholderExpansion {

    private final Essence plugin;

    private EssencePlaceholderExpansion(final Essence plugin) {
        this.plugin = plugin;
    }

    public static void register(final Plugin plugin) {
        new EssencePlaceholderExpansion((Essence) plugin).register();
    }

    @Override
    public String getIdentifier() {
        return "essence";
    }

    @Override
    public String getAuthor() {
        return "Essence contributors";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    @Override
    public String onRequest(final OfflinePlayer player, final String identifier) {
        if (player == null) {
            return "";
        }
        final User user = plugin.getUser(player.getUniqueId());
        final String requested = identifier.toLowerCase(Locale.ENGLISH);
        if (requested.startsWith("crate_keys_")) {
            return crateKeyCount(player.getPlayer(), requested.substring("crate_keys_".length()));
        }
        if (requested.startsWith("pvp_")) {
            return bool(plugin.getPvp().isAllowed(identifier.substring("pvp_".length())));
        }
        if (requested.startsWith("enchant_level_")) {
            return enchantLevel(player.getPlayer(), requested.substring("enchant_level_".length()));
        }
        if (requested.startsWith("command_uses_")) {
            return PlaceholderSupport.commandUses(plugin, player, requested.substring("command_uses_".length()));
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
                return visibleWarps(user, null);
            case "warp_categories":
                return visibleWarps(user, Boolean.TRUE);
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
                return dev.essence.core.timedranks.TimedRanks.formatDuration(
                        plugin.getTimedRanks().remainingMillis(player.getUniqueId(), System.currentTimeMillis()));
            case "world_spawn":
                if (player.isOnline() && player.getPlayer() != null) {
                    final org.bukkit.Location spawn = plugin.getWorldSpawns()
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
                    for (final dev.essence.core.claims.Claim claim : plugin.getClaims().ownedBy(player.getUniqueId())) {
                        blocks += claim.blocks();
                    }
                }
                return String.valueOf(blocks);
            }
            case "claim_at":
                if (plugin.getClaims() == null || !player.isOnline() || player.getPlayer() == null) {
                    return "";
                }
                final dev.essence.core.claims.Claim atClaim = plugin.getClaims().at(player.getPlayer().getLocation());
                return atClaim == null ? "" : atClaim.getName();
            case "crate_count":
                return crates() == null ? "0" : String.valueOf(crates().all().size());
            case "crate_list":
                return crates() == null ? "" : String.join(", ", crates().all().keySet());
            case "enchant_count":
                return enchants() == null ? "0" : String.valueOf(enchants().all().size());
            case "enchant_list":
                return enchants() == null ? "" : String.join(", ", enchants().all().keySet());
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
                return PlaceholderSupport.reward(plugin, player, identifier);
            case "market_listings":
                return marketListings(player);
            case "market_lots":
                return market() == null ? "0" : String.valueOf(market().lotsOf(player.getUniqueId()));
            case "market_cooldown":
                return market() == null ? "0" : String.valueOf(market().cooldownRemaining(player.getUniqueId()));
            case "reports_open":
                return PlaceholderSupport.reports(plugin, player, identifier);
            case "tickets_open":
                return String.valueOf(tickets() == null ? 0 : tickets().openCount());
            default:
                final String quest = questPlaceholder(player, identifier);
                return quest != null ? quest : PlaceholderSupport.bank(plugin, player, identifier);
        }
    }

    private Enchants enchants() {
        if (!plugin.getModules().isEnabled(CoreModule.ENCHANTS)) {
            return null;
        }
        return plugin.getEnchants();
    }

    private String enchantLevel(final Player online, final String enchantId) {
        if (online == null || enchants() == null || enchants().get(enchantId) == null) {
            return "0";
        }
        return String.valueOf(EnchantItem.levelOf(plugin, online.getInventory().getItemInMainHand(), enchantId));
    }

    private dev.essence.core.tickets.Tickets tickets() {
        if (!plugin.getModules().isEnabled(CoreModule.TICKETS)) {
            return null;
        }
        return plugin.getTickets();
    }

    private dev.essence.core.market.Market market() {
        if (!plugin.getModules().isEnabled(CoreModule.MARKET)) {
            return null;
        }
        return plugin.getMarket();
    }

    private String marketListings(final OfflinePlayer player) {
        final dev.essence.core.market.Market store = market();
        if (store == null) {
            return "0";
        }
        final Player online = player.isOnline() ? player.getPlayer() : null;
        int count = 0;
        for (final dev.essence.core.market.MarketEntry entry : store.all().values()) {
            if (online == null ? entry.getPermission().isEmpty() : entry.isVisibleTo(online)) {
                count++;
            }
        }
        return String.valueOf(count);
    }

    private String visibleWarps(final User user, final Boolean categoriesOnly) {
        if (!plugin.getModules().isEnabled(CoreModule.WARPS)) {
            return "";
        }
        final java.util.Map<String, java.util.List<String>> visible =
                new dev.essence.core.warps.WarpCategories(plugin).visible(user);
        return String.join(", ", Boolean.TRUE.equals(categoriesOnly)
                ? visible.keySet() : visible.values().stream()
                        .flatMap(java.util.List::stream).collect(java.util.stream.Collectors.toList()));
    }

    private Crates crates() {
        if (!plugin.getModules().isEnabled(CoreModule.CRATES)) {
            return null;
        }
        return plugin.getCrates();
    }

    private String crateKeyCount(final Player online, final String crateId) {
        if (online == null || crates() == null || crates().get(crateId) == null) {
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

    private String questPlaceholder(final OfflinePlayer player, final String identifier) {
        final dev.essence.core.quests.Quests quests = this.plugin.getQuests();
        return quests == null ? null : quests.placeholder(player.getUniqueId(), identifier);
    }

    private static String bool(final boolean value) {
        return value ? "true" : "false";
    }
}
