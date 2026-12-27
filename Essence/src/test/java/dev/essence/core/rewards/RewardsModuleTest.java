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
package dev.essence.core.rewards;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.gui.MenuHolder;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.placeholders.PlaceholderSupport;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.InventoryView;
import org.bukkit.permissions.PermissionAttachment;
import org.mockito.Mockito;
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
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the rewards module: {@code /daily} pays once per cooldown and grows with the consecutive days claimed;
 * {@code /votes} shows a vote count and {@code /votes give <player>} credits one vote and pays for it; a record is
 * written to {@code rewards.yml}; {@code essence.votes.others} gates another player's count; and the
 * {@code modules.rewards.enabled} switch refuses the commands and pays nothing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RewardsModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();
    private final List<Listener> failListeners = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
        stubMetrics();
    }

    /** A TESTING load skips the metrics wrapper, and every menu open counts through it. */
    private void stubMetrics() {
        final MetricsWrapper metrics = Mockito.mock(MetricsWrapper.class);
        Mockito.when(metrics.getRegistry()).thenReturn(new MetricsRegistry());
        try {
            final Field field = Essence.class.getDeclaredField("metrics");
            field.setAccessible(true);
            field.set(this.ess, metrics);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its metrics wrapper in a metrics field", ex);
        }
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
        for (final Listener listener : this.failListeners) {
            HandlerList.unregisterAll(listener);
        }
        this.failListeners.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        try {
            Files.deleteIfExists(rewardsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear rewards.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void dailyPaysOnceAndRecordsTheStreak() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_daily");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        grant(player, "essence.daily");

        Essence.TESTING = false;
        try {
            send(player, "daily");
            final String said = plain(drain(player));
            assertTrue(user.getMoney().compareTo(new BigDecimal("100")) == 0,
                    "the first daily claim paid " + user.getMoney() + " instead of the configured 100");
            assertTrue(said.contains("day 1"), "the claim reply did not name the first day: [" + said + "]");
            final String file = readRewardsFile();
            assertTrue(file.contains("streak: 1"), "the streak was not written to rewards.yml: [" + file + "]");
            assertTrue(file.contains("last-daily"), "the claim time was not written to rewards.yml: [" + file + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSecondDailyClaimInsideTheCooldownPaysNothing() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_cooldown");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        grant(player, "essence.daily");

        Essence.TESTING = false;
        try {
            send(player, "daily");
            drain(player);
            final BigDecimal afterFirst = user.getMoney();
            assertTrue(afterFirst.compareTo(new BigDecimal("100")) == 0,
                    "the first claim did not pay 100, so the cooldown has nothing to protect: " + afterFirst);

            send(player, "daily");
            final String said = plain(drain(player));
            assertTrue(said.contains("available in"),
                    "a second claim inside the cooldown was not refused with the time left: [" + said + "]");
            assertEquals(afterFirst, user.getMoney(),
                    "a refused second claim still moved the balance from " + afterFirst + " to " + user.getMoney());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aConsecutiveClaimGrowsTheStreak() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_streak");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        final long yesterday = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(25L);
        writeRewardsFile("players:\n"
                + "  " + player.getUniqueId() + ":\n"
                + "    name: reward_streak\n"
                + "    last-daily: " + yesterday + "\n"
                + "    streak: 3\n"
                + "    votes: 0\n");
        this.ess.reload();
        grant(player, "essence.daily");

        Essence.TESTING = false;
        try {
            send(player, "daily");
            final String said = plain(drain(player));
            assertTrue(said.contains("day 4"),
                    "a claim 25 hours after a streak of 3 did not count as day 4: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("400")) == 0,
                    "day 4 of the streak paid " + user.getMoney() + " instead of 400 (4 x 100)");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theVoteHookCreditsTheVoteAndItsMoney() throws Exception {
        final PlayerMock voter = this.server.addPlayer("reward_voter");
        final PlayerMock staff = this.server.addPlayer("reward_staff");
        final User voterUser = this.ess.getUser(voter);
        voterUser.setMoney(BigDecimal.ZERO);
        this.ess.getUser(staff);
        grant(staff, "essence.votes", "essence.votes.give");

        Essence.TESTING = false;
        try {
            send(staff, "votes give reward_voter");
            final String said = plain(drain(staff));
            assertTrue(voterUser.getMoney().compareTo(new BigDecimal("100")) == 0,
                    "the vote reward paid " + voterUser.getMoney() + " instead of the configured 100: [" + said + "]");
            assertTrue(readRewardsFile().contains("votes: 1"),
                    "the vote was not written to rewards.yml");

            grant(voter, "essence.votes");
            send(voter, "votes");
            final String count = plain(drain(voter));
            assertTrue(count.contains("1"),
                    "/votes did not show the credited vote count: [" + count + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anotherPlayersVotesNeedTheOthersNode() {
        final PlayerMock viewer = this.server.addPlayer("reward_viewer");
        final PlayerMock owner = this.server.addPlayer("reward_owner");
        this.ess.getUser(viewer);
        this.ess.getUser(owner);
        writeRewardsFile("players:\n"
                + "  " + owner.getUniqueId() + ":\n"
                + "    name: reward_owner\n"
                + "    last-daily: 0\n"
                + "    streak: 0\n"
                + "    votes: 9\n");
        this.ess.reload();
        grant(viewer, "essence.votes");

        Essence.TESTING = false;
        try {
            send(viewer, "votes reward_owner");
            final String denied = plain(drain(viewer));
            assertTrue(denied.contains("essence.votes.others"),
                    "without essence.votes.others the refusal must name the node: [" + denied + "]");
            assertFalse(denied.contains("9"),
                    "the refusal printed the other player's vote count: [" + denied + "]");

            grant(viewer, "essence.votes.others");
            send(viewer, "votes reward_owner");
            final String allowed = plain(drain(viewer));
            assertTrue(allowed.contains("9"),
                    "with essence.votes.others the vote count was not shown: [" + allowed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandsAndPaysNothing() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_off");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        grant(player, "essence.daily", "essence.votes");
        writeModuleEnabled("rewards", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(player, "daily");
            final String refusal = plain(drain(player));
            assertTrue(refusal.contains("disabled"),
                    "with the rewards module off /daily was not refused as disabled: [" + refusal + "]");
            assertEquals(BigDecimal.ZERO, user.getMoney(),
                    "with the rewards module off /daily still paid " + user.getMoney());
            assertFalse(rewardsFile().exists(), "with the rewards module off /daily still wrote rewards.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aDailyPayoutFailureRestoresTheStreakBeforeTheClaim() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_fail_daily");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        final long yesterday = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(25L);
        writeRewardsFile("players:\n"
                + "  " + player.getUniqueId() + ":\n"
                + "    name: reward_fail_daily\n"
                + "    last-daily: " + yesterday + "\n"
                + "    streak: 3\n"
                + "    votes: 0\n");
        this.ess.reload();
        grant(player, "essence.daily");
        failBalanceWritesFor(player);

        Essence.TESTING = false;
        try {
            send(player, "daily");
            final String said = plain(drain(player));
            assertTrue(said.contains("could not be paid"),
                    "a failed payout did not tell the player the claim was not paid: [" + said + "]");
            final String file = readRewardsFile();
            assertTrue(file.contains("streak: 3"),
                    "the failed payout left the streak at day 4 instead of the 3 it had: [" + file + "]");
            assertTrue(file.contains("last-daily: " + yesterday),
                    "the failed payout moved the stored claim time: [" + file + "]");
            assertEquals(BigDecimal.ZERO, user.getMoney(), "the failed payout still moved the balance");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aVoteRewardPayoutFailureDoesNotCountTheVote() throws Exception {
        final PlayerMock target = this.server.addPlayer("reward_fail_vote");
        final PlayerMock staff = this.server.addPlayer("reward_fail_staff");
        final User targetUser = this.ess.getUser(target);
        targetUser.setMoney(BigDecimal.ZERO);
        this.ess.getUser(staff);
        grant(staff, "essence.votes", "essence.votes.give");
        failBalanceWritesFor(target);

        Essence.TESTING = false;
        try {
            send(staff, "votes give reward_fail_vote");
            final String said = plain(drain(staff));
            assertTrue(said.contains("could not be paid"),
                    "a failed vote payout did not tell the sender the vote was not paid: [" + said + "]");
            assertFalse(rewardsFile().exists() && readRewardsFile().contains("votes: 1"),
                    "a vote whose reward could not be paid was still counted in rewards.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theConsoleCannotClaimADailyReward() {
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(this.server.getConsoleSender(), "daily");
            final String said = plain(this.server.getConsoleSender().nextMessage());
            assertTrue(said.contains("Console"),
                    "the console was not told the command is player-only: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void failBalanceWritesFor(final PlayerMock player) {
        final Listener failing = new Listener() {
            @EventHandler
            public void onBalance(final UserBalanceUpdateEvent event) {
                if (event.getPlayer() != null && event.getPlayer().getUniqueId().equals(player.getUniqueId())) {
                    throw new IllegalStateException("the balance write failed");
                }
            }
        };
        this.server.getPluginManager().registerEvents(failing, this.ess);
        this.failListeners.add(failing);
    }

    @Test
    public void theStreakVotesAndReadinessAreReadableAsPlaceholders() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_place");
        final PlayerMock staff = this.server.addPlayer("reward_place_staff");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        this.ess.getUser(staff);
        grant(player, "essence.daily");
        grant(staff, "essence.votes", "essence.votes.give");
        Essence.TESTING = false;
        try {
            assertEquals("false", placeholder(player, "daily_ready"),
                    "a player who has never claimed was not offered their daily reward");
            send(player, "daily");
            drain(player);
            assertEquals("1", placeholder(player, "daily_streak"),
                    "%essence_daily_streak% did not read the streak the claim wrote");
            assertEquals("false", placeholder(player, "daily_ready"),
                    "%essence_daily_ready% still offered a claim inside the cooldown");

            send(staff, "votes give reward_place");
            drain(staff);
            assertEquals("1", placeholder(player, "votes"),
                    "%essence_votes% did not read the credited vote");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theVoteLeaderboardRanksByVotes() {
        final PlayerMock first = this.server.addPlayer("reward_top_first");
        final PlayerMock second = this.server.addPlayer("reward_top_second");
        final PlayerMock viewer = this.server.addPlayer("reward_top_viewer");
        this.ess.getUser(first);
        this.ess.getUser(second);
        this.ess.getUser(viewer);
        grant(viewer, "essence.votes");
        writeRewardsFile("players:\n"
                + "  " + first.getUniqueId() + ":\n"
                + "    name: reward_top_first\n"
                + "    last-daily: 0\n"
                + "    streak: 0\n"
                + "    votes: 4\n"
                + "  " + second.getUniqueId() + ":\n"
                + "    name: reward_top_second\n"
                + "    last-daily: 0\n"
                + "    streak: 0\n"
                + "    votes: 7\n");
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(viewer, "votes top");
            final String top = plain(drain(viewer));
            assertTrue(top.contains("reward_top_second"), "the leaderboard never named the top voter: [" + top + "]");
            assertTrue(top.indexOf("reward_top_second") < top.indexOf("reward_top_first"),
                    "/votes top did not rank 7 votes above 4: [" + top + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aMultiplierPermissionScalesTheDailyAndVotePayouts() throws Exception {
        final PlayerMock player = this.server.addPlayer("reward_multiplier");
        final PlayerMock staff = this.server.addPlayer("reward_multiplier_staff");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        this.ess.getUser(staff);
        grant(player, "essence.daily", "essence.rewards.multiplier.vip");
        grant(staff, "essence.votes", "essence.votes.give");
        writeMultiplier("vip", 2);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(player, "daily");
            drain(player);
            assertTrue(user.getMoney().compareTo(new BigDecimal("200")) == 0,
                    "a vip multiplier of 2 paid " + user.getMoney() + " for the 100 daily instead of 200");

            send(staff, "votes give reward_multiplier");
            drain(staff);
            assertTrue(user.getMoney().compareTo(new BigDecimal("400")) == 0,
                    "a vip multiplier of 2 paid a vote reward that left the balance at " + user.getMoney()
                            + " instead of 400");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theRewardsScreenEditsASettingThroughTheConfigEditor() throws Exception {
        final PlayerMock admin = this.server.addPlayer("reward_admin");
        this.ess.getUser(admin);
        grant(admin, "essence.essence", "essence.gui.use", "essence.reload", "essence.config.config.yml");

        Essence.TESTING = false;
        try {
            this.ess.getMenus().open(admin, MenuHolder.Type.MAIN, 0);
            this.clickEntry(admin, "rewards");
            final MenuHolder page = this.holder(admin);
            assertTrue(page.getEntries().contains("rewards.daily.money-per-day"),
                    "the rewards screen does not offer the daily payout: " + page.getEntries());

            final int index = page.getEntries().indexOf("rewards.daily.money-per-day");
            this.ess.getMenus().handleClick(admin, page, index % MenuHolder.PAGE_SIZE, ClickType.LEFT);
            assertTrue(this.ess.getMenus().handleChat(admin, "250"),
                    "clicking the daily payout did not leave a prompt to answer");
            this.server.getScheduler().performTicks(5L);

            assertEquals(250, YamlConfiguration.loadConfiguration(this.configFile())
                            .getInt("rewards.daily.money-per-day"),
                    "the value answered on the rewards screen did not reach config.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    /** Reads one %essence_*% reward placeholder, which the expansion resolves through this seam. */
    private String placeholder(final PlayerMock player, final String identifier) {
        return PlaceholderSupport.reward(this.ess, player, identifier);
    }

    private void writeMultiplier(final String name, final int value) {
        final File file = this.configFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("rewards.multipliers." + name, Integer.valueOf(value));
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }

    private void clickEntry(final PlayerMock player, final String entry) {
        final MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        this.ess.getMenus().handleClick(player, holder, index % MenuHolder.PAGE_SIZE, ClickType.LEFT);
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertTrue(view != null && view.getTopInventory() != null
                        && view.getTopInventory().getHolder() instanceof MenuHolder,
                "expected an Essence menu for " + player.getName());
        return (MenuHolder) view.getTopInventory().getHolder();
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return said.toString();
    }

    private File rewardsFile() {
        return new File(this.ess.getDataFolder(), "rewards.yml");
    }

    private void writeRewardsFile(final String yaml) {
        try {
            Files.write(rewardsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write rewards.yml for the case", ex);
        }
    }

    private String readRewardsFile() {
        try {
            return new String(Files.readAllBytes(rewardsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("rewards.yml was never written", ex);
        }
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void writeModuleEnabled(final String id, final boolean enabled) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
