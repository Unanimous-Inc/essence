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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.blocklog.BlockEntry;
import dev.essence.core.crates.CrateDefinition;
import dev.essence.core.crates.CrateKey;
import dev.essence.core.punishments.PunishmentType;
import dev.essence.core.taxing.Taxing;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code %essence_*%} placeholders every module exposes: the stats counters, auction lots and claims, chest
 * shop counts, punishment history, random event definitions, death corpses and bans, per-permission hologram and NPC
 * visibility counts, timed rank counts, the per-player block log count and the report count and cooldown. Each case
 * reads through the PAPI-free {@link PlaceholderSupport#resolve} seam the expansion delegates to, so the suite runs
 * without PlaceholderAPI installed.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PlaceholderModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("placeholderworld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final String id : new ArrayList<>(this.ess.getHolograms().all().keySet())) {
            this.ess.getHolograms().delete(id);
        }
        for (final String id : new ArrayList<>(this.ess.getNpcs().all().keySet())) {
            this.ess.getNpcs().delete(id);
        }
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        if (this.ess.getHolograms() != null) {
            for (final String id : new ArrayList<>(this.ess.getHolograms().all().keySet())) {
                this.ess.getHolograms().delete(id);
            }
        }
    }

    @Test
    public void theStatsPlaceholdersReportTheStoredCounters() {
        final PlayerMock subject = this.player("ph_stats");
        this.ess.getStats().recordKill(subject.getUniqueId(), subject.getName());
        this.ess.getStats().recordKill(subject.getUniqueId(), subject.getName());
        this.ess.getStats().recordKill(subject.getUniqueId(), subject.getName());
        this.ess.getStats().recordDeath(subject.getUniqueId(), subject.getName());
        this.ess.getStats().recordBlockMined(subject.getUniqueId(), subject.getName());
        this.ess.getStats().recordPlaytime(subject.getUniqueId(), subject.getName(), 90L);

        assertEquals("3", this.placeholder(subject, "stats_kills"),
                "the stats placeholders did not report the three recorded kills");
        assertEquals("1", this.placeholder(subject, "stats_deaths"),
                "the stats placeholders did not report the recorded death");
        assertEquals("3.00", this.placeholder(subject, "stats_kd_ratio"),
                "the kill/death ratio did not divide three kills by one death");
        assertEquals("1m 30s", this.placeholder(subject, "stats_playtime"),
                "the formatted playtime did not render ninety seconds as 1m 30s");
        assertEquals("90", this.placeholder(subject, "stats_playtime_seconds"),
                "the playtime seconds placeholder did not report the stored ninety seconds");
        assertEquals("1", this.placeholder(subject, "stats_blocks_mined"),
                "the stats placeholders did not report the recorded block break");
    }

    @Test
    public void theAuctionPlaceholdersReportLotsClaimsAndExpiry() {
        final PlayerMock seller = this.player("ph_auction");
        final long now = System.currentTimeMillis();
        this.ess.getAuctionHouse().create(seller.getUniqueId(), seller.getName(),
                new ItemStack(Material.DIAMOND), BigDecimal.TEN, now);

        assertEquals("1", this.placeholder(seller, "auction_lots"),
                "the auction placeholders did not count the seller's own listing");
        assertEquals("0", this.placeholder(seller, "auction_claims"),
                "an unexpired listing should leave the claim box empty");
        assertEquals(String.valueOf(this.ess.getAuctionHouse().maxLotsPerPlayer()),
                this.placeholder(seller, "auction_max_lots"),
                "the auction max-lots placeholder did not name the configured maximum");
        final long expiring = Long.parseLong(this.placeholder(seller, "auction_expiring"));
        assertTrue(expiring > 0L && expiring <= 48L * 3600L,
                "a listing created just now should expire within its configured 48 hours, saw " + expiring);
        assertTrue(Integer.parseInt(this.placeholder(seller, "auction_total")) >= 1,
                "the auction total did not include the new listing");

        this.ess.getAuctionHouse().expireDue(now + 49L * 3600L * 1000L);

        assertEquals("0", this.placeholder(seller, "auction_lots"),
                "an expired listing should no longer count as one of the seller's lots");
        assertEquals("1", this.placeholder(seller, "auction_claims"),
                "an expired listing should move its item into the seller's claim box");
        assertEquals("0", this.placeholder(seller, "auction_expiring"),
                "a seller with no listing left should have no expiry to wait for");
    }

    @Test
    public void theChestShopPlaceholdersCountOwnedAndTotalShops() {
        final PlayerMock owner = this.player("ph_shop");
        final Block chest = this.world.getBlockAt(10, 64, 10);
        chest.setType(Material.CHEST);
        this.ess.getChestShops().create(owner.getUniqueId(), owner.getName(), chest,
                new ItemStack(Material.STONE), BigDecimal.valueOf(5));

        assertEquals("1", this.placeholder(owner, "chestshop_count"),
                "the chest shop placeholders did not count the shop the player owns");
        assertTrue(Integer.parseInt(this.placeholder(owner, "chestshop_total")) >= 1,
                "the chest shop total did not include the new shop");
    }

    @Test
    public void thePunishmentPlaceholdersReportHistoryAndActiveEntries() {
        final PlayerMock target = this.player("ph_punish");
        this.ess.getPunishments().record(PunishmentType.MUTE, null, "steward", target.getUniqueId(),
                target.getName(), "caps", System.currentTimeMillis() + 600000L);
        this.ess.getPunishments().record(PunishmentType.WARN, null, "steward", target.getUniqueId(),
                target.getName(), "spam", System.currentTimeMillis() - 1000L);

        assertEquals("2", this.placeholder(target, "punishments_total"),
                "the punishment placeholders did not count both history entries");
        assertEquals("1", this.placeholder(target, "punishments_active"),
                "only the running mute should count as an active punishment");
        assertEquals("warn", this.placeholder(target, "punishments_last"),
                "the last-punishment placeholder did not name the newest entry's type");
        assertEquals("spam", this.placeholder(target, "punishments_last_reason"),
                "the last-punishment-reason placeholder did not carry the newest entry's reason");
    }

    @Test
    public void theEventPlaceholdersReportTheDefinedRandomEvents() {
        final PlayerMock player = this.player("ph_events");

        assertEquals("2", this.placeholder(player, "events_count"),
                "the events count did not match the two shipped random event definitions");
        assertEquals("airdrop, meteor", this.placeholder(player, "events_list"),
                "the events list did not name the shipped events in file order");
        assertEquals("300", this.placeholder(player, "events_interval"),
                "the events interval did not report the shipped 300 second roll interval");
        assertEquals("25", this.placeholder(player, "events_chance"),
                "the events chance did not report the shipped 25 percent chance");
    }

    @Test
    public void theDeathPlaceholdersReportCorpseAndBan() {
        final PlayerMock victim = this.player("ph_death");
        this.ess.getDeaths().storeCorpse(victim.getUniqueId(), this.world.getSpawnLocation(),
                Arrays.asList(new ItemStack(Material.APPLE), new ItemStack(Material.BREAD)));
        this.ess.getDeaths().ban(victim.getUniqueId(), System.currentTimeMillis() + 180000L);

        assertEquals("true", this.placeholder(victim, "death_corpse"),
                "the death placeholders did not report the stored corpse");
        assertEquals("2", this.placeholder(victim, "death_corpse_items"),
                "the corpse item count did not count both stored items");
        assertEquals("true", this.placeholder(victim, "death_ban"),
                "the death placeholders did not report the active death ban");
        final String remaining = this.placeholder(victim, "death_ban_remaining");
        assertTrue(remaining != null && !"0s".equals(remaining),
                "the death ban remaining time was empty for a three minute ban: " + remaining);
    }

    @Test
    public void theHologramAndNpcPlaceholdersOnlyCountWhatThePlayerMaySee() {
        final PlayerMock viewer = this.player("ph_viewer");
        final PlayerMock outsider = this.player("ph_outsider");
        this.ess.getHolograms().create("ph_holo_open", this.world.getSpawnLocation(), "open", "");
        this.ess.getHolograms().create("ph_holo_vip", this.world.getSpawnLocation(), "vip", "essence.ph.holo");
        this.ess.getNpcs().create("ph_npc_open", this.world.getSpawnLocation(), "Open");
        this.ess.getNpcs().create("ph_npc_vip", this.world.getSpawnLocation(), "Vip");
        this.ess.getNpcs().setPermission("ph_npc_vip", "essence.ph.npc");
        this.attachments.add(viewer.addAttachment(this.ess, "essence.ph.holo", true));
        this.attachments.add(viewer.addAttachment(this.ess, "essence.ph.npc", true));

        assertEquals("2", this.placeholder(viewer, "holograms_visible"),
                "a viewer holding the hologram node should see both holograms");
        assertEquals("1", this.placeholder(outsider, "holograms_visible"),
                "an outsider should only count the hologram without a permission");
        assertEquals("2", this.placeholder(viewer, "npcs_visible"),
                "a viewer holding the NPC node should see both NPCs");
        assertEquals("1", this.placeholder(outsider, "npcs_visible"),
                "an outsider should only count the NPC without a permission");
        assertEquals("2", this.placeholder(outsider, "holograms_count"),
                "the hologram total should count every definition regardless of visibility");
        assertEquals("2", this.placeholder(outsider, "npcs_count"),
                "the NPC total should count every definition regardless of visibility");
    }

    @Test
    public void theTimedRankPlaceholdersListTheHeldRanks() {
        final PlayerMock holder = this.player("ph_rank");
        this.ess.getTimedRanks().grant(holder.getUniqueId(), "vip", 3600000L, System.currentTimeMillis());

        assertEquals("1", this.placeholder(holder, "rank_count"),
                "the timed rank count did not count the held vip grant");
        assertEquals("vip", this.placeholder(holder, "rank_list"),
                "the timed rank list did not name the held vip grant");
    }

    @Test
    public void theBlockLogPlaceholderCountsThisPlayersEntries() {
        final PlayerMock miner = this.player("ph_blocklog");
        final Location at = this.world.getBlockAt(3, 64, 3).getLocation();
        this.ess.getBlockLog().log(miner.getUniqueId(), miner.getName(), BlockEntry.Action.BREAK, "STONE", at);
        this.ess.getBlockLog().log(miner.getUniqueId(), miner.getName(), BlockEntry.Action.PLACE, "DIRT", at);

        assertEquals("2", this.placeholder(miner, "blocklog_player"),
                "the per-player block log placeholder did not count both entries");
    }

    @Test
    public void theReportPlaceholdersReportFiledCountAndCooldown() {
        final PlayerMock reporter = this.player("ph_reporter");
        final PlayerMock target = this.player("ph_target");
        this.ess.getReports().submit(reporter.getUniqueId(), reporter.getName(), target.getUniqueId(),
                target.getName(), "griefing");

        assertEquals("1", this.placeholder(reporter, "reports_mine"),
                "the report count did not count the report the player filed");
        final String cooldown = this.placeholder(reporter, "reports_cooldown");
        assertTrue(cooldown != null && Long.parseLong(cooldown) > 0L,
                "a reporter on cooldown should see a positive number of seconds, saw " + cooldown);
    }

    @Test
    public void aDisabledModuleAnswersNoPlaceholders() throws IOException {
        final PlayerMock subject = this.player("ph_disabled");
        this.ess.getStats().recordKill(subject.getUniqueId(), subject.getName());
        assertEquals("1", this.placeholder(subject, "stats_kills"),
                "the stats placeholder should answer while the module is on");

        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] shipped = Files.readAllBytes(file.toPath());
        try {
            this.writeModuleEnabled(file, "stats", false);
            this.ess.reload();
            assertNull(this.placeholder(subject, "stats_kills"),
                    "a disabled stats module should not answer its placeholders");
        } finally {
            Files.write(file.toPath(), shipped);
            this.ess.reload();
        }
    }

    @Test
    public void theWorthPlaceholdersReportTheHeldPriceAndSellMultiplier() {
        final PlayerMock subject = this.player("ph_worth");
        this.ess.getWorth().setPrice(this.ess, new ItemStack(Material.DIAMOND), 12.5D);
        subject.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND));

        assertEquals("12.5", this.placeholder(subject, "worth_hand"),
                "the worth placeholder did not report the 12.5 price of the diamond in the player's hand");
        assertEquals(0, new BigDecimal(this.placeholder(subject, "worth_multiplier")).compareTo(BigDecimal.ONE),
                "the worth multiplier placeholder did not report the shipped default of 1.0");
    }

    @Test
    public void theTradePlaceholdersReportPendingRequestsAndSessions() throws Exception {
        final PlayerMock asker = this.player("ph_trader_a");
        final PlayerMock target = this.player("ph_trader_b");
        this.ess.getTrades().request(asker, target);

        assertEquals("true", this.placeholder(asker, "trade_outgoing"),
                "the trade placeholders did not report the outgoing request the player sent");
        assertEquals("true", this.placeholder(target, "trade_pending"),
                "the trade placeholders did not report the incoming request the target received");
        assertEquals("false", this.placeholder(asker, "trade_pending"),
                "the asker should have no incoming trade request");
        assertEquals("false", this.placeholder(asker, "trade_trading"),
                "a pending request is not yet a trade session");
    }

    @Test
    public void theJailPlaceholdersReportTheJailAndTheRemainingSentence() {
        final PlayerMock prisoner = this.player("ph_jail");
        final User user = this.ess.getUser(prisoner);
        user.setJailed(true);
        user.setJail("ph_jail_cell");
        user.setJailTimeout(System.currentTimeMillis() + 180000L);

        assertEquals("ph_jail_cell", this.placeholder(prisoner, "jail_name"),
                "the jail placeholder did not name the jail the player is held in");
        final String remaining = this.placeholder(prisoner, "jail_remaining");
        assertTrue(remaining != null && Long.parseLong(remaining) > 0L,
                "a prisoner serving three minutes had no positive sentence left: " + remaining);

        final PlayerMock free = this.player("ph_free");
        assertEquals("", this.placeholder(free, "jail_name"),
                "a player who is not jailed should have no jail name");
        assertEquals("0", this.placeholder(free, "jail_remaining"),
                "a player who is not jailed should have no sentence left");
    }

    @Test
    public void theWarningPlaceholdersReportTheLatestWarning() throws Exception {
        final PlayerMock subject = this.player("ph_warn");
        this.ess.getWarnings().add(subject.getName(), "steward", "spam");

        assertEquals("spam", this.placeholder(subject, "warn_last_reason"),
                "the warning placeholders did not report the recorded warning's reason");
        assertEquals("steward", this.placeholder(subject, "warn_last_issuer"),
                "the warning placeholders did not report the recorded warning's issuer");
    }

    @Test
    public void theBountyPlaceholdersReportTheRichestPool() throws Exception {
        final PlayerMock subject = this.player("ph_bounty");
        this.ess.getBounties().add("ph_bounty_one", BigDecimal.valueOf(50));
        this.ess.getBounties().add("ph_bounty_two", BigDecimal.valueOf(100));

        assertTrue(Integer.parseInt(this.placeholder(subject, "bounty_count")) >= 2,
                "the bounty count did not count both recorded pools");
        assertEquals("ph_bounty_two", this.placeholder(subject, "bounty_top"),
                "the bounty leaderboard did not name the richest pool's holder");
        assertEquals(0, new BigDecimal(this.placeholder(subject, "bounty_top_amount")).compareTo(BigDecimal.valueOf(100)),
                "the bounty leaderboard did not report the richest pool's 100");
    }

    @Test
    public void theKitCooldownPlaceholderReportsTheTimeLeft() {
        final PlayerMock subject = this.player("ph_kit");
        this.ess.getUser(subject).setKitTimestamp("tools", System.currentTimeMillis());

        final String cooldown = this.placeholder(subject, "kit_cooldown_tools");
        assertTrue(cooldown != null && Long.parseLong(cooldown) > 0L && Long.parseLong(cooldown) <= 10L,
                "a tools kit with a ten second delay just used should report a positive cooldown up to ten: " + cooldown);
        assertNull(this.placeholder(subject, "kit_cooldown_no_such_kit"),
                "an unknown kit should leave the kit cooldown placeholder unanswered");
    }

    @Test
    public void theKitCooldownPlaceholderReflectsThePermissionOverride() {
        final PlayerMock subject = this.player("ph_kit_override");
        this.ess.getUser(subject).setKitTimestamp("tools", System.currentTimeMillis());
        this.attachments.add(subject.addAttachment(this.ess, "essence.kits.cooldown.30", true));
        Essence.TESTING = false;
        try {
            final String cooldown = this.placeholder(subject, "kit_cooldown_tools");
            final long seconds = Long.parseLong(cooldown);
            assertTrue(seconds > 10L && seconds <= 30L,
                "the tools kit's ten-second cooldown was not replaced by the player's 30-second override: " + cooldown);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theChannelPlaceholderReportsTheSelectedChannel() {
        final PlayerMock subject = this.player("ph_channel");
        assertEquals("global", this.placeholder(subject, "channel"),
                "a player who selected no channel should report the shipped global channel");
        this.ess.getChannels().select(subject.getUniqueId(), "trade");
        assertEquals("trade", this.placeholder(subject, "channel"),
                "the channel placeholder did not report the channel the player switched to");
    }

    @Test
    public void theSpawnerPlaceholdersCountConfiguredSpawners() throws Exception {
        final PlayerMock subject = this.player("ph_spawner");
        this.ess.getSpawners().set(this.world.getBlockAt(4, 64, 4).getLocation(), EntityType.ZOMBIE, 200);

        assertTrue(Integer.parseInt(this.placeholder(subject, "spawners_count")) >= 1,
                "the spawner count did not count the configured spawner");
        assertTrue(Integer.parseInt(this.placeholder(subject, "spawners_world")) >= 1,
                "the spawner world count did not count the spawner in the player's world");
    }

    @Test
    public void aSwitchedOffModuleOfTheSecondGroupAnswersNoPlaceholders() throws IOException {
        final PlayerMock subject = this.player("ph_second_off");
        final String[] modules = {"worth", "trade", "jails", "warnings", "bounties", "kits", "channels", "mobstack"};
        final String[] ids = {"worth_multiplier", "trade_trading", "jail_name", "warn_last_reason",
            "bounty_count", "kit_cooldown_tools", "channel", "spawners_count"};
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] shipped = Files.readAllBytes(file.toPath());
        try {
            for (final String module : modules) {
                this.writeModuleEnabled(file, module, false);
            }
            this.ess.reload();
            for (int i = 0; i < modules.length; i++) {
                assertNull(this.placeholder(subject, ids[i]),
                        "module " + modules[i] + " is off but " + ids[i] + " still answered");
            }
        } finally {
            Files.write(file.toPath(), shipped);
            this.ess.reload();
        }
    }

    @Test
    public void theVotingPlaceholdersReportPendingVotesSitesAndTheTopVoter() throws IOException {
        final PlayerMock subject = this.player("ph_voter");
        final OfflinePlayer voter = this.server.getOfflinePlayer("ph_offline_voter");
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] shipped = Files.readAllBytes(file.toPath());
        try {
            final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            config.set("modules.voting.enabled", Boolean.TRUE);
            config.set("voting.listener.token", "secret");
            config.save(file);
            this.ess.reload();
            this.ess.getVoting().handleVote(voter.getName(), "example", "secret");

            assertEquals("1", this.placeholder(voter, "votes_pending"),
                    "the pending votes placeholder did not count the queued reward");
            assertEquals(String.valueOf(this.ess.getVoting().sites().size()),
                    this.placeholder(subject, "votes_sites"),
                    "the vote sites placeholder did not report the configured sites");
            assertEquals(voter.getName(), this.placeholder(subject, "votes_top"),
                    "the top voter placeholder did not name the only voter");
            assertEquals("1", this.placeholder(subject, "votes_top_total"),
                    "the top voter total placeholder did not report the vote count");
        } finally {
            this.ess.getVoting().reset(voter.getUniqueId());
            Files.write(file.toPath(), shipped);
            this.ess.reload();
        }
    }

    @Test
    public void theTaxingPlaceholdersReportTheScheduleAndTheLastRun() throws Exception {
        final PlayerMock subject = this.player("ph_taxing");
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] shipped = Files.readAllBytes(file.toPath());
        try {
            final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            config.set("taxing.tax.percent", Double.valueOf(10.0D));
            config.set("taxing.payout.amount", Double.valueOf(5.0D));
            config.save(file);
            this.ess.reload();
            this.ess.getUser(subject).setMoney(BigDecimal.valueOf(1000.0D));
            final Taxing.Run run = this.ess.getTaxing().runNow();

            assertEquals(String.valueOf(this.ess.getTaxing().intervalSeconds()),
                    this.placeholder(subject, "taxing_interval"),
                    "the taxing interval placeholder did not report the configured interval");
            assertEquals("10", this.placeholder(subject, "taxing_percent"),
                    "the taxing percent placeholder did not report the configured percent");
            assertEquals("5", this.placeholder(subject, "taxing_payout"),
                    "the taxing payout placeholder did not report the configured payout");
            assertEquals(String.valueOf(run.taxedPlayers()), this.placeholder(subject, "taxing_last_taxed"),
                    "the last-taxed placeholder did not report the players the last run taxed");
            assertEquals(run.taxTotal().stripTrailingZeros().toPlainString(),
                    this.placeholder(subject, "taxing_last_tax_total"),
                    "the last tax total placeholder did not report the amount collected");
            assertEquals(String.valueOf(run.paidPlayers()), this.placeholder(subject, "taxing_last_paid"),
                    "the last-paid placeholder did not report the players the last run paid");
            assertEquals(run.payoutTotal().stripTrailingZeros().toPlainString(),
                    this.placeholder(subject, "taxing_last_payout_total"),
                    "the last payout total placeholder did not report the amount paid out");
            final String nextRun = this.placeholder(subject, "taxing_next_run");
            assertTrue(nextRun != null && Long.parseLong(nextRun) > 0L,
                    "the next-run placeholder should report a positive number of seconds, saw " + nextRun);
        } finally {
            Files.write(file.toPath(), shipped);
            this.ess.reload();
        }
    }

    @Test
    public void theStatusApiPlaceholdersReportTheListenerStateAndPort() {
        final PlayerMock subject = this.player("ph_status");
        final int bound = this.ess.getStatusApi().getBoundPort();
        final int expectedPort = bound > 0 ? bound : this.ess.getStatusApi().getPort();

        assertEquals(this.ess.getStatusApi().isRunning() ? "true" : "false",
                this.placeholder(subject, "statusapi_running"),
                "the statusapi running placeholder did not report the listener state");
        assertEquals(String.valueOf(expectedPort), this.placeholder(subject, "statusapi_port"),
                "the statusapi port placeholder did not report the listening port");
    }

    @Test
    public void theTicketPlaceholdersReportOwnWaitingTicketsAndCooldown() {
        final PlayerMock subject = this.player("ph_ticket");
        assertEquals("0", this.placeholder(subject, "tickets_mine"),
                "a player with no tickets should read zero own waiting tickets");

        this.ess.getTickets().submit(subject.getUniqueId(), subject.getName(), "please help");
        assertEquals("1", this.placeholder(subject, "tickets_mine"),
                "the ticket count did not count the ticket the player filed");
        final String cooldown = this.placeholder(subject, "tickets_cooldown");
        assertTrue(cooldown != null && Long.parseLong(cooldown) > 0L,
                "a player on ticket cooldown should see a positive number of seconds, saw " + cooldown);
    }

    @Test
    public void aSwitchedOffNewModuleAnswersNoPlaceholders() throws IOException {
        final PlayerMock subject = this.player("ph_new_off");
        final String[] modules = {"voting", "taxing", "statusapi", "tickets"};
        final String[] ids = {"votes_pending", "taxing_interval", "statusapi_running", "tickets_mine"};
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] shipped = Files.readAllBytes(file.toPath());
        try {
            for (final String module : modules) {
                this.writeModuleEnabled(file, module, false);
            }
            this.ess.reload();
            for (int i = 0; i < modules.length; i++) {
                assertNull(this.placeholder(subject, ids[i]),
                        "module " + modules[i] + " is off but " + ids[i] + " still answered");
            }
        } finally {
            Files.write(file.toPath(), shipped);
            this.ess.reload();
        }
    }

    @Test
    public void theNewestModulesExposeACompletePlaceholderSet() {
        final PlayerMock subject = this.player("ph_coverage");
        this.ess.getSpawners().place(this.world.getBlockAt(6, 64, 6).getLocation(), EntityType.ZOMBIE, 200,
                subject.getUniqueId().toString(), 3, 0);
        final CrateDefinition crate = this.ess.getCrates().all().values().iterator().next();
        subject.getInventory().addItem(CrateKey.create(this.ess, crate));
        this.ess.getMarket().create(subject.getUniqueId(), subject.getName(),
                new ItemStack(Material.DIAMOND), BigDecimal.valueOf(15), System.currentTimeMillis());
        this.ess.getAuctionHouse().create(subject.getUniqueId(), subject.getName(),
                new ItemStack(Material.DIAMOND), BigDecimal.valueOf(20), System.currentTimeMillis());
        final Block chest = this.world.getBlockAt(12, 64, 12);
        chest.setType(Material.CHEST);
        this.ess.getChestShops().create(subject.getUniqueId(), subject.getName(), chest,
                new ItemStack(Material.STONE), BigDecimal.valueOf(4));

        final Map<String, List<String>> required = new LinkedHashMap<>();
        required.put("mobstack", Arrays.asList("spawners_count", "spawners_world", "spawners_owned",
                "spawners_stack"));
        required.put("npcs", Arrays.asList("npcs_visible", "npcs_count"));
        required.put("crates", Arrays.asList("crate_count", "crate_list", "crate_keys_" + crate.getId(),
                "crate_key_total"));
        required.put("quests", Arrays.asList("quests_completed", "quests_total", "quests_progress_mine-stone",
                "achievements_completed", "achievements_total", "achievements_first-steps",
                "achievements_progress_first-steps"));
        required.put("market", Arrays.asList("market_listings", "market_lots", "market_cooldown", "market_total",
                "market_value"));
        required.put("auction-house", Arrays.asList("auction_lots", "auction_claims", "auction_total",
                "auction_max_lots", "auction_expiring", "auction_value"));
        required.put("chest-shops", Arrays.asList("chestshop_count", "chestshop_total", "chestshop_value"));

        final List<String> unanswered = new ArrayList<>();
        for (final Map.Entry<String, List<String>> entry : required.entrySet()) {
            for (final String identifier : entry.getValue()) {
                if (this.placeholder(subject, identifier) == null) {
                    unanswered.add(entry.getKey() + ":" + identifier);
                }
            }
        }
        assertTrue(unanswered.isEmpty(),
                "these module placeholders are not registered: " + unanswered);
    }

    @Test
    public void theNewestModulePlaceholdersReportTheValuesTheyName() {
        final PlayerMock subject = this.player("ph_coverage_values");
        this.ess.getSpawners().place(this.world.getBlockAt(7, 64, 7).getLocation(), EntityType.ZOMBIE, 200,
                subject.getUniqueId().toString(), 3, 0);
        final CrateDefinition crate = this.ess.getCrates().all().values().iterator().next();
        subject.getInventory().addItem(CrateKey.create(this.ess, crate));
        this.ess.getMarket().create(subject.getUniqueId(), subject.getName(),
                new ItemStack(Material.DIAMOND), BigDecimal.valueOf(15), System.currentTimeMillis());
        this.ess.getAuctionHouse().create(subject.getUniqueId(), subject.getName(),
                new ItemStack(Material.DIAMOND), BigDecimal.valueOf(20), System.currentTimeMillis());
        final Block chest = this.world.getBlockAt(13, 64, 13);
        chest.setType(Material.CHEST);
        this.ess.getChestShops().create(subject.getUniqueId(), subject.getName(), chest,
                new ItemStack(Material.STONE), BigDecimal.valueOf(4));

        assertEquals("1", this.placeholder(subject, "spawners_owned"),
                "the spawner ownership placeholder did not count the spawner the player placed");
        assertEquals("3", this.placeholder(subject, "spawners_stack"),
                "the spawner stack placeholder did not sum the three spawners in the owned stack");
        assertEquals("1", this.placeholder(subject, "crate_key_total"),
                "the crate key total did not count the key the player holds");
        assertEquals("0", this.placeholder(subject, "achievements_progress_first-steps"),
                "a player who has not broken a block should have no achievement progress");
        this.ess.getQuests().handleBreak(subject, Material.STONE);
        assertEquals("1", this.placeholder(subject, "achievements_progress_first-steps"),
                "the achievement progress placeholder did not report the broken stone block");
        assertEquals(String.valueOf(this.ess.getMarket().all().size()), this.placeholder(subject, "market_total"),
                "the market total did not count every listing");
        assertEquals("15", this.placeholder(subject, "market_value"),
                "the market value did not sum the asking price of the player's own listing");
        assertEquals("20", this.placeholder(subject, "auction_value"),
                "the auction value did not sum the asking price of the player's own lot");
        assertEquals("4", this.placeholder(subject, "chestshop_value"),
                "the chest shop value did not sum the price of the player's own shop");
    }

    @Test
    public void theNewestModulePlaceholdersRespectTheirModuleSwitches() throws IOException {
        final PlayerMock subject = this.player("ph_coverage_off");
        this.ess.getSpawners().place(this.world.getBlockAt(8, 64, 8).getLocation(), EntityType.ZOMBIE, 200,
                subject.getUniqueId().toString(), 2, 0);
        this.ess.getMarket().create(subject.getUniqueId(), subject.getName(),
                new ItemStack(Material.DIAMOND), BigDecimal.valueOf(5), System.currentTimeMillis());
        final Block chest = this.world.getBlockAt(14, 64, 14);
        chest.setType(Material.CHEST);
        this.ess.getChestShops().create(subject.getUniqueId(), subject.getName(), chest,
                new ItemStack(Material.STONE), BigDecimal.valueOf(2));

        final String[] modules = {"mobstack", "crates", "quests", "market", "auction-house", "chest-shops"};
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] shipped = Files.readAllBytes(file.toPath());
        try {
            for (final String module : modules) {
                this.writeModuleEnabled(file, module, false);
            }
            this.ess.reload();
            assertNull(this.placeholder(subject, "spawners_owned"),
                    "a disabled mobstack module still answered spawners_owned");
            assertNull(this.placeholder(subject, "spawners_stack"),
                    "a disabled mobstack module still answered spawners_stack");
            assertNull(this.placeholder(subject, "achievements_progress_first-steps"),
                    "a disabled quests module still answered the achievement progress");
            assertNull(this.placeholder(subject, "auction_value"),
                    "a disabled auction-house module still answered auction_value");
            assertNull(this.placeholder(subject, "chestshop_value"),
                    "a disabled chest-shops module still answered chestshop_value");
            assertEquals("0", this.placeholder(subject, "crate_key_total"),
                    "a disabled crates module did not answer zero crate keys");
            assertEquals("0", this.placeholder(subject, "market_total"),
                    "a disabled market module did not answer zero listings");
            assertEquals("0", this.placeholder(subject, "market_value"),
                    "a disabled market module did not answer zero value");
        } finally {
            Files.write(file.toPath(), shipped);
            this.ess.reload();
        }
    }

    private String placeholder(final OfflinePlayer player, final String identifier) {
        return PlaceholderSupport.resolve(this.ess, player, identifier);
    }

    private PlayerMock player(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(this.world.getSpawnLocation());
        return player;
    }

    private void writeModuleEnabled(final File file, final String id, final boolean enabled) throws IOException {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", Boolean.valueOf(enabled));
        config.save(file);
    }
}
