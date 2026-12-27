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
package dev.essence.core.enchants;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Arrow;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.util.Vector;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the custom enchantments module: definitions in {@code enchants.yml} list through {@code /customenchants},
 * {@code give} issues an enchanted book whose lore shows the enchant and level, {@code apply} stamps the held item,
 * a hit, bow shot or block break fires only the matching trigger's effects, {@code modules.enchants.enabled: false}
 * refuses the command and stops the listener, and a refused chance write changes nothing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EnchantsModuleTest {

    private static final String ENCHANTS_FILE = "enchants:\n"
            + "  inferno:\n"
            + "    display-name: '&cInferno'\n"
            + "    trigger: hit\n"
            + "    chance: 100\n"
            + "    max-level: 3\n"
            + "    effects:\n"
            + "      - type: damage\n"
            + "        amount: 2\n"
            + "  prospector:\n"
            + "    display-name: '&aProspector'\n"
            + "    trigger: block-break\n"
            + "    chance: 100\n"
            + "    max-level: 2\n"
            + "    effects:\n"
            + "      - type: exp\n"
            + "        amount: 5\n"
            + "  marksman:\n"
            + "    display-name: '&bMarksman'\n"
            + "    trigger: bow-shot\n"
            + "    chance: 100\n"
            + "    max-level: 2\n"
            + "    effects:\n"
            + "      - type: damage\n"
            + "        amount: 3\n";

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
        this.world = this.server.addSimpleWorld("enchants");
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
        final File file = enchantsFile();
        if (file.exists()) {
            file.setWritable(true);
        }
        try {
            Files.deleteIfExists(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear enchants.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void listShowsTheConfiguredEnchantments() {
        final PlayerMock player = this.server.addPlayer("enchant_list");
        this.ess.getUser(player);
        grant(player, "essence.customenchants");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        drain(player);

        Essence.TESTING = false;
        try {
            send(player, "customenchants");
            final String said = plain(drain(player));
            assertTrue(said.contains("inferno") && said.contains("prospector"),
                    "the list did not name the configured enchantments: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void giveIssuesAnEnchantedBookWithItsLoreAndLevel() {
        final PlayerMock staff = this.server.addPlayer("enchant_staff");
        final PlayerMock target = this.server.addPlayer("enchant_target");
        this.ess.getUser(staff);
        this.ess.getUser(target);
        grant(staff, "essence.customenchants", "essence.enchants.give");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        drain(staff);
        drain(target);

        Essence.TESTING = false;
        try {
            send(staff, "customenchants give enchant_target inferno 2");
            final String said = plain(drain(staff));
            assertTrue(said.contains("Inferno"),
                    "the sender was not told which enchantment was given: [" + said + "]");
            final List<String> lore = bookLore(target);
            assertNotNull(lore, "the target received no enchanted book");
            final String joined = plain(String.join("\n", lore));
            assertTrue(joined.contains("Inferno") && joined.contains("II"),
                    "the book's lore did not show Inferno II: [" + joined + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void applyingAnEnchantToAHeldItemShowsInLoreAndTriggersOnHit() {
        final PlayerMock attacker = this.server.addPlayer("enchant_attacker");
        final PlayerMock victim = this.server.addPlayer("enchant_victim");
        this.ess.getUser(attacker);
        this.ess.getUser(victim);
        grant(attacker, "essence.customenchants", "essence.enchants.apply");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        final ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        attacker.getInventory().setItemInMainHand(sword);
        drain(attacker);

        Essence.TESTING = false;
        try {
            send(attacker, "customenchants apply inferno 1");
            final String said = plain(drain(attacker));
            assertTrue(said.contains("Inferno"),
                    "the apply reply did not name the enchantment: [" + said + "]");
            final List<String> lore = loreOf(attacker.getInventory().getItemInMainHand());
            assertNotNull(lore, "applying the enchantment wrote no lore on the sword");
            assertTrue(plain(String.join("\n", lore)).contains("Inferno"),
                    "the sword's lore does not show the enchantment: [" + plain(String.join("\n", lore)) + "]");

            victim.setHealth(20.0D);
            final EntityDamageByEntityEvent hit = new EntityDamageByEntityEvent(attacker, victim,
                    EntityDamageEvent.DamageCause.ENTITY_ATTACK, 5.0D);
            this.server.getPluginManager().callEvent(hit);
            assertTrue(victim.getHealth() <= 18.0D,
                    "the hit-triggered Inferno did not deal its 2 damage: victim health " + victim.getHealth());

            final int expBefore = attacker.getTotalExperience();
            final Block block = this.world.getBlockAt(1, 64, 1);
            block.setType(Material.STONE);
            this.server.getPluginManager().callEvent(new BlockBreakEvent(block, attacker));
            assertEquals(expBefore, attacker.getTotalExperience(),
                    "a hit-triggered enchantment also fired on block break");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aBlockBreakEnchantFiresOnlyOnBlockBreak() {
        final PlayerMock player = this.server.addPlayer("enchant_miner");
        final PlayerMock victim = this.server.addPlayer("enchant_miner_victim");
        this.ess.getUser(player);
        this.ess.getUser(victim);
        grant(player, "essence.customenchants", "essence.enchants.apply", "essence.build.break.STONE");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        player.getInventory().setItemInMainHand(new ItemStack(Material.IRON_PICKAXE));
        drain(player);

        Essence.TESTING = false;
        try {
            send(player, "customenchants apply prospector 1");
            drain(player);
            final int expBefore = player.getTotalExperience();
            final Block block = this.world.getBlockAt(2, 64, 2);
            block.setType(Material.STONE);
            this.server.getPluginManager().callEvent(new BlockBreakEvent(block, player));
            assertTrue(player.getTotalExperience() >= expBefore + 5,
                    "the block-break Prospector did not give its 5 exp: before " + expBefore + ", after "
                            + player.getTotalExperience());

            victim.setHealth(20.0D);
            final EntityDamageByEntityEvent hit = new EntityDamageByEntityEvent(player, victim,
                    EntityDamageEvent.DamageCause.ENTITY_ATTACK, 5.0D);
            this.server.getPluginManager().callEvent(hit);
            assertEquals(20.0D, victim.getHealth(),
                    "a block-break enchantment also fired on a hit: victim health " + victim.getHealth());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aBowShotEnchantFiresFromAnArrow() {
        final PlayerMock shooter = this.server.addPlayer("enchant_shooter");
        final PlayerMock victim = this.server.addPlayer("enchant_shot_victim");
        this.ess.getUser(shooter);
        this.ess.getUser(victim);
        grant(shooter, "essence.customenchants", "essence.enchants.apply");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        shooter.getInventory().setItemInMainHand(new ItemStack(Material.BOW));
        drain(shooter);

        Essence.TESTING = false;
        try {
            send(shooter, "customenchants apply marksman 1");
            drain(shooter);
            final Arrow arrow = this.world.spawnArrow(shooter.getLocation(), new Vector(0, 1, 0), 1.0F, 0.0F);
            arrow.setShooter(shooter);
            victim.setHealth(20.0D);
            final EntityDamageByEntityEvent shot = new EntityDamageByEntityEvent(arrow, victim,
                    EntityDamageEvent.DamageCause.PROJECTILE, 5.0D);
            this.server.getPluginManager().callEvent(shot);
            assertTrue(victim.getHealth() <= 17.0D,
                    "the bow-shot-triggered Marksman did not deal its 3 damage: victim health "
                            + victim.getHealth());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandAndStopsTheListener() {
        final PlayerMock staff = this.server.addPlayer("enchant_off_staff");
        final PlayerMock player = this.server.addPlayer("enchant_off_player");
        final PlayerMock victim = this.server.addPlayer("enchant_off_victim");
        this.ess.getUser(staff);
        this.ess.getUser(player);
        this.ess.getUser(victim);
        grant(staff, "essence.customenchants", "essence.enchants.give");
        grant(player, "essence.customenchants", "essence.enchants.apply");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        drain(staff);
        drain(player);

        Essence.TESTING = false;
        try {
            send(player, "customenchants apply inferno 1");
            drain(player);
        } finally {
            Essence.TESTING = true;
        }
        writeModuleEnabled("enchants", false);
        this.ess.reload();
        drain(staff);
        drain(player);

        Essence.TESTING = false;
        try {
            send(staff, "customenchants give enchant_off_player inferno 1");
            final String refusal = plain(drain(staff));
            assertTrue(refusal.contains("disabled"),
                    "with the enchants module off /customenchants give was not refused as disabled: ["
                            + refusal + "]");
            victim.setHealth(20.0D);
            final EntityDamageByEntityEvent hit = new EntityDamageByEntityEvent(player, victim,
                    EntityDamageEvent.DamageCause.ENTITY_ATTACK, 5.0D);
            this.server.getPluginManager().callEvent(hit);
            assertEquals(20.0D, victim.getHealth(),
                    "with the enchants module off the listener still applied Inferno: victim health "
                            + victim.getHealth());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedChanceWriteNamesTheEnchantAndChangesNothing() {
        final PlayerMock staff = this.server.addPlayer("enchant_admin");
        this.ess.getUser(staff);
        grant(staff, "essence.customenchants", "essence.enchants.admin");
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        drain(staff);
        final File file = enchantsFile();
        assertTrue(file.setWritable(false), "could not make enchants.yml read-only for the refusal case");

        Essence.TESTING = false;
        try {
            send(staff, "customenchants set inferno 25");
            final String said = plain(drain(staff));
            assertTrue(said.contains("Inferno") && said.contains("refused"),
                    "a refused chance write did not name the enchantment and the refusal: [" + said + "]");
            file.setWritable(true);
            final String stored = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(stored.contains("chance: 100"),
                    "the refused write still changed the chance on disk: [" + stored + "]");
        } catch (final IOException ex) {
            throw new AssertionError("could not read enchants.yml after the refused write", ex);
        } finally {
            file.setWritable(true);
            Essence.TESTING = true;
        }
    }

    private List<String> bookLore(final PlayerMock player) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.ENCHANTED_BOOK) {
                return loreOf(item);
            }
        }
        return null;
    }

    private static List<String> loreOf(final ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return null;
        }
        final ItemMeta meta = item.getItemMeta();
        return meta == null ? null : meta.getLore();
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

    private File enchantsFile() {
        return new File(this.ess.getDataFolder(), "enchants.yml");
    }

    private void writeEnchantsFile(final String yaml) {
        try {
            Files.write(enchantsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write enchants.yml for the case", ex);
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
