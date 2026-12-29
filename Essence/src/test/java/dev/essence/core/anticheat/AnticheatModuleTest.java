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
package dev.essence.core.anticheat;

import dev.essence.core.Essence;
import dev.essence.core.ProviderFactory;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.placeholders.PlaceholderSupport;
import dev.essence.legacy.provider.KnownCommandsProvider;
import dev.essence.legacy.provider.Provider;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the anticheat module: {@code /freeze [player]} stops movement and shows a freeze title; the staff screen under
 * {@code /essence menu staff} lists players with freeze, vanish and teleport buttons gated per node; vanished players
 * stay visible only to holders of {@code essence.vanish.see}; detected anti-cheat plugins are reported; and
 * {@code modules.anticheat.enabled: false} refuses the commands and closes the staff screen.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AnticheatModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("anticheatWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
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
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            final User user = this.ess.getUser(player);
            if (user != null) {
                user.setFreeze(false);
                if (user.isVanished()) {
                    user.setVanished(false);
                }
            }
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
        this.ess.reload();
    }

    @Test
    public void freezeStopsMovementAndShowsATitle() {
        final PlayerMock staff = this.server.addPlayer("ac_freeze_staff");
        final PlayerMock target = this.server.addPlayer("ac_freeze_target");
        this.ess.getUser(staff);
        this.ess.getUser(target);
        grant(staff, "essence.freeze", "essence.freeze.others");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(staff, "freeze " + target.getName());
            final String said = plain(drain(staff));
            assertTrue(said.toLowerCase().contains("froze"),
                    "freeze did not tell the staff member the player was frozen: [" + said + "]");
            assertEquals("true", PlaceholderSupport.resolve(this.ess, target, "anticheat_frozen"),
                    "the anticheat frozen placeholder did not report the frozen player");
            final String title = target.nextTitle();
            assertNotNull(title, "freeze did not show the frozen player a title");
            assertTrue(plain(title).toLowerCase().contains("frozen"),
                    "the freeze title did not say the player was frozen: [" + plain(title) + "]");

            final Location from = target.getLocation();
            final Location to = from.clone().add(2.0D, 0.0D, 0.0D);
            final PlayerMoveEvent move = new PlayerMoveEvent(target, from, to);
            Bukkit.getPluginManager().callEvent(move);
            assertEquals(from.getX(), move.getTo().getX(), 0.0001D,
                    "a frozen player was allowed to move to x=" + move.getTo().getX());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void staffScreenFreezesVanishAndTeleportsGatedPerNode() {
        final PlayerMock staff = this.server.addPlayer("ac_screen_staff");
        final PlayerMock target = this.server.addPlayer("ac_screen_target");
        this.ess.getUser(staff);
        this.ess.getUser(target);
        grant(staff, "essence.essence", "essence.gui.use", "essence.anticheat.staff", "essence.freeze.others",
                "essence.vanish.others", "essence.vanish.see", "essence.tp.others");
        final Location staffHome = staff.getLocation().clone();
        target.teleport(staffHome.clone().add(4.0D, 0.0D, 0.0D));

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(staff, "essence menu staff");
            final String refusal = plain(drain(staff));
            final InventoryView list = staff.getOpenInventory();
            assertNotNull(list, "essence menu staff did not open a screen: [" + refusal + "]");
            assertTrue(plain(list.getTitle()).toLowerCase().contains("staff"),
                    "essence menu staff opened a different screen: [" + plain(list.getTitle()) + "]");
            final int targetSlot = slotNamed(list, target.getName());
            assertTrue(targetSlot >= 0, "the staff screen did not list the online player " + target.getName());

            staff.simulateInventoryClick(list, ClickType.LEFT, targetSlot);
            final InventoryView detail = staff.getOpenInventory();
            assertNotNull(detail, "clicking a player on the staff screen opened no action screen");
            final int freezeSlot = slotNamed(detail, "Freeze");
            assertTrue(freezeSlot >= 0, "the player action screen has no freeze button");
            staff.simulateInventoryClick(detail, ClickType.LEFT, freezeSlot);
            final String frozenSaid = plain(drain(staff));
            assertTrue(frozenSaid.toLowerCase().contains("froze"),
                    "the freeze button did not confirm the freeze: [" + frozenSaid + "]");
            assertTrue(this.ess.getUser(target).isFreeze(),
                    "the freeze button did not freeze the player");

            this.server.dispatchCommand(staff, "essence menu staff");
            drain(staff);
            staff.simulateInventoryClick(staff.getOpenInventory(), ClickType.LEFT,
                    slotNamed(staff.getOpenInventory(), target.getName()));
            final int vanishSlot = slotNamed(staff.getOpenInventory(), "Vanish");
            assertTrue(vanishSlot >= 0, "the player action screen has no vanish button");
            staff.simulateInventoryClick(staff.getOpenInventory(), ClickType.LEFT, vanishSlot);
            drain(staff);
            assertTrue(this.ess.getUser(target).isVanished(),
                    "the vanish button did not vanish the player");

            this.server.dispatchCommand(staff, "essence menu staff");
            drain(staff);
            staff.simulateInventoryClick(staff.getOpenInventory(), ClickType.LEFT,
                    slotNamed(staff.getOpenInventory(), target.getName()));
            final int teleportSlot = slotNamed(staff.getOpenInventory(), "Teleport");
            assertTrue(teleportSlot >= 0, "the player action screen has no teleport button");
            staff.simulateInventoryClick(staff.getOpenInventory(), ClickType.LEFT, teleportSlot);
            drain(staff);
            assertEquals(target.getLocation().getBlockX(), staff.getLocation().getBlockX(),
                    "the teleport button did not move the staff member to the player");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aButtonWhoseNodeIsMissingIsRefused() {
        final PlayerMock limited = this.server.addPlayer("ac_limited_staff");
        final PlayerMock target = this.server.addPlayer("ac_limited_target");
        this.ess.getUser(limited);
        this.ess.getUser(target);
        grant(limited, "essence.essence", "essence.gui.use", "essence.anticheat.staff");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(limited, "essence menu staff");
            drain(limited);
            final InventoryView list = limited.getOpenInventory();
            final int targetSlot = slotNamed(list, target.getName());
            assertTrue(targetSlot >= 0, "the staff screen did not list the online player " + target.getName());
            limited.simulateInventoryClick(list, ClickType.LEFT, targetSlot);
            final int freezeSlot = slotNamed(limited.getOpenInventory(), "Freeze");
            assertTrue(freezeSlot >= 0, "the player action screen has no freeze button");
            limited.simulateInventoryClick(limited.getOpenInventory(), ClickType.LEFT, freezeSlot);
            final String said = plain(drain(limited));
            assertTrue(said.contains("essence.freeze.others"),
                    "a staff member without the freeze node was not refused naming the node: [" + said + "]");
            assertFalse(this.ess.getUser(target).isFreeze(),
                    "a staff member without the freeze node still froze the player");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void vanishedPlayersAreListedOnlyToHoldersOfTheSeeNode() {
        final PlayerMock lowerRank = this.server.addPlayer("ac_lower_rank");
        final PlayerMock higherRank = this.server.addPlayer("ac_higher_rank");
        final PlayerMock vanished = this.server.addPlayer("ac_vanished_staff");
        this.ess.getUser(lowerRank);
        this.ess.getUser(higherRank);
        this.ess.getUser(vanished).setVanished(true);
        grant(lowerRank, "essence.essence", "essence.gui.use", "essence.anticheat.staff");
        grant(higherRank, "essence.essence", "essence.gui.use", "essence.anticheat.staff", "essence.vanish.see");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(lowerRank, "essence menu staff");
            drain(lowerRank);
            assertEquals(-1, slotNamed(lowerRank.getOpenInventory(), vanished.getName()),
                    "the staff screen listed a vanished player to a viewer without essence.vanish.see");
            this.server.dispatchCommand(higherRank, "essence menu staff");
            drain(higherRank);
            assertTrue(slotNamed(higherRank.getOpenInventory(), vanished.getName()) >= 0,
                    "the staff screen hid a vanished player from a holder of essence.vanish.see");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theStatusCommandReportsDetectedHooks() {
        final PlayerMock admin = this.server.addPlayer("ac_admin");
        this.ess.getUser(admin);
        grant(admin, "essence.anticheat", "essence.anticheat.admin");
        installKnownCommandsProvider();
        final PluginMock nochat = MockBukkit.createMockPlugin("NoCheatPlus");
        if (!this.server.getPluginManager().isPluginEnabled(nochat)) {
            this.server.getPluginManager().enablePlugin(nochat);
        }
        this.ess.getAnticheat().getHooks().refresh();
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(admin, "anticheat status");
            final String said = plain(drain(admin));
            assertTrue(said.contains("NoCheatPlus"),
                    "the anticheat status did not report the detected NoCheatPlus hook: [" + said + "]");
            assertTrue(said.toLowerCase().contains("hooked") || said.toLowerCase().contains("detected"),
                    "the anticheat status did not say the hook was detected: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandsAndClosesTheStaffScreen() throws IOException {
        final PlayerMock staff = this.server.addPlayer("ac_off_staff");
        final PlayerMock target = this.server.addPlayer("ac_off_target");
        this.ess.getUser(staff);
        this.ess.getUser(target);
        grant(staff, "essence.essence", "essence.gui.use", "essence.anticheat.staff", "essence.freeze", "essence.freeze.others");
        writeModuleEnabled("anticheat", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(staff, "freeze " + target.getName());
            final String refusal = plain(drain(staff));
            assertTrue(refusal.toLowerCase().contains("disabled"),
                    "with the anticheat module off /freeze was not refused as disabled: [" + refusal + "]");
            assertFalse(this.ess.getUser(target).isFreeze(),
                    "with the anticheat module off /freeze still froze the player");

            this.server.dispatchCommand(staff, "essence menu staff");
            final String menuSaid = plain(drain(staff));
            assertTrue(menuSaid.contains("There is no screen called 'staff'"),
                    "with the anticheat module off /essence menu staff still opened: [" + menuSaid + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void changingTheFreezeRepeatOnReloadReschedulesTheTitleTask() throws Exception {
        final PlayerMock target = this.server.addPlayer("ac_repeat");
        final User user = this.ess.getUser(target);
        this.writeConfigValue("anticheat.freeze.repeat-seconds", 1);
        this.ess.reload();
        this.ess.getAnticheat().setFrozen(user, true);
        target.nextTitle();
        this.server.getScheduler().performTicks(20L);
        assertNotNull(target.nextTitle(), "the one-second repeat did not show a title after twenty ticks");

        this.writeConfigValue("anticheat.freeze.repeat-seconds", 3);
        this.ess.reload();
        target.nextTitle();
        this.server.getScheduler().performTicks(21L);
        assertNull(target.nextTitle(),
                "the title task kept its old one-second schedule after reload set it to three seconds");
    }

    private void writeConfigValue(final String path, final Object value) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        config.save(file);
    }

    /** TESTING skips provider selection, and enabling another plugin asks Essence for the known commands. */
    @SuppressWarnings("unchecked")
    private void installKnownCommandsProvider() {
        try {
            final Field field = ProviderFactory.class.getDeclaredField("providers");
            field.setAccessible(true);
            final Map<Class<? extends Provider>, Provider> providers =
                    (Map<Class<? extends Provider>, Provider>) field.get(this.ess.getProviders());
            providers.put(KnownCommandsProvider.class, new KnownCommandsProvider() {
                @Override
                public Map<String, Command> getKnownCommands() {
                    return Collections.emptyMap();
                }
            });
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("ProviderFactory no longer keeps its selected providers in a providers field", ex);
        }
    }

    private static int slotNamed(final InventoryView view, final String name) {
        if (view == null || view.getTopInventory() == null) {
            return -1;
        }
        for (int slot = 0; slot < view.getTopInventory().getSize(); slot++) {
            final ItemStack item = view.getTopInventory().getItem(slot);
            if (item == null) {
                continue;
            }
            final ItemMeta meta = item.getItemMeta();
            if (meta == null || meta.getDisplayName() == null) {
                continue;
            }
            if (plain(meta.getDisplayName()).contains(name)) {
                return slot;
            }
        }
        return -1;
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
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

    private void writeModuleEnabled(final String id, final boolean enabled) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        config.save(file);
    }
}
