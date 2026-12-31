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
package dev.essence.core.quests;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.gui.MenuHolder;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.InventoryView;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the quests and achievements module: a break-block, kill-mob or reach-place objective counts in
 * {@code quest-data.yml}, completes its quest once and pays the reward; an achievement unlocks once, pays its reward
 * and announces itself only to players holding {@code essence.quests.notify}; {@code /quests} opens the progress GUI
 * and {@code /quests <player>} needs {@code essence.quests.others}; {@code /achievements} shows what is unlocked;
 * an unpayable reward leaves the quest at its previous progress; and {@code modules.quests.enabled} refuses both the
 * progress and the commands.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class QuestsModuleTest {

    private static final String DEFINITIONS = "quests:\n"
            + "  mine-stone:\n"
            + "    name: Stone Miner\n"
            + "    objective: break-block\n"
            + "    material: STONE\n"
            + "    amount: 3\n"
            + "    reward:\n"
            + "      money: 150\n"
            + "  slay-zombie:\n"
            + "    name: Zombie Hunter\n"
            + "    objective: kill-mob\n"
            + "    mob: ZOMBIE\n"
            + "    amount: 2\n"
            + "    reward:\n"
            + "      money: 200\n"
            + "  visit-spawn:\n"
            + "    name: Homeward\n"
            + "    objective: reach-place\n"
            + "    world: questsworld\n"
            + "    x: 10\n"
            + "    y: 64\n"
            + "    z: 10\n"
            + "    radius: 3\n"
            + "    reward:\n"
            + "      money: 50\n"
            + "achievements:\n"
            + "  first-steps:\n"
            + "    name: First Steps\n"
            + "    objective: break-block\n"
            + "    material: DIRT\n"
            + "    amount: 1\n"
            + "    reward:\n"
            + "      money: 25\n"
            + "  builder:\n"
            + "    name: Builder\n"
            + "    objective: break-block\n"
            + "    material: DIRT\n"
            + "    amount: 5\n"
            + "    reward:\n"
            + "      money: 0\n";

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();
    private final List<Listener> failListeners = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("questsworld");
        this.shippedConfig = readConfigFile();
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
        restoreConfigFile();
        try {
            Files.deleteIfExists(questDataFile().toPath());
            Files.deleteIfExists(questsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear the quest files for the next case", ex);
        }
        this.ess.reload();
    }

    @Test
    public void breakingBlocksAdvancesAndCompletesAQuest() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_miner");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        this.ess.getUser(this.server.addPlayer("quest_miner_watcher"));
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(player, "STONE", 0);
            final String partial = readQuestDataFile();
            assertFalse(partial.contains("completed"),
                    "one block of three was recorded as completing the quest: [" + partial + "]");
            assertEquals(BigDecimal.ZERO, user.getMoney(),
                    "one block of three already paid the completion reward");
            breakBlock(player, "STONE", 1);
            breakBlock(player, "STONE", 2);
            final String said = plain(drain(player));
            assertTrue(said.contains("Stone Miner") && said.contains("150"),
                    "completing the stone quest did not name it and its reward: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("150")) == 0,
                    "the completed quest paid " + user.getMoney() + " instead of the configured 150");
            final String file = readQuestDataFile();
            assertTrue(file.contains("mine-stone") && file.contains("completed"),
                    "the completed quest was not recorded as completed in quest-data.yml: [" + file + "]");

            breakBlock(player, "STONE", 3);
            assertTrue(user.getMoney().compareTo(new BigDecimal("150")) == 0,
                    "a completed quest paid a second time: balance " + user.getMoney());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void killingMobsAdvancesAndCompletesAQuest() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_hunter");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            killZombie(player, 0);
            killZombie(player, 1);
            final String said = plain(drain(player));
            assertTrue(said.contains("Zombie Hunter") && said.contains("200"),
                    "killing two zombies did not complete the mob quest: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("200")) == 0,
                    "the completed mob quest paid " + user.getMoney() + " instead of 200");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void reachingAPlaceCompletesAQuest() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_walker");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            final Location from = new Location(this.world, 0.5, 64.0, 0.5);
            final Location to = new Location(this.world, 10.5, 64.0, 10.5);
            this.server.getPluginManager().callEvent(new PlayerMoveEvent(player, from, to));
            final String said = plain(drain(player));
            assertTrue(said.contains("Homeward") && said.contains("50"),
                    "reaching the quest place did not complete the reach-place quest: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("50")) == 0,
                    "the completed reach-place quest paid " + user.getMoney() + " instead of 50");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void achievementsUnlockOnceAndAnnounceOnlyToHoldersOfTheNotifyNode() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_achiever");
        final PlayerMock watcher = this.server.addPlayer("quest_achievement_watcher");
        final PlayerMock bystander = this.server.addPlayer("quest_achievement_bystander");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        this.ess.getUser(watcher);
        this.ess.getUser(bystander);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");
        grant(watcher, "essence.quests.notify");
        final PermissionAttachment denied = bystander.addAttachment(this.ess, "essence.quests.notify", false);
        this.attachments.add(denied);

        Essence.TESTING = false;
        try {
            breakBlock(player, "DIRT", 0);
            final String own = plain(drain(player));
            assertTrue(own.contains("First Steps"),
                    "breaking dirt did not unlock the first-steps achievement: [" + own + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("25")) == 0,
                    "the unlocked achievement paid " + user.getMoney() + " instead of 25");
            final String watcherSaid = plain(drain(watcher));
            assertTrue(watcherSaid.contains("First Steps"),
                    "a player holding essence.quests.notify was not told of the unlocked achievement: ["
                            + watcherSaid + "]");
            final String bystanderSaid = plain(drain(bystander));
            assertFalse(bystanderSaid.contains("First Steps"),
                    "a player without essence.quests.notify was told of the achievement: [" + bystanderSaid + "]");

            breakBlock(player, "DIRT", 1);
            final String again = plain(drain(watcher));
            assertFalse(again.contains("First Steps"),
                    "the same achievement was announced a second time: [" + again + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("25")) == 0,
                    "the achievement paid a second time: balance " + user.getMoney());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theQuestsCommandOpensTheProgressGui() {
        final PlayerMock player = this.server.addPlayer("quest_viewer");
        this.ess.getUser(player);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            send(player, "quests");
            final InventoryView view = player.getOpenInventory();
            assertTrue(view != null && view.getTopInventory().getHolder() instanceof MenuHolder,
                    "the /quests command did not open a menu: [" + plain(drain(player)) + "]");
            final MenuHolder holder = (MenuHolder) view.getTopInventory().getHolder();
            assertEquals("QUESTS", holder.getType().name(),
                    "the /quests command opened " + holder.getType() + " instead of the quests progress screen");
            assertTrue(holder.getEntries().contains("mine-stone"),
                    "the quests progress screen does not list the mine-stone quest: " + holder.getEntries());
            assertTrue(holder.getEntries().contains("first-steps"),
                    "the quests progress screen does not list the first-steps achievement: " + holder.getEntries());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void questsForAnotherPlayerNeedTheOthersNode() {
        final PlayerMock viewer = this.server.addPlayer("quest_other_viewer");
        final PlayerMock owner = this.server.addPlayer("quest_owner");
        this.ess.getUser(viewer);
        this.ess.getUser(owner);
        writeQuestsFile(DEFINITIONS);
        writeProgressFile("players:\n"
                + "  " + owner.getUniqueId() + ":\n"
                + "    name: quest_owner\n"
                + "    progress:\n"
                + "      mine-stone: 2\n");
        grant(viewer, "essence.quests");

        Essence.TESTING = false;
        try {
            send(viewer, "quests quest_owner");
            final String denied = plain(drain(viewer));
            assertTrue(denied.contains("essence.quests.others"),
                    "without essence.quests.others the refusal must name the node: [" + denied + "]");
            assertFalse(denied.contains("Stone Miner"),
                    "the refusal printed another player's quest names: [" + denied + "]");

            grant(viewer, "essence.quests.others");
            send(viewer, "quests quest_owner");
            final String allowed = plain(drain(viewer));
            assertTrue(allowed.contains("Stone Miner") && allowed.contains("2"),
                    "with essence.quests.others the other player's quest progress was not shown: [" + allowed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theAchievementsCommandShowsWhatIsUnlocked() {
        final PlayerMock player = this.server.addPlayer("quest_achievement_list");
        this.ess.getUser(player);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.achievements", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(player, "DIRT", 0);
            drain(player);
            send(player, "achievements");
            final String shown = plain(drain(player));
            assertTrue(shown.contains("First Steps") && shown.contains("unlocked"),
                    "/achievements did not show the unlocked achievement: [" + shown + "]");
            assertTrue(shown.contains("Builder") && shown.contains("locked"),
                    "/achievements did not show the still locked achievement: [" + shown + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theConsoleListsEveryQuest() {
        writeQuestsFile(DEFINITIONS);

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(this.server.getConsoleSender(), "quests");
            final StringBuilder said = new StringBuilder();
            String next = this.server.getConsoleSender().nextMessage();
            while (next != null) {
                said.append(next).append('\n');
                next = this.server.getConsoleSender().nextMessage();
            }
            assertTrue(said.toString().contains("Stone Miner") && said.toString().contains("Zombie Hunter"),
                    "the console /quests output did not name the configured quests: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void progressSurvivesAReload() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_reloaded");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        writeQuestsFile(DEFINITIONS);
        writeProgressFile("players:\n"
                + "  " + player.getUniqueId() + ":\n"
                + "    name: quest_reloaded\n"
                + "    progress:\n"
                + "      mine-stone: 2\n");
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(player, "STONE", 0);
            final String said = plain(drain(player));
            assertTrue(said.contains("Stone Miner"),
                    "a reloaded progress of 2 did not complete on the third block: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("150")) == 0,
                    "the reloaded quest completion paid " + user.getMoney() + " instead of 150");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anUnpayableRewardLeavesTheQuestAtItsPreviousProgress() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_refused");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        writeQuestsFile(DEFINITIONS);
        writeProgressFile("players:\n"
                + "  " + player.getUniqueId() + ":\n"
                + "    name: quest_refused\n"
                + "    progress:\n"
                + "      mine-stone: 2\n");
        grant(player, "essence.quests", "essence.build");
        failBalanceWritesFor(player);

        Essence.TESTING = false;
        try {
            breakBlock(player, "STONE", 0);
            final String said = plain(drain(player));
            assertTrue(said.contains("could not be paid"),
                    "a failed reward did not tell the player the quest was not paid: [" + said + "]");
            final String file = readQuestDataFile();
            assertTrue(file.contains("mine-stone: 2"),
                    "a quest whose reward could not be paid was left complete instead of at progress 2: [" + file + "]");
            assertEquals(BigDecimal.ZERO, user.getMoney(), "the failed reward still moved the balance");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchStopsProgressAndRefusesTheCommands() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_off");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.ZERO);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.achievements", "essence.build");
        writeModuleEnabled("quests", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            breakBlock(player, "STONE", 0);
            send(player, "quests");
            final String refusal = plain(drain(player));
            assertTrue(refusal.contains("disabled"),
                    "with the quests module off /quests was not refused as disabled: [" + refusal + "]");
            assertFalse(questDataFile().exists(),
                    "a block broken while the quests module was off still wrote quest-data.yml");
            send(player, "achievements");
            final String achievementsRefusal = plain(drain(player));
            assertTrue(achievementsRefusal.contains("disabled"),
                    "with the quests module off /achievements was not refused as disabled: ["
                            + achievementsRefusal + "]");

            writeModuleEnabled("quests", true);
            this.ess.reload();
            breakBlock(player, "STONE", 1);
            assertTrue(questDataFile().exists() && readQuestDataFile().contains(player.getUniqueId().toString()),
                    "a block broken after the quests module was switched back on was not recorded");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void placeholdersReportQuestAndAchievementProgress() {
        final PlayerMock player = this.server.addPlayer("quest_placeholder");
        this.ess.getUser(player);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(player, "STONE", 0);
            drain(player);
            final Quests quests = this.ess.getQuests();
            assertEquals("1", quests.placeholder(player.getUniqueId(), "quests_progress_mine-stone"),
                    "the per-quest progress placeholder did not report one block of three");
            assertEquals("3", quests.placeholder(player.getUniqueId(), "quests_total"),
                    "the quests_total placeholder did not report the three configured quests");
            assertEquals("0", quests.placeholder(player.getUniqueId(), "quests_completed"),
                    "an unfinished quest was counted as completed");
            assertEquals("2", quests.placeholder(player.getUniqueId(), "achievements_total"),
                    "the achievements_total placeholder did not report the two configured achievements");
            assertEquals("false", quests.placeholder(player.getUniqueId(), "achievements_first-steps"),
                    "a locked achievement did not report false");

            breakBlock(player, "STONE", 1);
            breakBlock(player, "STONE", 2);
            drain(player);
            assertEquals("1", quests.placeholder(player.getUniqueId(), "quests_completed"),
                    "a completed quest was not counted by quests_completed");
            assertEquals("3", quests.placeholder(player.getUniqueId(), "quests_progress_mine-stone"),
                    "the per-quest progress placeholder did not report the completed quest's target");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anAchievementIdStartingWithProgressKeepsItsCompletionPlaceholder() {
        final PlayerMock player = this.server.addPlayer("quest_progress_id");
        this.ess.getUser(player);
        writeQuestsFile("quests:\n"
                + "  mine-stone:\n"
                + "    name: Stone Miner\n"
                + "    objective: break-block\n"
                + "    material: STONE\n"
                + "    amount: 3\n"
                + "achievements:\n"
                + "  progress_miner:\n"
                + "    name: Progress Miner\n"
                + "    objective: break-block\n"
                + "    material: DIRT\n"
                + "    amount: 1\n");
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(player, "DIRT", 0);
            drain(player);
            final Quests quests = this.ess.getQuests();
            assertEquals("true", quests.placeholder(player.getUniqueId(), "achievements_progress_miner"),
                    "an achievement named progress_miner lost its completion placeholder to the progress prefix");
            assertEquals("1", quests.placeholder(player.getUniqueId(), "achievements_progress_progress_miner"),
                    "the progress placeholder for the progress_miner achievement did not report its progress");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anAdminCanResetAPlayersProgress() {
        final PlayerMock player = this.server.addPlayer("quest_reset");
        this.ess.getUser(player);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(player, "STONE", 0);
            drain(player);
            assertEquals("1", this.ess.getQuests().placeholder(player.getUniqueId(), "quests_progress_mine-stone"),
                    "the fixture did not record the first block before the reset case");
            this.server.dispatchCommand(this.server.getConsoleSender(), "quests reset quest_reset");
            final String file = readQuestDataFile();
            assertFalse(file.contains(player.getUniqueId().toString()),
                    "the reset left the player's progress in quest-data.yml: [" + file + "]");
            final String told = plain(drain(player));
            assertTrue(told.contains("cleared"),
                    "the player was not told their progress was cleared: [" + told + "]");

            breakBlock(player, "STONE", 1);
            assertEquals("1", this.ess.getQuests().placeholder(player.getUniqueId(), "quests_progress_mine-stone"),
                    "a block broken after the reset did not start the quest again from one");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theConfigCanSwitchAchievementAnnouncementsOff() throws Exception {
        final PlayerMock player = this.server.addPlayer("quest_quiet");
        final PlayerMock watcher = this.server.addPlayer("quest_quiet_watcher");
        this.ess.getUser(player);
        this.ess.getUser(watcher);
        writeQuestsFile(DEFINITIONS);
        grant(player, "essence.quests", "essence.build");
        grant(watcher, "essence.quests.notify");
        writeConfigValue("quests.announce-achievements", Boolean.FALSE);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            breakBlock(player, "DIRT", 0);
            assertTrue(plain(drain(player)).contains("First Steps"),
                    "the achievement did not unlock for the player, so the announcement case proves nothing");
            final String watcherSaid = plain(drain(watcher));
            assertFalse(watcherSaid.contains("First Steps"),
                    "an achievement was announced even though quests.announce-achievements is false: ["
                            + watcherSaid + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void writeConfigValue(final String path, final Object value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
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

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private void breakBlock(final PlayerMock player, final String material, final int x) {
        final Block block = this.world.getBlockAt(x, 64, 0);
        block.setType(Material.valueOf(material));
        this.server.getPluginManager().callEvent(new BlockBreakEvent(block, player));
    }

    private void killZombie(final PlayerMock killer, final int x) {
        final LivingEntity zombie = (LivingEntity) this.world.spawnEntity(
                new Location(this.world, x, 64, 0), EntityType.ZOMBIE);
        zombie.setKiller(killer);
        zombie.setHealth(0.0D);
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

    private File questsFile() {
        return new File(this.ess.getDataFolder(), "quests.yml");
    }

    private File questDataFile() {
        return new File(this.ess.getDataFolder(), "quest-data.yml");
    }

    private void writeQuestsFile(final String yaml) {
        write(questsFile(), yaml);
        this.ess.reload();
    }

    private void writeProgressFile(final String yaml) {
        write(questDataFile(), yaml);
        this.ess.reload();
    }

    private static void write(final File file, final String yaml) {
        try {
            Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file.getName() + " for the case", ex);
        }
    }

    private String readQuestDataFile() {
        try {
            return new String(Files.readAllBytes(questDataFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("quest-data.yml was never written", ex);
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
