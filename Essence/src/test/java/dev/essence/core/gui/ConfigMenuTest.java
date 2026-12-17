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
import dev.essence.core.Kit;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.ChatColor;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the configs page: what it lists, that a click on a file reloads that file through the same service the command
 * uses, and that neither the page nor a click is reachable without {@code essence.reload}.
 *
 * <p>The page lists the ids the reload service registered, so this class checks the list against the service rather
 * than against a copy: a file added to the service appears here, and one the service would refuse as unknown cannot be
 * offered.</p>
 *
 * <p>One server and one plugin load for the class, as in {@link MenuManagerTest}: enabling Essence registers the whole
 * command and permission set, and repeating that per case exhausts the test worker heap. {@code Essence.TESTING} is
 * cleared after the load because the gates here are real permission checks.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ConfigMenuTest {

    private static final String KIT_ONE_STONE = "kits:\n"
            + "  probe:\n"
            + "    delay: 10\n"
            + "    items:\n"
            + "    - stone 1\n";

    private static final String KIT_SIXTEEN_STONE = "kits:\n"
            + "  probe:\n"
            + "    delay: 10\n"
            + "    items:\n"
            + "    - stone 16\n";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTheFixtureKit() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "kits.yml");
        Files.write(file.toPath(), KIT_ONE_STONE.getBytes(StandardCharsets.UTF_8));
        this.ess.getKits().reloadConfig();
        assertTrue(this.items().contains("stone 1"),
                "the fixture kit was not loaded, so no case here reloads the kit it names");
    }

    @Test
    public void thePageListsEveryFileTheReloadAcceptsAndOneEntryForAllOfThem() {
        final PlayerMock player = this.operator("Lister");
        assertTrue(this.server.dispatchCommand(player, "essence menu configs"), "the menu command should run");

        final MenuHolder holder = this.holder(player);
        assertNotNull(holder, "a player holding essence.reload and essence.gui.use reaches the configs page");
        assertEquals(MenuHolder.Type.CONFIG, holder.getType());

        final List<String> listed = holder.getEntries();
        assertEquals("all", listed.get(0), "the first entry reloads every file");
        assertEquals(this.ess.getConfigReload().ids(), listed.subList(1, listed.size()),
                "the page offers exactly the files the reload service registered");
        assertTrue(listed.contains("kits.yml") && listed.contains("warps"),
                "the page names the files an admin reloads most: " + listed);
    }

    @Test
    public void clickingAFileReloadsItThroughTheSameServiceAsTheCommand() throws Exception {
        final PlayerMock player = this.operator("Clicker");
        this.write(KIT_SIXTEEN_STONE);
        this.menus.open(player, MenuHolder.Type.CONFIG, 0);
        final MenuHolder holder = this.holder(player);
        final int slot = holder.getEntries().indexOf("kits.yml");
        assertTrue(slot >= 0, "the page lists kits.yml: " + holder.getEntries());

        this.menus.handleClick(player, holder, slot, ClickType.LEFT);
        this.server.getScheduler().performTicks(2L);

        assertTrue(this.items().contains("stone 16"),
                "the click did not reload the kit file: " + this.items());
        assertEquals(MenuHolder.Type.CONFIG, this.holder(player).getType(),
                "the page reopens so the next file can be reloaded from it");
    }

    @Test
    public void clickingAllReloadsEveryFile() throws Exception {
        final PlayerMock player = this.operator("AllClicker");
        this.write(KIT_SIXTEEN_STONE);
        this.menus.open(player, MenuHolder.Type.CONFIG, 0);
        final MenuHolder holder = this.holder(player);

        this.menus.handleClick(player, holder, holder.getEntries().indexOf("all"), ClickType.LEFT);
        this.server.getScheduler().performTicks(2L);

        assertTrue(this.items().contains("stone 16"), "the all entry did not reload kits.yml: " + this.items());
    }

    @Test
    public void withoutTheNodeThePageDoesNotOpen() {
        final PlayerMock player = this.plainPlayer("NoAccess");

        assertTrue(this.server.dispatchCommand(player, "essence menu configs"), "the menu command should run");

        final String said = this.messages(player);
        assertTrue(said.contains("permission"), "the refusal should name the permission: " + said);
        assertNull(this.holder(player), "a player without essence.reload must not be shown the configs page");
    }

    @Test
    public void withoutTheNodeAClickReloadsNothing() throws Exception {
        final PlayerMock player = this.plainPlayer("NoClicker");
        this.write(KIT_SIXTEEN_STONE);
        // Open the page as an operator, then hand the holder to the ungranted player: the click gate has to stand on
        // its own, because a permission can be revoked while a menu is already open.
        final PlayerMock operator = this.operator("Opener");
        this.menus.open(operator, MenuHolder.Type.CONFIG, 0);
        final MenuHolder holder = this.holder(operator);

        this.menus.handleClick(player, holder, holder.getEntries().indexOf("kits.yml"), ClickType.LEFT);
        this.server.getScheduler().performTicks(2L);

        assertTrue(this.items().contains("stone 1"),
                "a player without essence.reload reloaded a file: " + this.items());
        assertTrue(this.messages(player).contains("permission"),
                "the refusal should say the node is missing: " + this.messages(player));
    }

    /**
     * A TESTING load skips the metrics wrapper, yet {@code Essence#onCommand} marks every command on it before
     * dispatching, so a test that drives a real command needs a stub that still answers a registry.
     */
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

    private PlayerMock operator(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.reload", true);
        return player;
    }

    private PlayerMock plainPlayer(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        return player;
    }

    private MenuHolder holder(final PlayerMock player) {
        final Inventory top = player.getOpenInventory() == null ? null : player.getOpenInventory().getTopInventory();
        return top != null && top.getHolder() instanceof MenuHolder ? (MenuHolder) top.getHolder() : null;
    }

    private List<String> items() throws Exception {
        return new Kit("probe", this.ess).getItems();
    }

    private void write(final String yaml) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "kits.yml");
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
