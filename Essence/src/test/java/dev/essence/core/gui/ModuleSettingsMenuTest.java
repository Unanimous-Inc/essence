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
import dev.essence.core.holograms.Hologram;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.npcs.Npc;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the per-module settings screens behind the modules list: a right-click on holograms or npcs opens that
 * module's screen, and every edit there writes the module's own file through the store's validated write path.
 *
 * <p>Holograms: create, edit a line, cycle its colour, set a permission, move it to the player and delete it. NPCs:
 * create, set the entity type, name, click command, permission and per-NPC cooldown, then delete it. A write the disk
 * refuses leaves the definition as it was and shows the refusal.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleSettingsMenuTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("modulesWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void everyModuleStartsEnabledWithNoHologramsOrNpcs() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        for (final CoreModule module : CoreModule.values()) {
            config.set("modules." + module.id() + ".enabled", Boolean.TRUE);
        }
        config.save(this.configFile());
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.writeFile(new File(this.ess.getDataFolder(), "holograms.yml"), "holograms: {}\n");
        this.writeFile(new File(this.ess.getDataFolder(), "npcs.yml"), "npcs: {}\n");
        this.ess.getHolograms().reloadConfig();
        this.ess.getNpcs().reloadConfig();
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void aHologramIsCreatedEditedColouredMovedAndDeletedFromTheModulesScreen() {
        final PlayerMock player = this.editor("HoloEditor");
        this.openModuleScreen(player, "holograms");

        this.clickEntry(player, ".create");
        this.answer(player, "probe");
        this.answer(player, "&cHello");
        final Hologram created = this.ess.getHolograms().get("probe");
        assertNotNull(created, "the create prompt did not write a hologram: " + this.messages(player));
        assertEquals("&cHello", created.getLines().get(0), "the first line was not written from the prompt");

        this.clickEntry(player, "probe");
        this.clickEntry(player, "line:0");
        this.answer(player, "&aEdited");
        assertEquals("&aEdited", this.ess.getHolograms().get("probe").getLines().get(0),
                "editing a line through the GUI did not reach holograms.yml: " + this.messages(player));

        this.clickEntry(player, "permission");
        this.answer(player, "essence.holo.probe");
        assertEquals("essence.holo.probe", this.ess.getHolograms().get("probe").getPermission(),
                "the permission prompt did not write the node: " + this.messages(player));

        this.clickEntry(player, "colour");
        this.server.getScheduler().performTicks(1L);
        assertEquals("&bEdited", this.ess.getHolograms().get("probe").getLines().get(0),
                "the colour action did not move the line to the next palette colour: " + this.messages(player));

        this.clickEntry(player, "move");
        this.server.getScheduler().performTicks(1L);
        final Location at = this.ess.getHolograms().get("probe") == null ? null : new Location(
                this.server.getWorld("modulesWorld"),
                this.ess.getHolograms().get("probe").getX(), this.ess.getHolograms().get("probe").getY(),
                this.ess.getHolograms().get("probe").getZ());
        assertNotNull(at, "the hologram disappeared after the move: " + this.messages(player));
        assertEquals(player.getWorld().getName(), this.ess.getHolograms().get("probe").getWorld(),
                "the move did not anchor the hologram in the player's world");
        assertEquals(player.getLocation().getBlockX(), (int) Math.floor(this.ess.getHolograms().get("probe").getX()),
                "the move did not anchor the hologram where the player stands");

        this.clickEntry(player, "delete");
        this.answer(player, "probe");
        assertNull(this.ess.getHolograms().get("probe"),
                "typing the id at the delete prompt did not remove the hologram: " + this.messages(player));
    }

    @Test
    public void aRefusedHologramWriteLeavesTheHologramAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("HoloRefused");
        this.ess.getHolograms().create("locked", player.getLocation(), "&cLocked", "");
        final File file = new File(this.ess.getDataFolder(), "holograms.yml");
        assertTrue(file.setWritable(false), "could not make holograms.yml read-only for the refusal case");
        try {
            this.openModuleScreen(player, "holograms");
            this.clickEntry(player, "locked");
            this.clickEntry(player, "line:0");
            this.answer(player, "&aChanged");
            this.server.getScheduler().performTicks(1L);
            final String said = String.join("\n", this.drain(player));
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            assertEquals("&cLocked", this.ess.getHolograms().get("locked").getLines().get(0),
                    "a refused write still changed the served hologram");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void anNpcIsCreatedAndItsTypeNameCommandPermissionAndCooldownAreEdited() throws Exception {
        final PlayerMock player = this.editor("NpcEditor");
        this.openModuleScreen(player, "npcs");

        this.clickEntry(player, ".create");
        this.answer(player, "guide");
        this.answer(player, "&eGuide");
        final Npc created = this.ess.getNpcs().get("guide");
        assertNotNull(created, "the create prompt did not write an NPC: " + this.messages(player));
        assertEquals("&eGuide", created.getName(), "the NPC name was not written from the prompt");

        this.clickEntry(player, "guide");
        this.clickEntry(player, "type");
        this.answer(player, "ZOMBIE");
        assertEquals("ZOMBIE", this.ess.getNpcs().get("guide").getType(),
                "the type prompt did not write the entity type: " + this.messages(player));

        this.clickEntry(player, "name");
        this.answer(player, "&bGuide2");
        assertEquals("&bGuide2", this.ess.getNpcs().get("guide").getName(),
                "the name prompt did not write the display name: " + this.messages(player));

        this.clickEntry(player, "command");
        this.answer(player, "say hello %player%");
        assertEquals("say hello %player%", this.ess.getNpcs().get("guide").getCommand(),
                "the command prompt did not write the click command: " + this.messages(player));

        this.clickEntry(player, "permission");
        this.answer(player, "essence.npc.probe");
        assertEquals("essence.npc.probe", this.ess.getNpcs().get("guide").getPermission(),
                "the permission prompt did not write the node: " + this.messages(player));

        this.clickEntry(player, "cooldown");
        this.answer(player, "1500");
        this.server.getScheduler().performTicks(1L);
        final String stored = new String(Files.readAllBytes(new File(this.ess.getDataFolder(), "npcs.yml").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(stored.contains("cooldown-ms: 1500"),
                "the cooldown prompt did not write a per-NPC cooldown into npcs.yml: " + stored);

        this.clickEntry(player, "delete");
        this.answer(player, "guide");
        assertNull(this.ess.getNpcs().get("guide"),
                "typing the id at the delete prompt did not remove the NPC: " + this.messages(player));
    }

    @Test
    public void aPlayerWithoutTheModuleAdminNodeCannotOpenItsSettings() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        this.clickEntry(plain, "modules");
        this.rightClickEntry(plain, "holograms");
        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("holograms"),
                "a player without essence.hologram.admin left the modules screen through the holograms entry: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("permission"), "the refusal should name the permission: " + said);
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
        attachment.setPermission("essence.hologram.admin", true);
        attachment.setPermission("essence.npc.admin", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains(".create"),
                "right-clicking " + moduleId + " did not open its settings screen: " + page.getEntries());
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
        this.menus.handleClick(player, holder, index % MenuHolder.PAGE_SIZE, click);
    }

    /** Answers the pending prompt (or the next one of a multi-step prompt) and lets the scheduled write run. */
    private void answer(final PlayerMock player, final String text) {
        assertTrue(this.menus.handleChat(player, text), "the click did not leave a prompt to answer");
        this.server.getScheduler().performTicks(2L);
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

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private void writeFile(final File file, final String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }
}
