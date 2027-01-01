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
package dev.essence.core.gui;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.ModuleSettingChecks;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.scheduler.RepeatingTask;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits that an edit made on a module's settings screen reaches the object the plugin is running on, without a
 * restart, or is refused in the words the screen documents.
 *
 * <p>The sweep edits one representative scalar row of every module screen and asserts the value the plugin serves
 * moved with it; a row of a file the reload cannot write must say it is read only and leave the served value alone.
 * The cadence table edits every setting that drives a repeating task and asserts the task that is already ticking
 * adopts the new period, because the scheduler is handed a period once and a reloaded value cannot reach it on its
 * own.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SettingsScreenLiveApplyAuditTest {

    /** The modules whose right-click opens a screen of their own rather than the key screen this class sweeps. */
    private static final List<String> BESPOKE_SCREENS = Arrays.asList("holograms", "npcs", "kits", "warps");

    /** The modules whose files ship empty, so their screens list no row at all until an operator writes one. */
    private static final List<String> EMPTY_SCREENS = Arrays.asList("worlds", "bossbar", "bounties");

    /** The files a screen edit can write, restored to their shipped bytes before every case. */
    private static final List<String> FILES = Arrays.asList("config.yml", "events.yml", "perworld.yml", "pvp.yml",
            "hud.yml", "worth.yml", "tpr.yml", "geoip.yml", "gui.yml");

    /** One representative row of a module screen and the value this audit writes into it. */
    private static final class Row {

        private final String key;
        private final String value;

        private Row(final String key, final String value) {
            this.key = key;
            this.value = value;
        }
    }

    private static final Map<String, Row> ROWS = rows();

    private static Map<String, Row> rows() {
        final Map<String, Row> rows = new LinkedHashMap<>();
        rows.put("crates", new Row("crates.animation.enabled", "false"));
        rows.put("enchants", new Row("enchants.max-level-cap", "11"));
        rows.put("items", new Row("item-factory.max-templates", "101"));
        rows.put("death", new Row("death.ban.seconds", "1"));
        rows.put("cmdstats", new Row("cmdstats.flush-seconds", "301"));
        rows.put("channels", new Row("chat.channels.global.cooldown-seconds", "1"));
        rows.put("economy", new Row("currency-symbol-suffix", "true"));
        rows.put("timedranks", new Row("timedranks.default-duration-hours", "25"));
        rows.put("events", new Row("events.airdrop.despawn-seconds", "301"));
        rows.put("perworld", new Row("spawn-on-join", "false"));
        rows.put("pvp", new Row("default", "false"));
        rows.put("auction-house", new Row("auction-house.default-duration-hours", "49"));
        rows.put("chest-shops", new Row("chest-shops.max-price", "1000001.0"));
        rows.put("market", new Row("market.buy-cooldown-seconds", "6"));
        rows.put("claims", new Row("claims.max-area", "10001"));
        rows.put("hud", new Row("bossbar.enabled", "false"));
        rows.put("worth", new Row("worth.acacia_leaves", "2.0"));
        rows.put("trade", new Row("trade.request-timeout-seconds", "31"));
        rows.put("mobstack", new Row("mobstack.max-stack", "11"));
        rows.put("taxing", new Row("taxing.interval-seconds", "3601"));
        rows.put("homes", new Row("compass-towards-home-perm", "true"));
        rows.put("spawn", new Row("random-respawn-location", "7"));
        rows.put("rewards", new Row("rewards.daily.cooldown-hours", "25"));
        rows.put("reports", new Row("reports.cooldown-seconds", "301"));
        rows.put("banks", new Row("banks.interest-enabled", "false"));
        rows.put("stats", new Row("stats.leaderboard-size", "11"));
        rows.put("anticheat", new Row("anticheat.freeze.repeat-seconds", "4"));
        rows.put("quests", new Row("quests.announce-achievements", "false"));
        rows.put("blocklog", new Row("blocklog.confirm-seconds", "61"));
        rows.put("signs", new Row("allow-old-id-signs", "true"));
        rows.put("mobs", new Row("spawnmob-limit", "11"));
        rows.put("utilities", new Row("heal-cooldown", "61"));
        rows.put("fun", new Row("max-projectile-speed", "9"));
        rows.put("help", new Row("hide-permissionless-help", "false"));
        rows.put("selectors", new Row("selectors.max-dispatches", "101"));
        rows.put("protect", new Row("protect.creeper.max-height", "0"));
        rows.put("antibuild", new Row("protect.disable.build", "false"));
        rows.put("teleport", new Row("consider-world-height-for-teleport-safety", "false"));
        rows.put("random-teleport", new Row("default-location", "7"));
        rows.put("backup", new Row("backup.always-run", "true"));
        rows.put("warnings", new Row("warnings.notify-staff", "false"));
        rows.put("moderation", new Row("socialspy-listen-muted-players", "false"));
        rows.put("chat", new Row("chat.paper-chat-events", "false"));
        rows.put("afk", new Row("afk-list-name", "7"));
        rows.put("punishments", new Row("punishments.confirm-apply", "false"));
        rows.put("mail", new Row("mail.attachments.enabled", "false"));
        rows.put("tickets", new Row("tickets.cooldown-seconds", "61"));
        rows.put("jails", new Row("jail-online-time", "true"));
        rows.put("statusapi", new Row("statusapi.port", "8100"));
        rows.put("geoip", new Row("database.download-if-missing", "false"));
        rows.put("gui", new Row(null, null));
        return rows;
    }

    private final Map<String, byte[]> shipped = new LinkedHashMap<>();
    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("settingsWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
        for (final String file : FILES) {
            final File onDisk = new File(this.ess.getDataFolder(), file);
            if (!onDisk.isFile()) {
                continue;
            }
            try {
                this.shipped.put(file, Files.readAllBytes(onDisk.toPath()));
            } catch (final IOException ex) {
                throw new AssertionError("could not read " + file, ex);
            }
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void restoreTheShippedFiles() throws Exception {
        for (final Map.Entry<String, byte[]> entry : this.shipped.entrySet()) {
            final File onDisk = new File(this.ess.getDataFolder(), entry.getKey());
            Files.write(onDisk.toPath(), entry.getValue());
            onDisk.setWritable(true);
        }
        this.ess.getConfigReload().reload(new ArrayList<>(this.shipped.keySet()), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void everyModuleWithASettingsScreenCarriesAnAuditedRow() {
        for (final String module : ModuleSettingChecks.modules()) {
            if (BESPOKE_SCREENS.contains(module) || EMPTY_SCREENS.contains(module)) {
                continue;
            }
            assertNotNull(ROWS.get(module),
                    "the settings screen of " + module + " has no row this audit edits");
            assertNotNull(ModuleSettings.file(module),
                    "the settings screen of " + module + " has no file this audit can sweep");
        }
    }

    @Test
    public void everySettingsScreenEditReachesTheValueThePluginServes() {
        final List<String> problems = new ArrayList<>();
        for (final Map.Entry<String, Row> entry : ROWS.entrySet()) {
            final String problem = this.sweep(entry.getKey(), entry.getValue());
            if (problem != null) {
                problems.add(problem);
            }
        }
        assertTrue(problems.isEmpty(),
                "settings screen edits that did not reach the running plugin: " + problems);
    }

    @Test
    public void everyCadenceEditReschedulesTheRunningTask() throws Exception {
        final List<String> stale = new ArrayList<>();
        for (final Cadence cadence : CADENCES) {
            this.restoreTheShippedFiles();
            final PlayerMock player = this.editor();
            assertTrue(this.openKeyScreen(player, cadence.module),
                    "the modules screen did not open the settings screen of " + cadence.module);
            this.clickEntry(player, cadence.key);
            this.answer(player, String.valueOf(cadence.seconds));
            final long scheduled = this.scheduledPeriod(cadence.store.apply(this.ess), cadence.taskField);
            if (scheduled != cadence.ticks()) {
                stale.add(cadence.module + " '" + cadence.key + "' set to " + cadence.seconds + " seconds: the task"
                        + " runs every " + scheduled + " ticks, expected " + cadence.ticks()
                        + "; the player was told: " + this.messages(player).replace('\n', '|'));
            }
        }
        assertTrue(stale.isEmpty(),
                "a cadence edited on a settings screen left the running task on its old period: " + stale);
    }

    @Test
    public void aRowTheScreenCannotWriteLiveSaysItIsReadOnlyAndChangesNothing() {
        final PlayerMock player = this.editor();
        assertTrue(this.openKeyScreen(player, "gui"),
                "the modules screen did not open the gui settings screen");
        final ConfigBrowser browser = new ConfigBrowser(this.ess);
        final String entry = ModuleSettings.keys(browser, "gui").get(0);
        final String before = browser.value("gui.yml", ModuleSettings.configKey(entry));
        this.clickEntry(player, entry);
        final String said = this.messages(player);
        assertTrue(said.contains("read only"),
                "a gui.yml row has to say it is read only here, said: " + said);
        assertTrue(before.equals(browser.value("gui.yml", ModuleSettings.configKey(entry))),
                "the refused gui.yml row still changed the value the plugin serves");
    }

    /** Edits one module's audited row and reports why it did not take, or null when it did. */
    private String sweep(final String module, final Row row) {
        final String file = ModuleSettings.file(module);
        final PlayerMock player = this.editor();
        if (!this.openKeyScreen(player, module)) {
            return module + ": the modules screen did not open its settings";
        }
        final ConfigBrowser browser = new ConfigBrowser(this.ess);
        final List<String> offered = ModuleSettings.keys(browser, module);
        final String key = row.key == null ? (offered.isEmpty() ? null : offered.get(0)) : row.key;
        if (key == null || !offered.contains(key)) {
            return module + ": the screen does not offer the audited row " + key;
        }
        final String stored = ModuleSettings.configKey(key);
        final String before = browser.value(file, stored);
        this.clickEntry(player, key);
        if (row.value == null) {
            final String said = this.messages(player);
            if (!said.contains("read only")) {
                return module + "/" + key + ": the row is not editable and did not say it is read only: " + said;
            }
            if (!before.equals(browser.value(file, stored))) {
                return module + "/" + key + ": the row refused the edit and still changed the served value";
            }
            return null;
        }
        if (!this.menus.handleChat(player, row.value)) {
            final String said = this.messages(player);
            return module + "/" + key + ": the click left no prompt to answer, the player was told: " + said;
        }
        this.server.getScheduler().performTicks(4L);
        final String after = browser.value(file, stored);
        if (!row.value.equals(after)) {
            return module + "/" + key + ": the screen reported the write as saved with " + row.value
                    + " but the running plugin serves " + after + "; the player was told: "
                    + this.messages(player).replace('\n', '|');
        }
        return null;
    }

    /** The period a store's repeating task is ticking at, read from the task the scheduler is holding. */
    private long scheduledPeriod(final Object store, final String taskField) throws Exception {
        final Field field = store.getClass().getDeclaredField(taskField);
        field.setAccessible(true);
        final Object task = field.get(store);
        if (task == null) {
            return 0L;
        }
        return ((RepeatingTask) task).getPeriod();
    }

    private boolean openKeyScreen(final PlayerMock player, final String moduleId) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        final MenuHolder modules = this.holder(player);
        final int index = modules.getEntries().indexOf(moduleId);
        if (index < 0) {
            return false;
        }
        if (index >= MenuHolder.PAGE_SIZE) {
            this.menus.open(player, MenuHolder.Type.MODULES, index / MenuHolder.PAGE_SIZE, null, null,
                    MenuHolder.Type.MAIN);
        }
        this.rightClickEntry(player, moduleId);
        return this.holder(player).getType() == MenuHolder.Type.MODULE_SETTINGS;
    }

    private void clickEntry(final PlayerMock player, final String entry) {
        this.clickOn(player, entry, ClickType.LEFT);
    }

    private void rightClickEntry(final PlayerMock player, final String entry) {
        this.clickOn(player, entry, ClickType.RIGHT);
    }

    private void clickOn(final PlayerMock player, final String entry, final ClickType click) {
        MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        final int page = index / MenuHolder.PAGE_SIZE;
        if (holder.getPage() != page) {
            this.menus.open(player, holder.getType(), page, holder.getTarget(), holder.getCategory(),
                    holder.getParent());
            holder = this.holder(player);
        }
        this.menus.handleClick(player, holder, index % MenuHolder.PAGE_SIZE, click);
    }

    /** Answers the pending prompt and lets the scheduled write run. */
    private void answer(final PlayerMock player, final String text) {
        assertTrue(this.menus.handleChat(player, text), "the click did not leave a prompt to answer");
        this.server.getScheduler().performTicks(4L);
    }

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

    private PlayerMock editor() {
        final PlayerMock player = this.server.addPlayer("Audit" + ++this.serial);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        attachment.setPermission("essence.config.events.yml", true);
        attachment.setPermission("essence.config.perworld.yml", true);
        attachment.setPermission("essence.config.pvp.yml", true);
        attachment.setPermission("essence.config.hud.yml", true);
        attachment.setPermission("essence.config.worth.yml", true);
        attachment.setPermission("essence.config.tpr.yml", true);
        attachment.setPermission("essence.config.geoip.yml", true);
        attachment.setPermission("essence.config.gui.yml", true);
        return player;
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertTrue(top.getHolder() instanceof MenuHolder,
                "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    private String messages(final PlayerMock player) {
        return String.join("\n", this.drain(player));
    }

    /** One settings row that drives a repeating task, with the period that task has to be ticking at afterwards. */
    private static final class Cadence {

        private final String module;
        private final String key;
        private final int seconds;
        private final int tickSeconds;
        private final Function<Essence, Object> store;
        private final String taskField;

        private Cadence(final String module, final String key, final int seconds, final int tickSeconds,
                        final Function<Essence, Object> store, final String taskField) {
            this.module = module;
            this.key = key;
            this.seconds = seconds;
            this.tickSeconds = tickSeconds;
            this.store = store;
            this.taskField = taskField;
        }

        private long ticks() {
            return (long) this.seconds * (long) this.tickSeconds;
        }
    }

    private static final List<Cadence> CADENCES = Arrays.asList(
            new Cadence("events", "settings.interval-seconds", 137, 20, Essence::getEvents, "schedule"),
            new Cadence("auction-house", "auction-house.expire-check-seconds", 173, 20,
                    Essence::getAuctionHouse, "expiryTask"),
            new Cadence("market", "market.expire-check-seconds", 211, 20, Essence::getMarket, "expiryTask"),
            new Cadence("banks", "banks.interest-interval-minutes", 37, 1200, Essence::getBanks, "interestTask"),
            new Cadence("stats", "stats.playtime-flush-seconds", 97, 20, Essence::getStats, "playtimeTask"),
            new Cadence("cmdstats", "cmdstats.flush-seconds", 113, 20, Essence::getCmdStats, "flushTask"),
            new Cadence("taxing", "taxing.interval-seconds", 601, 20, Essence::getTaxing, "task"),
            new Cadence("hud", "refresh-seconds", 149, 20, Essence::getHud, "task"));
}
