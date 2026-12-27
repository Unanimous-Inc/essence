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
package dev.essence.core.crates;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the crates module: keys are issued with {@code /crates give}, a preview GUI lists each drop with its chance,
 * a key opens a bound crate block with the opening animation and delivers the weighted reward, and
 * {@code modules.crates.enabled} refuses the command and stops the block listener.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CratesModuleTest {

    private static final String CRATES_FILE = "crates:\n"
            + "  test_crate:\n"
            + "    display-name: '&aTest Crate'\n"
            + "    key:\n"
            + "      material: TRIPWIRE_HOOK\n"
            + "      name: '&aTest Crate Key'\n"
            + "    loot:\n"
            + "      - material: DIAMOND\n"
            + "        amount: 3\n"
            + "        weight: 1\n"
            + "        name: '&bDiamond'\n"
            + "      - material: GOLD_INGOT\n"
            + "        amount: 2\n"
            + "        weight: 3\n"
            + "        name: '&6Gold Ingot'\n"
            + "blocks:\n"
            + "  - world: crates\n"
            + "    x: 4\n"
            + "    y: 64\n"
            + "    z: 4\n"
            + "    crate: test_crate\n";

    private static final String SINGLE_LOOT_CRATES = "crates:\n"
            + "  test_crate:\n"
            + "    display-name: '&aTest Crate'\n"
            + "    key:\n"
            + "      material: TRIPWIRE_HOOK\n"
            + "      name: '&aTest Crate Key'\n"
            + "    loot:\n"
            + "      - material: DIAMOND\n"
            + "        amount: 3\n"
            + "        weight: 1\n"
            + "        name: '&bDiamond'\n"
            + "blocks:\n"
            + "  - world: crates\n"
            + "    x: 4\n"
            + "    y: 64\n"
            + "    z: 4\n"
            + "    crate: test_crate\n";

    private ServerMock server;
    private Essence ess;
    private WorldMock world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("crates");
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
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.closeInventory();
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        try {
            Files.deleteIfExists(cratesFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear crates.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void giveIssuesCrateKeysToAPlayer() {
        final PlayerMock staff = this.server.addPlayer("crate_staff");
        final PlayerMock target = this.server.addPlayer("crate_target");
        this.ess.getUser(staff);
        this.ess.getUser(target);
        grant(staff, "essence.crates", "essence.crates.give");
        writeCratesFile(CRATES_FILE);
        this.ess.reload();
        drain(staff);
        drain(target);

        Essence.TESTING = false;
        try {
            send(staff, "crates give crate_target test_crate 2");
            final String said = plain(drain(staff));
            assertTrue(said.contains("Gave") && said.contains("Test Crate") && said.contains("2"),
                    "staff were not told the keys were given: [" + said + "]");
            final int keys = countKeys(target);
            assertEquals(2, keys, "target received " + keys + " crate keys instead of 2: [" + said + "]");
            final String received = plain(drain(target));
            assertTrue(received.contains("Test Crate"),
                    "the player was not told which crate the keys are for: [" + received + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void previewShowsLootWithItsChance() {
        final PlayerMock player = this.server.addPlayer("crate_preview");
        this.ess.getUser(player);
        grant(player, "essence.crates", "essence.crates.preview");
        writeCratesFile(CRATES_FILE);
        this.ess.reload();
        drain(player);

        Essence.TESTING = false;
        try {
            send(player, "crates preview test_crate");
            assertNotNull(player.getOpenInventory(), "the preview command opened no inventory for the player");
            final Inventory top = player.getOpenInventory().getTopInventory();
            ItemStack diamond = null;
            for (final ItemStack item : top.getContents()) {
                if (item != null && item.getType() == Material.DIAMOND) {
                    diamond = item;
                    break;
                }
            }
            assertNotNull(diamond, "the preview did not show the crate's DIAMOND drop");
            final List<String> lore = diamond.getItemMeta() == null ? null : diamond.getItemMeta().getLore();
            final String joined = lore == null ? "" : String.join(" ", lore);
            assertTrue(plain(joined).contains("25.0%"),
                    "the preview did not show the DIAMOND drop's 1-in-4 chance: [" + plain(joined) + "]");
            player.closeInventory();
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aKeyOpensABoundCrateBlockAndDeliversTheReward() {
        final PlayerMock player = this.server.addPlayer("crate_opener");
        final PlayerMock staff = this.server.addPlayer("crate_opener_staff");
        this.ess.getUser(player);
        this.ess.getUser(staff);
        grant(player, "essence.crates", "essence.crates.open");
        grant(staff, "essence.crates", "essence.crates.give");
        writeCratesFile(SINGLE_LOOT_CRATES);
        this.ess.reload();
        final Block block = this.world.getBlockAt(4, 64, 4);
        block.setType(Material.CHEST);
        drain(player);
        drain(staff);

        Essence.TESTING = false;
        try {
            send(staff, "crates give crate_opener test_crate 1");
            drain(staff);
            drain(player);
            final ItemStack key = equipKey(player);
            assertEquals(Material.TRIPWIRE_HOOK, key.getType(),
                    "the /crates give key was not a TRIPWIRE_HOOK: " + key);
            assertNotNull(key.getItemMeta(), "the issued key carries no metadata");
            final PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, key, block,
                    BlockFace.UP, EquipmentSlot.HAND);
            this.server.getPluginManager().callEvent(event);

            assertTrue(event.isCancelled(), "right-clicking a crate block was not cancelled by the crates listener");
            final ItemStack after = player.getInventory().getItemInMainHand();
            assertTrue(after == null || after.getType() == Material.AIR || after.getAmount() == 0,
                    "the key was not consumed by the opening: " + after);
            final String title = plain(player.getOpenInventory().getTitle());
            assertTrue(title.contains("Test Crate"),
                    "the opening animation did not open its crate inventory: [" + title + "]");

            this.server.getScheduler().performTicks(25);
            final String said = plain(drain(player));
            assertTrue(said.contains("opened") && said.contains("Test Crate"),
                    "the opener was not told what they received: [" + said + "]");
            final int diamonds = countMaterial(player, Material.DIAMOND);
            assertTrue(diamonds >= 3, "the reward (3 diamonds for a roll of the single diamond slice) was not given: "
                    + diamonds + " diamonds in the inventory");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aCrateBlockWithoutAKeySaysWhatItNeeds() {
        final PlayerMock player = this.server.addPlayer("crate_nokey");
        this.ess.getUser(player);
        grant(player, "essence.crates", "essence.crates.open");
        writeCratesFile(CRATES_FILE);
        this.ess.reload();
        final Block block = this.world.getBlockAt(4, 64, 4);
        block.setType(Material.CHEST);
        drain(player);

        Essence.TESTING = false;
        try {
            final PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, block,
                    BlockFace.UP, EquipmentSlot.HAND);
            this.server.getPluginManager().callEvent(event);
            assertTrue(event.isCancelled(), "right-clicking a crate block without a key was not cancelled");
            final String said = plain(drain(player));
            assertTrue(said.toLowerCase().contains("key") && said.contains("Test Crate"),
                    "the player was not told the crate needs a key: [" + said + "]");
            assertFalse(countMaterial(player, Material.DIAMOND) > 0,
                    "a crate block without a key still handed out a reward");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandAndTheBlockListener() {
        final PlayerMock player = this.server.addPlayer("crate_off");
        final PlayerMock staff = this.server.addPlayer("crate_off_staff");
        this.ess.getUser(player);
        this.ess.getUser(staff);
        grant(player, "essence.crates", "essence.crates.open");
        grant(staff, "essence.crates", "essence.crates.give");
        writeCratesFile(CRATES_FILE);
        writeModuleEnabled("crates", false);
        this.ess.reload();
        final Block block = this.world.getBlockAt(4, 64, 4);
        block.setType(Material.CHEST);
        drain(player);
        drain(staff);

        Essence.TESTING = false;
        try {
            send(staff, "crates give crate_off test_crate 1");
            final String refusal = plain(drain(staff));
            assertTrue(refusal.contains("disabled"),
                    "with the crates module off /crates give was not refused as disabled: [" + refusal + "]");
            assertEquals(0, countMaterial(player, Material.TRIPWIRE_HOOK),
                    "with the crates module off /crates give still issued a key");

            final ItemStack key = new ItemStack(Material.TRIPWIRE_HOOK);
            player.getInventory().setItemInMainHand(key);
            final PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, key, block,
                    BlockFace.UP, EquipmentSlot.HAND);
            this.server.getPluginManager().callEvent(event);
            final ItemStack after = player.getInventory().getItemInMainHand();
            assertTrue(after != null && after.getAmount() == 1,
                    "with the crates module off the block listener still consumed the key");
            assertFalse(countMaterial(player, Material.DIAMOND) > 0,
                    "with the crates module off the block listener still handed out a reward");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anUnknownCrateIsRefusedByName() {
        final PlayerMock player = this.server.addPlayer("crate_unknown");
        this.ess.getUser(player);
        grant(player, "essence.crates", "essence.crates.preview");
        writeCratesFile(CRATES_FILE);
        this.ess.reload();
        drain(player);

        Essence.TESTING = false;
        try {
            send(player, "crates preview no_such_crate");
            final String said = plain(drain(player));
            assertTrue(said.contains("no_such_crate"),
                    "an unknown crate was not named in the refusal: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theConsoleCannotPreviewACrate() {
        writeCratesFile(CRATES_FILE);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(this.server.getConsoleSender(), "crates preview test_crate");
            final String said = plain(this.server.getConsoleSender().nextMessage());
            assertTrue(said.contains("Console"),
                    "the console was not told previewing is player-only: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    private static ItemStack equipKey(final PlayerMock player) {
        final ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            final ItemStack item = contents[i];
            if (item != null && item.getType() == Material.TRIPWIRE_HOOK) {
                player.getInventory().setItem(i, null);
                player.getInventory().setItemInMainHand(item);
                return item;
            }
        }
        throw new AssertionError("no crate key was found in the opener's inventory");
    }

    private int countKeys(final PlayerMock player) {
        int keys = 0;
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item == null || item.getType() != Material.TRIPWIRE_HOOK) {
                continue;
            }
            final ItemMeta meta = item.getItemMeta();
            if (meta != null && meta.hasDisplayName() && plain(meta.getDisplayName()).contains("Test Crate Key")) {
                keys += item.getAmount();
            }
        }
        return keys;
    }

    private static int countMaterial(final PlayerMock player, final Material material) {
        int count = 0;
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                count += item.getAmount();
            }
        }
        return count;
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

    private File cratesFile() {
        return new File(this.ess.getDataFolder(), "crates.yml");
    }

    private void writeCratesFile(final String yaml) {
        try {
            Files.write(cratesFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write crates.yml for the case", ex);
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
