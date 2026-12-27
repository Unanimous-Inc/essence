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
package dev.essence.core.death;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.inventory.ItemStack;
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
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockito.Mockito;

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
 * Pins the death module: per-permission keep-XP and keep-inventory, corpse storage in deaths.yml with claim recovery,
 * a refused corpse write keeping the drops, a temporary death ban refusing a join with the remaining time, and the
 * module toggle turning the whole feature off.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class DeathModuleTest {

    private ServerMock server;
    private Essence ess;
    private WorldMock world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void setUp() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("deathworld");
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
    public void resetConfiguration() {
        restoreConfig();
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

    private interface DeathRun {
        void run() throws Exception;
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void asPermitted(final DeathRun body) throws Exception {
        Essence.TESTING = false;
        try {
            body.run();
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock newPlayer(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        player.teleport(this.world.getSpawnLocation());
        return player;
    }

    private PlayerDeathEvent fireDeath(final PlayerMock player, final List<ItemStack> drops) {
        final PlayerDeathEvent event = new PlayerDeathEvent(player, Mockito.mock(DamageSource.class), drops, 0, 100, "died");
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    private File deathsFile() {
        return new File(this.ess.getDataFolder(), "deaths.yml");
    }

    private String deathsText() {
        try {
            return new String(Files.readAllBytes(deathsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("could not read deaths.yml", ex);
        }
    }

    private void restoreConfig() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void writeConfig(final String path, final Object value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write config.yml for " + path, ex);
        }
        this.ess.reload();
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
    }

    @Test
    public void keepPermissionsKeepExperienceAndInventory() throws Exception {
        final PlayerMock player = newPlayer("death_keep");
        grant(player, "essence.death.keepxp", "essence.death.keepinv");
        final List<ItemStack> drops = new ArrayList<>();
        drops.add(new ItemStack(Material.DIAMOND, 1));

        final PlayerDeathEvent event = fireDeathWith(player, drops);

        assertTrue(event.getKeepLevel(), "essence.death.keepxp did not keep the player's level");
        assertEquals(0, event.getDroppedExp(), "essence.death.keepxp still dropped experience");
        assertTrue(event.getKeepInventory(), "essence.death.keepinv did not keep the player's inventory");
        assertTrue(event.getDrops().isEmpty(), "essence.death.keepinv still left the item in the event drops");
    }

    private PlayerDeathEvent fireDeathWith(final PlayerMock player, final List<ItemStack> drops) throws Exception {
        final PlayerDeathEvent[] holder = new PlayerDeathEvent[1];
        asPermitted(() -> holder[0] = fireDeath(player, drops));
        return holder[0];
    }

    @Test
    public void moduleOffStopsKeepPermissionsAndRefusesTheCommand() throws Exception {
        writeConfig("modules.death.enabled", false);
        final PlayerMock player = newPlayer("death_off");
        grant(player, "essence.death", "essence.death.keepxp", "essence.death.keepinv");
        final List<ItemStack> drops = new ArrayList<>();
        drops.add(new ItemStack(Material.DIAMOND, 1));

        final PlayerDeathEvent event = fireDeathWith(player, drops);

        assertFalse(event.getKeepLevel(), "with the death module off essence.death.keepxp still kept the level");
        assertFalse(event.getKeepInventory(), "with the death module off essence.death.keepinv still kept the inventory");
        assertFalse(event.getDrops().isEmpty(), "with the death module off the dropped item vanished");
        final String answer = drainAfter(player, "death status");
        assertTrue(answer.contains("disabled"),
                "with the death module off /death was not refused as disabled: [" + answer + "]");
    }

    @Test
    public void corpseStoresDropsInDeathsYmlAndClaimRestoresThem() throws Exception {
        writeConfig("death.worlds.deathworld.corpse.enabled", true);
        writeConfig("death.worlds.deathworld.ban-seconds", 0);
        final PlayerMock player = newPlayer("death_corpse");
        grant(player, "essence.death", "essence.death.corpse");
        final List<ItemStack> drops = new ArrayList<>();
        drops.add(new ItemStack(Material.DIAMOND_SWORD, 1));

        final PlayerDeathEvent event = fireDeathWith(player, drops);
        assertTrue(event.getDrops().isEmpty(), "the corpse left the item in the event drops to fall on the ground");
        assertTrue(deathsText().contains("deaths:"), "the corpse was not written to deaths.yml: " + deathsText());

        final String claimed = drainAfter(player, "death claim");
        assertTrue(claimed.contains("Claimed") || claimed.contains("received"),
                "claiming the corpse did not answer: [" + claimed + "]");
        assertNotNull(find(player, Material.DIAMOND_SWORD),
                "the claimed corpse did not return the diamond sword to the player's inventory");
    }

    @Test
    public void aSecondDeathBeforeClaimingKeepsTheStoredCorpseAndLeavesTheNewDrops() throws Exception {
        writeConfig("death.worlds.deathworld.corpse.enabled", true);
        writeConfig("death.worlds.deathworld.ban-seconds", 0);
        final PlayerMock player = newPlayer("death_twice");
        grant(player, "essence.death", "essence.death.corpse");
        final List<ItemStack> first = new ArrayList<>();
        first.add(new ItemStack(Material.DIAMOND_SWORD, 1));
        final PlayerDeathEvent firstEvent = fireDeathWith(player, first);
        assertTrue(firstEvent.getDrops().isEmpty(), "the first death did not store its drops in a corpse");
        drainMessages(player);

        final List<ItemStack> second = new ArrayList<>();
        second.add(new ItemStack(Material.GOLD_INGOT, 1));
        final PlayerDeathEvent secondEvent = fireDeathWith(player, second);
        assertFalse(secondEvent.getDrops().isEmpty(),
                "the second death before claiming consumed its drops without storing them, so the gold ingot was lost");
        final String told = drainMessages(player);
        assertTrue(told.toLowerCase().contains("corpse"),
                "the second death was not told the existing corpse was kept: [" + told + "]");

        final String claimed = drainAfter(player, "death claim");
        assertTrue(claimed.contains("Claimed") || claimed.contains("received"),
                "claiming the corpse did not answer: [" + claimed + "]");
        assertNotNull(find(player, Material.DIAMOND_SWORD),
                "the first corpse's sword did not survive a second death before claiming");
    }

    @Test
    public void aRefusedCorpseWriteKeepsTheDrops() throws Exception {
        writeConfig("death.worlds.deathworld.corpse.enabled", true);
        writeConfig("death.worlds.deathworld.ban-seconds", 0);
        final PlayerMock player = newPlayer("death_refused");
        grant(player, "essence.death", "essence.death.corpse");
        final List<ItemStack> drops = new ArrayList<>();
        drops.add(new ItemStack(Material.DIAMOND, 1));
        final File file = deathsFile();
        assertTrue(file.exists() || file.createNewFile(), "could not prepare deaths.yml for the refusal case");
        assertTrue(file.setWritable(false), "could not make deaths.yml read-only for the refusal case");
        try {
            final PlayerDeathEvent event = fireDeathWith(player, drops);
            assertFalse(event.getDrops().isEmpty(),
                    "the refused deaths.yml write still consumed the dropped item from the event");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void deathBanRefusesTheJoinWithTheRemainingTime() throws Exception {
        writeConfig("death.worlds.deathworld.ban-seconds", 30);
        writeConfig("death.worlds.deathworld.corpse.enabled", false);
        final PlayerMock player = newPlayer("death_banned");
        grant(player, "essence.death");
        final List<ItemStack> drops = new ArrayList<>();

        fireDeathWith(player, drops);
        final List<String> kicked = new ArrayList<>();
        final Listener capture = new Listener() {
            @EventHandler
            public void onKick(final PlayerKickEvent event) {
                if (event.getPlayer().getUniqueId().equals(player.getUniqueId())) {
                    kicked.add(event.getLeaveMessage());
                }
            }
        };
        this.server.getPluginManager().registerEvents(capture, this.ess);
        try {
            final PlayerJoinEvent join = new PlayerJoinEvent(player, "death_banned joined");
            asPermitted(() -> this.server.getPluginManager().callEvent(join));
        } finally {
            HandlerList.unregisterAll(capture);
        }

        final String message = kicked.isEmpty() ? "" : plain(kicked.get(0));
        assertTrue(message.contains("30") && message.toLowerCase().contains("ban"),
                "the join was not refused with the remaining death-ban time: [" + message + "]");
    }

    private String drainMessages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return plain(said.toString());
    }

    private String drainAfter(final PlayerMock player, final String command) {
        while (player.nextMessage() != null) {
            // discard earlier messages
        }
        try {
            asPermitted(() -> this.server.dispatchCommand(player, command));
        } catch (final Exception ex) {
            throw new AssertionError("command failed: " + command, ex);
        }
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return plain(said.toString());
    }

    private static ItemStack find(final PlayerMock player, final Material material) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                return item;
            }
        }
        return null;
    }
}
