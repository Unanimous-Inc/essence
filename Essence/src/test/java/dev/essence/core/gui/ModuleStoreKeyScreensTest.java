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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.mobstack.SpawnerLimits;
import dev.essence.core.mobstack.SpawnerRules;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click key screens of the worth, bounties, trade and mobstack modules: a right-click on the module
 * opens the screen, a value typed there reaches the store the plugin is running on, a value outside the key's range
 * is refused before the file is drafted, a list row is shown read-only, and the screen stays available while its
 * module is switched off.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleStoreKeyScreensTest {

    private static final List<String> FILES = Arrays.asList("config.yml", "worth.yml");

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;
    private final List<byte[]> shipped = new ArrayList<>();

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
            try {
                this.shipped.add(Files.readAllBytes(new File(this.ess.getDataFolder(), file).toPath()));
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
        for (int index = 0; index < FILES.size(); index++) {
            final File file = new File(this.ess.getDataFolder(), FILES.get(index));
            Files.write(file.toPath(), this.shipped.get(index));
            file.setWritable(true);
        }
        this.writeBounties("bounties: {}\n");
        this.ess.getConfigReload().reload(Arrays.asList("config.yml", "worth.yml", "bounties.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theMobstackScreenEditsTheStackLimitAndSpawnerInterval() {
        final PlayerMock player = this.editor("MobStackSettings");
        this.openModuleScreen(player, "mobstack", "mobstack.max-stack");

        this.clickEntry(player, "mobstack.max-stack");
        this.answer(player, "25");
        assertEquals(25, this.ess.getMobStacker().maxStack(),
                "the stack limit typed into the mobstack screen did not reach the store: " + this.messages(player));

        this.clickEntry(player, "mobstack.spawner-interval");
        this.answer(player, "120");
        assertEquals(120, this.ess.getSpawners().defaultInterval(),
                "the spawner interval typed into the mobstack screen did not reach the store: "
                        + this.messages(player));
    }

    @Test
    public void theMobstackScreenCoversTheFormatAndSpawnerRules() {
        final PlayerMock player = this.editor("MobStackRules");
        this.openModuleScreen(player, "mobstack", "mobstack.name-format");
        final List<String> expected = Arrays.asList(
                "mobstack.name-format", "mobstack.spawner.spawn-count", "mobstack.spawner.radius",
                "mobstack.spawner.max-mobs", "mobstack.spawner.contained", "mobstack.spawner.stack-cap",
                "mobstack.spawner.stack-speed-percent", "mobstack.spawner.stack-min-interval",
                "mobstack.spawner.stack-hologram", "mobstack.spawner.stack-hologram-format",
                "mobstack.spawner.stack-name-format", "mobstack.spawner.stack-lore-format",
                "mobstack.spawner.owner-lore-format", "mobstack.spawner.upgrades.enabled",
                "mobstack.spawner.upgrades.tier-lore-format", "mobstack.spawner.drops.mode",
                "mobstack.spawner.drops.keep-on-ground", "mobstack.spawner.limits.enabled",
                "mobstack.spawner.limits.default", "mobstack.spawner.obtaining.recipe.enabled",
                "mobstack.spawner.obtaining.recipe.type", "mobstack.spawner.obtaining.shop.price");
        final List<String> entries = this.holder(player).getEntries();
        for (final String key : expected) {
            assertTrue(entries.contains(key), "the mobstack screen does not list " + key + ": " + entries);
        }

        this.clickEntry(player, "mobstack.name-format");
        this.answer(player, "&a{type} x{count} stack");
        assertEquals("&a{type} x{count} stack", this.ess.getMobStacker().nameFormat(),
                "the stack format typed into the mobstack screen did not reach the store: "
                        + this.messages(player));

        this.clickEntry(player, "mobstack.spawner.spawn-count");
        this.answer(player, "3");
        assertEquals(3, new SpawnerRules(this.ess).count(),
                "the spawn count typed into the mobstack screen did not reach the rules: "
                        + this.messages(player));

        this.clickEntry(player, "mobstack.spawner.contained");
        this.answer(player, "true");
        assertTrue(new SpawnerRules(this.ess).contained(),
                "the contained switch typed into the mobstack screen did not reach the rules: "
                        + this.messages(player));

        this.clickEntry(player, "mobstack.spawner.stack-min-interval");
        this.answer(player, "40");
        assertEquals(40, new SpawnerRules(this.ess).minInterval(),
                "the stacked min interval typed into the mobstack screen did not reach the rules: "
                        + this.messages(player));

        this.clickEntry(player, "mobstack.spawner.drops.mode");
        this.answer(player, "add");
        assertFalse(new SpawnerRules(this.ess).dropsReplace(),
                "the drops mode typed into the mobstack screen did not reach the rules: "
                        + this.messages(player));

        this.clickEntry(player, "mobstack.spawner.limits.default");
        this.answer(player, "7");
        assertEquals(7, new SpawnerLimits(this.ess).defaultCap(),
                "the spawner limit typed into the mobstack screen did not reach the rules: "
                        + this.messages(player));

        this.clickEntry(player, "mobstack.spawner.obtaining.shop.price");
        this.answer(player, "250");
        assertEquals(0, new BigDecimal("250").compareTo(
                        this.ess.getSpawnerObtaining().shopPrice(EntityType.PIG)),
                "the spawner shop price typed into the mobstack screen did not reach the store: "
                        + this.messages(player));
    }

    @Test
    public void theMobstackScreenRefusesAModeThatIsNotReplaceOrAdd() throws Exception {
        final PlayerMock player = this.editor("MobStackModeRefusal");
        this.openModuleScreen(player, "mobstack", "mobstack.spawner.drops.mode");
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] before = Files.readAllBytes(file.toPath());

        this.clickEntry(player, "mobstack.spawner.drops.mode");
        this.answer(player, "both");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("replace or add"),
                "a drops mode that is not replace or add has to be refused with its two choices: " + said);
        assertTrue(Arrays.equals(before, Files.readAllBytes(file.toPath())),
                "a refused drops mode still drafted config.yml");
        assertTrue(new SpawnerRules(this.ess).dropsReplace(),
                "a refused drops mode still changed the mode the rules serve");
    }

    @Test
    public void theWorthScreenEditsAnItemPrice() {
        final PlayerMock player = this.editor("WorthSettings");
        this.openModuleScreen(player, "worth", "worth.diamond_pickaxe");

        this.clickEntry(player, "worth.diamond_pickaxe");
        this.answer(player, "700");

        final BigDecimal price = this.ess.getWorth().getPrice(this.ess, new ItemStack(Material.DIAMOND_PICKAXE));
        assertNotNull(price, "the worth store stopped pricing a diamond pickaxe after the screen edit: "
                + this.messages(player));
        assertEquals(0, price.compareTo(new BigDecimal("700")),
                "the price typed into the worth screen did not reach the store: " + this.messages(player));
    }

    @Test
    public void theTradeScreenEditsTheRequestTimeout() {
        final PlayerMock player = this.editor("TradeSettings");
        this.openModuleScreen(player, "trade", "trade.request-timeout-seconds");

        this.clickEntry(player, "trade.request-timeout-seconds");
        this.answer(player, "45");

        assertEquals(45, this.configInt("trade.request-timeout-seconds"),
                "the timeout typed into the trade screen did not reach the live config: " + this.messages(player));
        assertEquals(45, this.ess.getTrades().requestTimeoutSeconds(),
                "the timeout typed into the trade screen did not reach the trade manager: "
                        + this.messages(player));
    }

    @Test
    public void theBountyScreenEditsAPlayerPool() throws Exception {
        this.writeBounties("bounties:\n  Steve:\n    total: 50\n");
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("bounties.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertEquals(0, this.ess.getBounties().get("Steve").compareTo(new BigDecimal("50")),
                "the pool written into bounties.yml was not served as 50");

        final PlayerMock player = this.editor("BountySettings");
        this.openModuleScreen(player, "bounties", "bounties.Steve.total");
        this.clickEntry(player, "bounties.Steve.total");
        this.answer(player, "250");

        assertEquals(0, this.ess.getBounties().get("Steve").compareTo(new BigDecimal("250")),
                "the pool typed into the bounties screen did not reach the store: " + this.messages(player));
    }

    @Test
    public void aMobstackValueBelowOneIsRefusedBeforeTheDraft() throws Exception {
        final PlayerMock player = this.editor("MobStackRefusal");
        this.openModuleScreen(player, "mobstack", "mobstack.max-stack");
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] before = Files.readAllBytes(file.toPath());

        this.clickEntry(player, "mobstack.max-stack");
        this.answer(player, "0");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a stack limit below one has to say nothing was changed: " + said);
        assertEquals(new String(before, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                "a refused stack limit still drafted the file");
        assertEquals(10, this.ess.getMobStacker().maxStack(),
                "a refused stack limit still changed the stack limit the store serves");
    }

    @Test
    public void aWorthAnswerBelowMinusOneIsRefusedBeforeTheDraft() throws Exception {
        final PlayerMock player = this.editor("WorthRefusal");
        this.openModuleScreen(player, "worth", "worth.diamond_pickaxe");
        final File file = new File(this.ess.getDataFolder(), "worth.yml");
        final byte[] before = Files.readAllBytes(file.toPath());

        this.clickEntry(player, "worth.diamond_pickaxe");
        this.answer(player, "-2");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a price below -1 has to say nothing was changed: " + said);
        assertEquals(new String(before, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                "a refused price still drafted worth.yml");
        final BigDecimal price = this.ess.getWorth().getPrice(this.ess, new ItemStack(Material.DIAMOND_PICKAXE));
        assertNotNull(price, "a refused price left the diamond pickaxe unpriced");
        assertEquals(0, price.compareTo(new BigDecimal("650")),
                "a refused price still changed the price the store serves: " + price);
    }

    @Test
    public void aTradeTimeoutBelowOneSecondIsRefusedBeforeTheDraft() throws Exception {
        final PlayerMock player = this.editor("TradeRefusal");
        this.openModuleScreen(player, "trade", "trade.request-timeout-seconds");
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final byte[] before = Files.readAllBytes(file.toPath());

        this.clickEntry(player, "trade.request-timeout-seconds");
        this.answer(player, "0");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a trade timeout of zero has to say nothing was changed: " + said);
        assertEquals(new String(before, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                "a refused trade timeout still drafted config.yml");
        assertEquals(30, this.configInt("trade.request-timeout-seconds"),
                "a refused trade timeout still changed the timeout the config serves");
    }

    @Test
    public void aBountyPoolBelowZeroIsRefusedBeforeTheDraft() throws Exception {
        this.writeBounties("bounties:\n  Steve:\n    total: 50\n");
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("bounties.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        final PlayerMock player = this.editor("BountyRefusal");
        this.openModuleScreen(player, "bounties", "bounties.Steve.total");
        final File file = new File(this.ess.getDataFolder(), "bounties.yml");
        final byte[] before = Files.readAllBytes(file.toPath());

        this.clickEntry(player, "bounties.Steve.total");
        this.answer(player, "-5");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a negative bounty pool has to say nothing was changed: " + said);
        assertEquals(new String(before, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                "a refused bounty pool still drafted bounties.yml");
        assertEquals(0, this.ess.getBounties().get("Steve").compareTo(new BigDecimal("50")),
                "a refused bounty pool still changed the pool the store serves");
    }

    @Test
    public void aListRowOnTheBountiesScreenIsShownReadOnly() throws Exception {
        this.writeBounties("bounties:\n  Steve:\n    total: 50\n  notes:\n    - a\n");
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("bounties.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        final PlayerMock player = this.editor("BountyListSettings");
        this.openModuleScreen(player, "bounties", "bounties.notes");

        this.clickEntry(player, "bounties.notes");

        final String said = this.messages(player);
        assertTrue(said.contains("read only"), "the list row did not say it is read only: " + said);
        assertFalse(this.menus.handleChat(player, "other"),
                "clicking the read-only list row still left a prompt open");
        final String body = new String(Files.readAllBytes(new File(this.ess.getDataFolder(), "bounties.yml").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(body.contains("notes") && body.contains("- a"),
                "the list row vanished from bounties.yml after a read-only click: " + body);
    }

    @Test
    public void theScreensStayAvailableWhileTheirModuleIsOff() throws Exception {
        final List<String[]> modules = Arrays.asList(
                new String[]{"mobstack", "mobstack.max-stack"},
                new String[]{"worth", "worth.diamond_pickaxe"},
                new String[]{"trade", "trade.request-timeout-seconds"},
                new String[]{"bounties", "bounties.Steve.total"});
        this.writeBounties("bounties:\n  Steve:\n    total: 50\n");
        final PlayerMock player = this.editor("OffModuleSettings");
        for (final String[] pair : modules) {
            this.setModuleEnabled(pair[0], false);
            this.ess.getConfigReload().reload(Arrays.asList("config.yml", "bounties.yml"), results -> { });
            this.server.getScheduler().performTicks(3L);
            assertFalse(this.ess.getModules().isEnabled(pair[0]), pair[0] + " stayed on after the config turned it off");
            this.openModuleScreen(player, pair[0], pair[1]);
        }
    }

    private void setModuleEnabled(final String moduleId, final boolean enabled) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + moduleId + ".enabled", Boolean.valueOf(enabled));
        config.save(file);
    }

    private void writeBounties(final String body) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "bounties.yml");
        Files.write(file.toPath(), body.getBytes(StandardCharsets.UTF_8));
        file.setWritable(true);
    }

    private int configInt(final String path) {
        return ((Settings) this.ess.getSettings()).getConfig().getInt(path, -1);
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

    private PlayerMock editor(final String name) {
        final PlayerMock player = this.server.addPlayer(name + ++this.serial);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        attachment.setPermission("essence.config.worth.yml", true);
        attachment.setPermission("essence.config.bounties.yml", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String expectedKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        final MenuHolder modules = this.holder(player);
        final int index = modules.getEntries().indexOf(moduleId);
        assertTrue(index >= 0, "the modules screen does not list " + moduleId);
        if (index >= MenuHolder.PAGE_SIZE) {
            this.menus.open(player, MenuHolder.Type.MODULES, index / MenuHolder.PAGE_SIZE, null, null,
                    MenuHolder.Type.MAIN);
        }
        this.rightClickEntry(player, moduleId);
        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains(expectedKey),
                "right-clicking " + moduleId + " did not open its key screen: " + page.getEntries());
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

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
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
}
