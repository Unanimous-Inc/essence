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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click key screens of the signs, mobs, utilities and fun modules: each screen lists its module's own
 * config.yml keys and a value typed there reaches the settings the plugin is serving, a list row is read-only, an
 * out-of-range answer is refused before the file is touched, and the screen still edits while its module is off.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class FourModuleKeyScreensTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("settingsWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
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
    public void restoreTheShippedConfig() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        Files.write(file.toPath(), this.shippedConfig);
        file.setWritable(true);
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theSignsScreenEditsTheUseRateAndOldIdSwitch() {
        final PlayerMock player = this.editor("SignsSettings");
        this.openModuleScreen(player, "signs", "sign-use-per-second");

        this.clickEntry(player, "sign-use-per-second");
        this.answer(player, "9");
        assertEquals(9, this.ess.getSettings().getSignUsePerSecond(),
                "the sign use rate typed into the signs screen did not reach the settings: "
                        + this.messages(player));

        this.clickEntry(player, "allow-old-id-signs");
        this.answer(player, "true");
        assertTrue(this.ess.getSettings().allowOldIdSigns(),
                "allow-old-id-signs typed into the signs screen was not served as true: "
                        + this.messages(player));
    }

    @Test
    public void theSignsScreenRefusesARateOutsideOneToTwenty() {
        final PlayerMock player = this.editor("SignsRateRefusal");
        this.openModuleScreen(player, "signs", "sign-use-per-second");

        this.clickEntry(player, "sign-use-per-second");
        this.answer(player, "25");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"), "a refused sign rate has to say nothing was changed: " + said);
        assertEquals(4, this.ess.getSettings().getSignUsePerSecond(),
                "a sign rate outside 1 to 20 still changed the setting: " + said);
    }

    @Test
    public void theSignsScreenShowsTheSignListReadOnly() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final String body = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        Files.write(file.toPath(), body.replace("enabledSigns:\n", "enabledSigns:\n  - color\n")
                .getBytes(StandardCharsets.UTF_8));
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);

        final PlayerMock player = this.editor("SignsListGate");
        this.openModuleScreen(player, "signs", "enabledSigns");

        this.clickEntry(player, "enabledSigns");

        final String said = this.messages(player);
        assertTrue(said.contains("read only") && said.contains("config.yml"),
                "the sign list row did not say it is edited in config.yml: " + said);
        assertFalse(this.menus.handleChat(player, "balance"),
                "clicking the read-only sign list still left a prompt open");
    }

    @Test
    public void theMobsScreenEditsTheSpawnLimit() {
        final PlayerMock player = this.editor("MobsSettings");
        this.openModuleScreen(player, "mobs", "spawnmob-limit");

        this.clickEntry(player, "spawnmob-limit");
        this.answer(player, "25");

        assertEquals(25, this.ess.getSettings().getSpawnMobLimit(),
                "the spawn limit typed into the mobs screen did not reach the settings: "
                        + this.messages(player));
    }

    @Test
    public void theMobsScreenRefusesANonPositiveLimit() {
        final PlayerMock player = this.editor("MobsLimitRefusal");
        this.openModuleScreen(player, "mobs", "spawnmob-limit");

        this.clickEntry(player, "spawnmob-limit");
        this.answer(player, "0");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"), "a refused spawn limit has to say nothing was changed: " + said);
        assertEquals(10, this.ess.getSettings().getSpawnMobLimit(),
                "a non-positive spawn limit still changed the setting: " + said);
    }

    @Test
    public void theUtilitiesScreenEditsHealAndNearAndSpeed() {
        final PlayerMock player = this.editor("UtilitiesSettings");
        this.openModuleScreen(player, "utilities", "heal-cooldown");

        this.clickEntry(player, "heal-cooldown");
        this.answer(player, "30");
        assertEquals(30.0, this.ess.getSettings().getHealCooldown(),
                "the heal cooldown typed into the utilities screen did not reach the settings: "
                        + this.messages(player));

        this.clickEntry(player, "remove-effects-on-heal");
        this.answer(player, "false");
        assertFalse(this.ess.getSettings().isRemovingEffectsOnHeal(),
                "remove-effects-on-heal written as false was not served: " + this.messages(player));

        this.clickEntry(player, "near-radius");
        this.answer(player, "100");
        assertEquals(100, this.ess.getSettings().getNearRadius(),
                "the near radius typed into the utilities screen did not reach the settings: "
                        + this.messages(player));

        this.clickEntry(player, "max-walk-speed");
        this.answer(player, "0.5");
        assertEquals(0.5, this.ess.getSettings().getMaxWalkSpeed(),
                "the max walk speed typed into the utilities screen did not reach the settings: "
                        + this.messages(player));
    }

    @Test
    public void theUtilitiesScreenRefusesASpeedOutsidePointOneToOne() {
        final PlayerMock player = this.editor("UtilitiesSpeedRefusal");
        this.openModuleScreen(player, "utilities", "max-fly-speed");

        this.clickEntry(player, "max-fly-speed");
        this.answer(player, "1.5");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"), "a refused fly speed has to say nothing was changed: " + said);
        assertEquals(0.8, this.ess.getSettings().getMaxFlySpeed(),
                "a fly speed above 1.0 still changed the setting: " + said);
    }

    @Test
    public void theUtilitiesScreenEditsTheFlyJoinMessageAndTimePermissions() {
        final PlayerMock player = this.editor("UtilitiesSwitches");
        this.openModuleScreen(player, "utilities", "send-fly-enable-on-join");

        this.clickEntry(player, "send-fly-enable-on-join");
        this.answer(player, "false");
        assertFalse(this.ess.getSettings().isSendFlyEnableOnJoin(),
                "send-fly-enable-on-join written as false was not served: " + this.messages(player));

        this.clickEntry(player, "world-time-permissions");
        this.answer(player, "true");
        assertTrue(this.ess.getSettings().isWorldTimePermissions(),
                "world-time-permissions written as true was not served: " + this.messages(player));
    }

    @Test
    public void theFunScreenEditsSmiteAndProjectilesAndTreeRange() {
        final PlayerMock player = this.editor("FunSettings");
        this.openModuleScreen(player, "fun", "warn-on-smite");

        this.clickEntry(player, "warn-on-smite");
        this.answer(player, "false");
        assertFalse(this.ess.getSettings().warnOnSmite(),
                "warn-on-smite written as false was not served: " + this.messages(player));

        this.clickEntry(player, "max-projectile-speed");
        this.answer(player, "4");
        assertEquals(4.0, this.ess.getSettings().getMaxProjectileSpeed(),
                "the projectile speed typed into the fun screen did not reach the settings: "
                        + this.messages(player));

        this.clickEntry(player, "tree-command-range-limit");
        this.answer(player, "120");
        assertEquals(120, this.ess.getSettings().getMaxTreeCommandRange(),
                "the tree range typed into the fun screen did not reach the settings: "
                        + this.messages(player));

        this.clickEntry(player, "milk-bucket-easter-egg");
        this.answer(player, "false");
        assertFalse(this.ess.getSettings().isMilkBucketEasterEggEnabled(),
                "milk-bucket-easter-egg written as false was not served: " + this.messages(player));
    }

    @Test
    public void theFunScreenRefusesANonBooleanToggle() {
        final PlayerMock player = this.editor("FunToggleRefusal");
        this.openModuleScreen(player, "fun", "warn-on-smite");

        this.clickEntry(player, "warn-on-smite");
        this.answer(player, "maybe");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("true or false"),
                "a refused toggle has to say nothing was changed and name true or false: " + said);
        assertTrue(this.ess.getSettings().warnOnSmite(),
                "a non-boolean answer still changed warn-on-smite: " + said);
    }

    @Test
    public void theUtilitiesScreenOffersOnlyItsOwnKeys() {
        final PlayerMock player = this.editor("UtilitiesScope");
        this.openModuleScreen(player, "utilities", "heal-cooldown");

        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains("near-radius"),
                "the utilities screen does not list near-radius: " + page.getEntries());
        assertFalse(page.getEntries().contains("sign-use-per-second"),
                "the utilities screen leaked the signs key: " + page.getEntries());
        assertFalse(page.getEntries().contains("spawnmob-limit"),
                "the utilities screen leaked the mobs key: " + page.getEntries());
        assertFalse(page.getEntries().contains("warn-on-smite"),
                "the utilities screen leaked the fun key: " + page.getEntries());
    }

    @Test
    public void theScreensStillEditWhileTheirModuleIsOff() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final String body = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        Files.write(file.toPath(), body.replace("  signs:\n    enabled: true", "  signs:\n    enabled: false")
                .getBytes(StandardCharsets.UTF_8));
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertFalse(this.ess.getModules().isEnabled("signs"), "the signs module was not switched off by the fixture");

        final PlayerMock player = this.editor("SignsModuleOff");
        this.openModuleScreen(player, "signs", "sign-use-per-second");
        this.clickEntry(player, "sign-use-per-second");
        this.answer(player, "6");

        assertEquals(6, this.ess.getSettings().getSignUsePerSecond(),
                "an off module's key screen did not write its setting: " + this.messages(player));
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheseScreens() {
        for (final String moduleId : new String[] {"signs", "mobs", "utilities", "fun"}) {
            final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
            final PermissionAttachment attachment = plain.addAttachment(this.ess);
            attachment.setPermission("essence.essence", true);
            attachment.setPermission("essence.gui.use", true);
            this.menus.open(plain, MenuHolder.Type.MODULES, 0);
            this.rightClickEntry(plain, moduleId);

            final MenuHolder page = this.holder(plain);
            assertTrue(page.getEntries().contains(moduleId),
                    "a player without the config node left the modules screen through " + moduleId + ": "
                            + page.getEntries());
            final String said = this.messages(plain);
            assertTrue(said.contains("essence.config.config.yml"),
                    "the refusal should name the file's config node: " + said);
        }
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
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String expectedKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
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
        final MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        final int page = index / MenuHolder.PAGE_SIZE;
        if (page != holder.getPage()) {
            this.menus.open(player, holder.getType(), page, holder.getTarget(), holder.getCategory(),
                    holder.getParent());
        }
        this.menus.handleClick(player, this.holder(player), index % MenuHolder.PAGE_SIZE, click);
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
