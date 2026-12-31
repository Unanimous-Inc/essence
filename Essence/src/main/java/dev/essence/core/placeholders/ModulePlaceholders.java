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

import dev.essence.core.Bounties;
import dev.essence.core.Essence;
import dev.essence.core.Kit;
import dev.essence.core.User;
import dev.essence.core.Warnings;
import dev.essence.core.auction.AuctionEntry;
import dev.essence.core.auction.AuctionHouse;
import dev.essence.core.blocklog.BlockEntry;
import dev.essence.core.death.Deaths;
import dev.essence.core.events.Events;
import dev.essence.core.holograms.Hologram;
import dev.essence.core.holograms.Holograms;
import dev.essence.core.mobstack.SpawnerEntry;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.npcs.Npc;
import dev.essence.core.npcs.Npcs;
import dev.essence.core.punishments.PunishmentEntry;
import dev.essence.core.shops.ChestShops;
import dev.essence.core.shops.ShopRecord;
import dev.essence.core.stats.Stats;
import dev.essence.core.tickets.Tickets;
import dev.essence.core.statusapi.StatusApi;
import dev.essence.core.taxing.Taxing;
import dev.essence.core.timedranks.TimedRanks;
import dev.essence.core.voting.Voting;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The {@code %essence_*%} placeholders owned by the individual feature modules, answered on behalf of
 * {@link PlaceholderSupport#resolve}. An identifier that belongs to a module which is switched off is left
 * unanswered so a server that disabled the feature does not print stale zeroes for it.
 */
final class ModulePlaceholders {

    private ModulePlaceholders() {
    }

    /**
     * Resolves a module placeholder.
     *
     * @param plugin the plugin
     * @param player the player the placeholder is about
     * @param identifier the lower-cased identifier after {@code %essence_}
     * @return the value, or null when the identifier names no module placeholder
     */
    static String resolve(final Essence plugin, final OfflinePlayer player, final String identifier) {
        final String statsValue = stats(plugin, player, identifier);
        if (statsValue != null) {
            return statsValue;
        }
        final String auctionValue = auction(plugin, player, identifier);
        if (auctionValue != null) {
            return auctionValue;
        }
        final String chestShopsValue = chestShops(plugin, player, identifier);
        if (chestShopsValue != null) {
            return chestShopsValue;
        }
        final String punishmentsValue = punishments(plugin, player, identifier);
        if (punishmentsValue != null) {
            return punishmentsValue;
        }
        final String eventsValue = events(plugin, player, identifier);
        if (eventsValue != null) {
            return eventsValue;
        }
        final String deathValue = death(plugin, player, identifier);
        if (deathValue != null) {
            return deathValue;
        }
        final String visibilityValue = visibility(plugin, player, identifier);
        if (visibilityValue != null) {
            return visibilityValue;
        }
        final String timedRanksValue = timedRanks(plugin, player, identifier);
        if (timedRanksValue != null) {
            return timedRanksValue;
        }
        final String blockLogValue = blockLog(plugin, player, identifier);
        if (blockLogValue != null) {
            return blockLogValue;
        }
        final String worthValue = worth(plugin, player, identifier);
        if (worthValue != null) {
            return worthValue;
        }
        final String tradeValue = trade(plugin, player, identifier);
        if (tradeValue != null) {
            return tradeValue;
        }
        final String jailsValue = jails(plugin, player, identifier);
        if (jailsValue != null) {
            return jailsValue;
        }
        final String warningsValue = warnings(plugin, player, identifier);
        if (warningsValue != null) {
            return warningsValue;
        }
        final String bountiesValue = bounties(plugin, player, identifier);
        if (bountiesValue != null) {
            return bountiesValue;
        }
        final String kitsValue = kits(plugin, player, identifier);
        if (kitsValue != null) {
            return kitsValue;
        }
        final String channelsValue = channels(plugin, player, identifier);
        if (channelsValue != null) {
            return channelsValue;
        }
        final String mobstackValue = mobstack(plugin, player, identifier);
        if (mobstackValue != null) {
            return mobstackValue;
        }
        final String votingValue = voting(plugin, player, identifier);
        if (votingValue != null) {
            return votingValue;
        }
        final String taxingValue = taxing(plugin, player, identifier);
        if (taxingValue != null) {
            return taxingValue;
        }
        final String statusValue = statusApi(plugin, player, identifier);
        if (statusValue != null) {
            return statusValue;
        }
        return tickets(plugin, player, identifier);
    }

    private static String stats(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.STATS) || plugin.getStats() == null) {
            return null;
        }
        final Stats.Entry entry = plugin.getStats().get(player.getUniqueId());
        switch (identifier) {
            case "stats_kills":
                return String.valueOf(entry.getKills());
            case "stats_deaths":
                return String.valueOf(entry.getDeaths());
            case "stats_kd_ratio":
                return entry.getDeaths() == 0L
                        ? String.format(Locale.ROOT, "%.2f", (double) entry.getKills())
                        : String.format(Locale.ROOT, "%.2f", (double) entry.getKills() / (double) entry.getDeaths());
            case "stats_playtime":
                return TimedRanks.formatDuration(entry.getPlaytimeSeconds() * 1000L);
            case "stats_playtime_seconds":
                return String.valueOf(entry.getPlaytimeSeconds());
            case "stats_blocks_mined":
                return String.valueOf(entry.getBlocksMined());
            default:
                return null;
        }
    }

    private static String auction(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.AUCTION_HOUSE) || plugin.getAuctionHouse() == null) {
            return null;
        }
        final AuctionHouse store = plugin.getAuctionHouse();
        switch (identifier) {
            case "auction_lots":
                return String.valueOf(store.lotsOf(player.getUniqueId()));
            case "auction_claims":
                return String.valueOf(store.claims(player.getUniqueId()).size());
            case "auction_total":
                return String.valueOf(store.all().size());
            case "auction_max_lots":
                return String.valueOf(store.maxLotsPerPlayer());
            case "auction_expiring":
                return String.valueOf(soonestExpiry(store, player.getUniqueId()) / 1000L);
            case "auction_value":
                return auctionValue(store, player.getUniqueId());
            default:
                return null;
        }
    }

    private static String auctionValue(final AuctionHouse store, final UUID seller) {
        BigDecimal total = BigDecimal.ZERO;
        for (final AuctionEntry entry : store.all().values()) {
            if (entry.getSeller().equals(seller)) {
                total = total.add(entry.getPrice());
            }
        }
        return total.stripTrailingZeros().toPlainString();
    }

    private static long soonestExpiry(final AuctionHouse store, final UUID seller) {
        final long now = System.currentTimeMillis();
        long soonest = 0L;
        for (final AuctionEntry entry : store.all().values()) {
            if (!entry.getSeller().equals(seller)) {
                continue;
            }
            final long left = Math.max(0L, entry.getExpiresAt() - now);
            if (soonest == 0L || left < soonest) {
                soonest = left;
            }
        }
        return soonest;
    }

    private static String chestShops(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.CHEST_SHOPS) || plugin.getChestShops() == null) {
            return null;
        }
        final ChestShops store = plugin.getChestShops();
        switch (identifier) {
            case "chestshop_count":
                return String.valueOf(ownedShops(store, player.getUniqueId()));
            case "chestshop_total":
                return String.valueOf(store.all().size());
            case "chestshop_value":
                return chestShopValue(store, player.getUniqueId());
            default:
                return null;
        }
    }

    private static int ownedShops(final ChestShops store, final UUID owner) {
        int count = 0;
        for (final ShopRecord shop : store.all().values()) {
            if (shop.getOwner().equals(owner)) {
                count++;
            }
        }
        return count;
    }

    private static String chestShopValue(final ChestShops store, final UUID owner) {
        BigDecimal total = BigDecimal.ZERO;
        for (final ShopRecord shop : store.all().values()) {
            if (shop.getOwner().equals(owner)) {
                total = total.add(shop.getPrice());
            }
        }
        return total.stripTrailingZeros().toPlainString();
    }

    private static String punishments(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.PUNISHMENTS) || plugin.getPunishments() == null) {
            return null;
        }
        final List<PunishmentEntry> history = plugin.getPunishments().history(player.getUniqueId());
        switch (identifier) {
            case "punishments_total":
                return String.valueOf(history.size());
            case "punishments_active": {
                int active = 0;
                final long now = System.currentTimeMillis();
                for (final PunishmentEntry entry : history) {
                    if (entry.isActive(now)) {
                        active++;
                    }
                }
                return String.valueOf(active);
            }
            case "punishments_last": {
                final PunishmentEntry last = latest(history);
                return last == null ? "none" : last.getType().name().toLowerCase(Locale.ENGLISH);
            }
            case "punishments_last_reason": {
                final PunishmentEntry last = latest(history);
                return last == null ? "" : last.getReason();
            }
            default:
                return null;
        }
    }

    private static PunishmentEntry latest(final List<PunishmentEntry> history) {
        PunishmentEntry newest = null;
        for (final PunishmentEntry entry : history) {
            if (newest == null || entry.getAt() >= newest.getAt()) {
                newest = entry;
            }
        }
        return newest;
    }

    private static String events(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.EVENTS) || plugin.getEvents() == null) {
            return null;
        }
        final Events store = plugin.getEvents();
        switch (identifier) {
            case "events_count":
                return String.valueOf(store.events().size());
            case "events_list":
                return String.join(", ", store.events().keySet());
            case "events_interval":
                return String.valueOf(store.getIntervalSeconds());
            case "events_chance":
                return String.valueOf(store.getChancePercent());
            default:
                return null;
        }
    }

    private static String death(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.DEATH) || plugin.getDeaths() == null) {
            return null;
        }
        final Deaths store = plugin.getDeaths();
        switch (identifier) {
            case "death_corpse":
                return store.hasCorpse(player.getUniqueId()) ? "true" : "false";
            case "death_corpse_items": {
                final Deaths.Corpse corpse = store.corpse(player.getUniqueId());
                return String.valueOf(corpse == null ? 0 : corpse.items().size());
            }
            case "death_ban": {
                final Long expiry = store.banExpiry(player.getUniqueId());
                return expiry != null && expiry > System.currentTimeMillis() ? "true" : "false";
            }
            case "death_ban_remaining": {
                final Long expiry = store.banExpiry(player.getUniqueId());
                final long left = expiry == null ? 0L : expiry - System.currentTimeMillis();
                return TimedRanks.formatDuration(Math.max(0L, left));
            }
            default:
                return null;
        }
    }

    private static String visibility(final Essence plugin, final OfflinePlayer player, final String identifier) {
        final Player online = player.isOnline() ? player.getPlayer() : null;
        if ("holograms_visible".equals(identifier) || "holograms_count".equals(identifier)) {
            if (!plugin.getModules().isEnabled(CoreModule.HOLOGRAMS) || plugin.getHolograms() == null) {
                return null;
            }
            final Holograms store = plugin.getHolograms();
            if ("holograms_count".equals(identifier)) {
                return String.valueOf(store.all().size());
            }
            int visible = 0;
            for (final Hologram hologram : store.all().values()) {
                if (online == null ? hologram.getPermission().isEmpty() : hologram.isVisibleTo(online)) {
                    visible++;
                }
            }
            return String.valueOf(visible);
        }
        if ("npcs_visible".equals(identifier) || "npcs_count".equals(identifier)) {
            if (!plugin.getModules().isEnabled(CoreModule.NPCS) || plugin.getNpcs() == null) {
                return null;
            }
            final Npcs store = plugin.getNpcs();
            if ("npcs_count".equals(identifier)) {
                return String.valueOf(store.all().size());
            }
            int visible = 0;
            for (final Npc npc : store.all().values()) {
                if (online == null ? npc.getPermission().isEmpty() : npc.isVisibleTo(online)) {
                    visible++;
                }
            }
            return String.valueOf(visible);
        }
        return null;
    }

    private static String timedRanks(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.TIMEDRANKS) || plugin.getTimedRanks() == null) {
            return null;
        }
        switch (identifier) {
            case "rank_count":
                return String.valueOf(plugin.getTimedRanks()
                        .active(player.getUniqueId(), System.currentTimeMillis()).size());
            case "rank_list":
                return String.join(", ", plugin.getTimedRanks()
                        .active(player.getUniqueId(), System.currentTimeMillis()).keySet());
            default:
                return null;
        }
    }

    private static String blockLog(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!"blocklog_player".equals(identifier)) {
            return null;
        }
        if (!plugin.getModules().isEnabled(CoreModule.BLOCKLOG) || plugin.getBlockLog() == null) {
            return null;
        }
        int count = 0;
        for (final BlockEntry entry : plugin.getBlockLog().entries()) {
            if (entry.getPlayer().equals(player.getUniqueId())) {
                count++;
            }
        }
        return String.valueOf(count);
    }

    private static String worth(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.WORTH) || plugin.getWorth() == null) {
            return null;
        }
        switch (identifier) {
            case "worth_multiplier": {
                final User user = plugin.getUser(player.getUniqueId());
                return user == null ? "1" : plugin.getSettings().getMultiplier(user).toPlainString();
            }
            case "worth_hand": {
                final Player online = player.isOnline() ? player.getPlayer() : null;
                if (online == null) {
                    return "0";
                }
                final ItemStack item = online.getInventory().getItemInMainHand();
                if (item == null || item.getType() == Material.AIR) {
                    return "0";
                }
                final BigDecimal price = plugin.getWorth().getPrice(plugin, item);
                return price == null ? "0" : price.toPlainString();
            }
            default:
                return null;
        }
    }

    private static String trade(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.TRADE) || plugin.getTrades() == null) {
            return null;
        }
        switch (identifier) {
            case "trade_pending":
                return bool(plugin.getTrades().hasIncomingRequest(player.getUniqueId()));
            case "trade_outgoing":
                return bool(plugin.getTrades().hasOutgoingRequest(player.getUniqueId()));
            case "trade_trading":
                return bool(plugin.getTrades().isTrading(player.getUniqueId()));
            default:
                return null;
        }
    }

    private static String bool(final boolean value) {
        return value ? "true" : "false";
    }

    private static String jails(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.JAILS) || plugin.getJails() == null) {
            return null;
        }
        final User user = plugin.getUser(player.getUniqueId());
        switch (identifier) {
            case "jail_name":
                return user == null || !user.isJailed() || user.getJail() == null ? "" : user.getJail();
            case "jail_remaining": {
                if (user == null || !user.isJailed() || user.getJailTimeout() <= 0L) {
                    return "0";
                }
                return String.valueOf(Math.max(0L, user.getJailTimeout() - System.currentTimeMillis()) / 1000L);
            }
            default:
                return null;
        }
    }

    private static String warnings(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.WARNINGS) || plugin.getWarnings() == null) {
            return null;
        }
        final String name = player.getName();
        if (name == null) {
            return "";
        }
        Warnings.Warning newest = null;
        for (final Warnings.Warning warning : plugin.getWarnings().get(name)) {
            if (newest == null || warning.getTime() >= newest.getTime()) {
                newest = warning;
            }
        }
        switch (identifier) {
            case "warn_last_reason":
                return newest == null ? "" : newest.getReason();
            case "warn_last_issuer":
                return newest == null ? "" : newest.getIssuer();
            default:
                return null;
        }
    }

    private static String bounties(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.BOUNTIES) || plugin.getBounties() == null) {
            return null;
        }
        final List<Bounties.Entry> pools = plugin.getBounties().top();
        switch (identifier) {
            case "bounty_count":
                return String.valueOf(pools.size());
            case "bounty_top":
                return pools.isEmpty() ? "" : pools.get(0).getTarget();
            case "bounty_top_amount":
                return pools.isEmpty() ? "0" : pools.get(0).getTotal().toPlainString();
            default:
                return null;
        }
    }

    private static String kits(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!identifier.startsWith("kit_cooldown_")) {
            return null;
        }
        if (!plugin.getModules().isEnabled(CoreModule.KITS) || plugin.getKits() == null) {
            return null;
        }
        final String kitName = identifier.substring("kit_cooldown_".length());
        if (plugin.getKits().getKit(kitName) == null) {
            return null;
        }
        final User user = plugin.getUser(player.getUniqueId());
        if (user == null) {
            return "0";
        }
        try {
            final long nextUse = new Kit(kitName, plugin).getNextUse(user);
            if (nextUse <= 0L) {
                return String.valueOf(nextUse);
            }
            return String.valueOf(Math.max(0L, (nextUse - System.currentTimeMillis()) / 1000L));
        } catch (final Exception refused) {
            return null;
        }
    }

    private static String channels(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!"channel".equals(identifier)) {
            return null;
        }
        if (!plugin.getModules().isEnabled(CoreModule.CHANNELS) || plugin.getChannels() == null) {
            return null;
        }
        return plugin.getChannels().getSelected(player.getUniqueId());
    }

    private static String mobstack(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.MOBSTACK) || plugin.getSpawners() == null) {
            return null;
        }
        final Collection<SpawnerEntry> spawners = plugin.getSpawners().all();
        switch (identifier) {
            case "spawners_count":
                return String.valueOf(spawners.size());
            case "spawners_world": {
                final Player online = player.isOnline() ? player.getPlayer() : null;
                if (online == null) {
                    return "0";
                }
                final String world = online.getWorld().getName();
                int count = 0;
                for (final SpawnerEntry entry : spawners) {
                    if (world.equals(entry.getWorld())) {
                        count++;
                    }
                }
                return String.valueOf(count);
            }
            case "spawners_owned":
                return String.valueOf(ownedSpawners(spawners, player.getUniqueId()));
            case "spawners_stack":
                return String.valueOf(ownedStack(spawners, player.getUniqueId()));
            default:
                return null;
        }
    }

    private static int ownedSpawners(final Collection<SpawnerEntry> spawners, final UUID owner) {
        int count = 0;
        for (final SpawnerEntry entry : spawners) {
            if (entry.getOwner().equals(owner.toString())) {
                count++;
            }
        }
        return count;
    }

    private static int ownedStack(final Collection<SpawnerEntry> spawners, final UUID owner) {
        int stack = 0;
        for (final SpawnerEntry entry : spawners) {
            if (entry.getOwner().equals(owner.toString())) {
                stack += entry.getStack();
            }
        }
        return stack;
    }

    private static String voting(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.VOTING) || plugin.getVoting() == null) {
            return null;
        }
        final Voting store = plugin.getVoting();
        switch (identifier) {
            case "votes_pending":
                return String.valueOf(store.pendingFor(player.getUniqueId()).size());
            case "votes_sites":
                return String.valueOf(store.sites().size());
            case "votes_top": {
                final List<Voting.Record> top = store.top(1);
                return top.isEmpty() ? "" : top.get(0).getName();
            }
            case "votes_top_total": {
                final List<Voting.Record> top = store.top(1);
                return top.isEmpty() ? "0" : String.valueOf(top.get(0).getTotal());
            }
            default:
                return null;
        }
    }

    private static String taxing(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.TAXING) || plugin.getTaxing() == null) {
            return null;
        }
        final Taxing store = plugin.getTaxing();
        final Taxing.Run run = store.lastRun();
        switch (identifier) {
            case "taxing_interval":
                return String.valueOf(store.intervalSeconds());
            case "taxing_next_run": {
                final long next = store.nextRunAt();
                return String.valueOf(next <= 0L ? 0L : Math.max(0L, (next - System.currentTimeMillis()) / 1000L));
            }
            case "taxing_percent":
                return store.taxPercent().stripTrailingZeros().toPlainString();
            case "taxing_payout":
                return store.payoutAmount().stripTrailingZeros().toPlainString();
            case "taxing_last_taxed":
                return String.valueOf(run == null ? 0 : run.taxedPlayers());
            case "taxing_last_tax_total":
                return run == null ? "0" : run.taxTotal().stripTrailingZeros().toPlainString();
            case "taxing_last_paid":
                return String.valueOf(run == null ? 0 : run.paidPlayers());
            case "taxing_last_payout_total":
                return run == null ? "0" : run.payoutTotal().stripTrailingZeros().toPlainString();
            default:
                return null;
        }
    }

    private static String statusApi(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.STATUSAPI) || plugin.getStatusApi() == null) {
            return null;
        }
        final StatusApi api = plugin.getStatusApi();
        switch (identifier) {
            case "statusapi_running":
                return api.isRunning() ? "true" : "false";
            case "statusapi_port": {
                final int bound = api.getBoundPort();
                return String.valueOf(bound > 0 ? bound : api.getPort());
            }
            default:
                return null;
        }
    }

    private static String tickets(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.TICKETS) || plugin.getTickets() == null) {
            return null;
        }
        final Tickets store = plugin.getTickets();
        switch (identifier) {
            case "tickets_mine": {
                int waiting = 0;
                for (final Tickets.Ticket ticket : store.all()) {
                    if (ticket.getCreator().equals(player.getUniqueId()) && ticket.getStatus().isWaiting()) {
                        waiting++;
                    }
                }
                return String.valueOf(waiting);
            }
            case "tickets_cooldown":
                return String.valueOf((store.cooldownRemaining(player.getUniqueId()) + 999L) / 1000L);
            default:
                return null;
        }
    }
}
