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
package dev.essence.core.itemfactory;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the item factory module: templates are written to items.yml before they are served, edits and deletes
 * round-trip through the file, give hands the configured item to the target, the menu hides templates the viewer
 * lacks the per-template permission to see, the module toggle refuses the command, and a refused write changes
 * nothing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ItemFactoryModuleTest {

    private static final String EMPTY_TEMPLATES = "templates: {}\n";

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("factory");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    @AfterAll
    public void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetTemplates() {
        writeFile(itemsFile(), EMPTY_TEMPLATES);
        this.ess.reload();
    }

    @AfterEach
    public void clearGrants() {
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        restoreConfig();
        this.ess.reload();
        Essence.TESTING = true;
    }

    private interface FactoryRun {
        void run() throws Exception;
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private void asPermitted(final FactoryRun body) throws Exception {
        Essence.TESTING = false;
        try {
            body.run();
        } finally {
            Essence.TESTING = true;
        }
    }

    private File itemsFile() {
        return new File(this.ess.getDataFolder(), "items.yml");
    }

    private String itemsText() {
        try {
            return new String(Files.readAllBytes(itemsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("could not read items.yml", ex);
        }
    }

    private static void writeFile(final File file, final String text) {
        try {
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file, ex);
        }
    }

    private void restoreConfig() {
        writeBytes(new File(this.ess.getDataFolder(), "config.yml"), this.shippedConfig);
    }

    private static void writeBytes(final File file, final byte[] bytes) {
        try {
            Files.write(file.toPath(), bytes);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore " + file, ex);
        }
    }

    private void disableItemsModule() {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.items.enabled", false);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not disable the items module", ex);
        }
        this.ess.reload();
    }

    private static ItemStack find(final PlayerMock player, final Material material) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                return item;
            }
        }
        return null;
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

    private static boolean glows(final ItemMeta meta) {
        try {
            final Method getter = ItemMeta.class.getMethod("getEnchantmentGlintOverride");
            final Object value = getter.invoke(meta);
            if (Boolean.TRUE.equals(value)) {
                return true;
            }
        } catch (final ReflectiveOperationException ignored) {
            // older server API: the fallback adds a hidden enchantment and HIDE_ENCHANTS
        }
        return meta.hasItemFlag(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
    }

    @Test
    public void createEditAndGiveProducesTheTemplateItem() throws Exception {
        final PlayerMock admin = this.server.addPlayer("factory_admin");
        this.ess.getUser(admin);
        grant(admin, "essence.itemfactory", "essence.itemfactory.admin", "essence.itemfactory.give");
        admin.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));

        asPermitted(() -> {
            send(admin, "itemfactory create blade");
            send(admin, "itemfactory name blade &bBlade");
            send(admin, "itemfactory lore blade &7Forged");
            send(admin, "itemfactory enchant blade sharpness 3");
            send(admin, "itemfactory glow blade true");
            send(admin, "itemfactory unbreakable blade true");
        });

        assertTrue(itemsText().contains("blade"), "the created template is not in items.yml: " + itemsText());

        final PlayerMock target = this.server.addPlayer("factory_target");
        this.ess.getUser(target);
        asPermitted(() -> send(admin, "itemfactory give factory_target blade"));

        final ItemStack received = find(target, Material.DIAMOND_SWORD);
        assertNotNull(received, "the target did not receive the template's diamond sword");
        final ItemMeta meta = received.getItemMeta();
        assertNotNull(meta, "the given template item has no meta");
        assertTrue(plain(meta.getDisplayName()).contains("Blade"),
                "the given item does not carry the template's name: " + meta.getDisplayName());
        assertNotNull(meta.getLore(), "the given item does not carry the template's lore");
        assertTrue(plain(String.join("\n", meta.getLore())).contains("Forged"),
                "the given item's lore does not show the edited line: " + meta.getLore());
        assertEquals(3, meta.getEnchantLevel(Enchantment.getByName("SHARPNESS")),
                "the given item did not carry the template's sharpness enchantment");
        assertTrue(meta.isUnbreakable(), "the given item did not carry the template's unbreakable flag");
        assertTrue(glows(meta), "the given item did not carry the template's glow");
    }

    @Test
    public void aRefusedWriteKeepsTheTemplateOutOfTheStore() throws Exception {
        final PlayerMock admin = this.server.addPlayer("factory_refused");
        this.ess.getUser(admin);
        grant(admin, "essence.itemfactory", "essence.itemfactory.admin", "essence.itemfactory.give");
        admin.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        asPermitted(() -> send(admin, "itemfactory create blade"));

        final File file = itemsFile();
        assertTrue(file.setWritable(false), "could not make items.yml read-only for the refusal case");
        try {
            asPermitted(() -> send(admin, "itemfactory delete blade"));
            final String said = plain(drain(admin));
            assertTrue(said.contains("refused"), "a refused items.yml write did not tell the sender: [" + said + "]");
            assertTrue(itemsText().contains("blade"), "the refused delete still changed items.yml: " + itemsText());
        } finally {
            file.setWritable(true);
        }

        final PlayerMock target = this.server.addPlayer("factory_refused_target");
        this.ess.getUser(target);
        asPermitted(() -> send(admin, "itemfactory give factory_refused_target blade"));
        assertNotNull(find(target, Material.DIAMOND_SWORD),
                "the template was removed from the served store although items.yml refused the write");
    }

    @Test
    public void moduleOffRefusesTheFactoryCommand() throws Exception {
        final PlayerMock admin = this.server.addPlayer("factory_off");
        this.ess.getUser(admin);
        grant(admin, "essence.itemfactory", "essence.itemfactory.admin");
        disableItemsModule();
        drain(admin);

        asPermitted(() -> send(admin, "itemfactory list"));
        final String answer = plain(drain(admin));
        assertTrue(answer.contains("disabled"),
                "with the items module off /itemfactory was not refused as disabled: [" + answer + "]");
    }

    @Test
    public void menuShowsOnlyTemplatesTheViewerHasPermissionToSee() throws Exception {
        final PlayerMock admin = this.server.addPlayer("factory_menu_admin");
        this.ess.getUser(admin);
        grant(admin, "essence.itemfactory", "essence.itemfactory.admin");
        admin.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        asPermitted(() -> send(admin, "itemfactory create blade"));
        admin.getInventory().setItemInMainHand(new ItemStack(Material.STICK));
        asPermitted(() -> send(admin, "itemfactory create wand"));

        final PlayerMock viewer = this.server.addPlayer("factory_viewer");
        this.ess.getUser(viewer);
        grant(viewer, "essence.itemfactory", "essence.itemfactory.template.blade");
        asPermitted(() -> send(viewer, "itemfactory menu"));

        final Inventory menu = viewer.getOpenInventory().getTopInventory();
        assertNotNull(menu, "the viewer's menu did not open on /itemfactory menu");
        boolean sawBlade = false;
        boolean sawWand = false;
        for (final ItemStack item : menu.getContents()) {
            if (item == null) {
                continue;
            }
            if (item.getType() == Material.DIAMOND_SWORD) {
                sawBlade = true;
            }
            if (item.getType() == Material.STICK) {
                sawWand = true;
            }
        }
        assertTrue(sawBlade, "the template the viewer holds the per-template permission for is missing from the menu");
        assertTrue(!sawWand, "a template the viewer lacks the per-template permission for is visible in the menu");
    }

    @Test
    public void createWithMaterialAndDeleteRoundTripTheFile() throws Exception {
        final PlayerMock admin = this.server.addPlayer("factory_roundtrip");
        this.ess.getUser(admin);
        grant(admin, "essence.itemfactory", "essence.itemfactory.admin");
        admin.getInventory().setItemInMainHand(new ItemStack(Material.AIR));

        asPermitted(() -> {
            send(admin, "itemfactory create wand stick");
            assertTrue(itemsText().contains("wand"), "create with an explicit material wrote no wand template");
            send(admin, "itemfactory delete wand");
        });
        assertTrue(!itemsText().contains("wand"), "delete left the wand template in items.yml: " + itemsText());
    }
}
