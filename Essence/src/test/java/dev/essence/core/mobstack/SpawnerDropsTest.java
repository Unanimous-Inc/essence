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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.api.Economy;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the spawner loot table and its payouts: a mob a spawner block spawned drops the table in
 * {@code mobstack.spawner.drops.<TYPE>} instead of or beside its vanilla drops, an entry naming an unknown material is
 * refused with a warning while the rest of the table rolls, the killer is paid the configured money, the death drops
 * the configured experience, {@code keep-on-ground: false} puts the drops in the killer's inventory, and a switched-off
 * module leaves the vanilla death alone.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnerDropsTest {

    private static final NamespacedKey OWNER_KEY = new NamespacedKey("essence", "spawner-owner");
    private static final NamespacedKey TYPE_KEY = new NamespacedKey("essence", "spawner-type");

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<LogRecord> warnings = new ArrayList<>();
    private Logger logger;
    private Handler handler;
    private int nextX = 80;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("dropworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
        this.logger = Logger.getLogger(this.ess.getName());
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        this.logger.addHandler(this.handler);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        this.logger.removeHandler(this.handler);
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        this.warnings.clear();
        for (final Entity entity : new ArrayList<>(this.world.getEntities())) {
            if (!(entity instanceof PlayerMock)) {
                entity.remove();
            }
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void theLootTableReplacesTheVanillaDrops() {
        writeConfig("mobstack.spawner.drops.mode", "replace");
        writeConfig("mobstack.spawner.drops.ZOMBIE", Arrays.asList("DIAMOND:2:100"));
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_replace");

        final EntityDeathEvent death = this.killSpawnerMob(killer);

        assertEquals(1, death.getDrops().size(), "the replace table did not leave one stacked drop: "
                + describe(death.getDrops()));
        assertEquals(Material.DIAMOND, death.getDrops().get(0).getType(),
                "the replaced table dropped the wrong material: " + describe(death.getDrops()));
        assertEquals(2, death.getDrops().get(0).getAmount(),
                "the table entry's count was not the dropped amount: " + describe(death.getDrops()));
    }

    @Test
    public void theAddModeKeepsTheVanillaDrops() {
        writeConfig("mobstack.spawner.drops.mode", "add");
        writeConfig("mobstack.spawner.drops.ZOMBIE", Arrays.asList("EMERALD:1:100"));
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_add");

        final EntityDeathEvent death = this.killSpawnerMob(killer);

        final List<String> dropped = describe(death.getDrops());
        assertTrue(dropped.contains("ROTTEN_FLESHx1"), "the add mode dropped the vanilla flesh: " + dropped);
        assertTrue(dropped.contains("EMERALDx1"), "the add mode did not add the table's emerald: " + dropped);
    }

    @Test
    public void anUnknownMaterialIsRefusedAndTheRestOfTheTableRolls() {
        writeConfig("mobstack.spawner.drops.ZOMBIE", Arrays.asList("NOT_A_MATERIAL:1:100", "GOLD_INGOT:1:100"));
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_unknown");

        final EntityDeathEvent death = this.killSpawnerMob(killer);

        assertTrue(describe(death.getDrops()).contains("GOLD_INGOTx1"),
                "the entry beside the refused one did not roll: " + describe(death.getDrops()));
        assertEquals(1, death.getDrops().size(), "the refused entry still dropped something: "
                + describe(death.getDrops()));
        assertTrue(this.warned("NOT_A_MATERIAL"), "no warning named the unknown material: " + this.warningText());
    }

    @Test
    public void theKillerIsPaidMoneyPerKill() throws Exception {
        writeConfig("mobstack.spawner.economy.money-per-kill.ZOMBIE", 5.0D);
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_money");
        Economy.setMoney(killer.getName(), 0.0D);

        this.killSpawnerMob(killer);

        assertEquals(5.0D, Economy.getMoney(killer.getName()), 0.001D,
                "the killer was not paid the configured money per kill");
    }

    @Test
    public void theDeathDropsTheConfiguredExperience() {
        writeConfig("mobstack.spawner.economy.xp.ZOMBIE", 25);
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_xp");

        final EntityDeathEvent death = this.killSpawnerMob(killer);

        assertEquals(25, death.getDroppedExp(), "the spawner mob did not drop the configured experience");
    }

    @Test
    public void keepOnGroundFalsePutsTheDropsInTheKillerInventory() {
        writeConfig("mobstack.spawner.drops.keep-on-ground", Boolean.FALSE);
        writeConfig("mobstack.spawner.drops.ZOMBIE", Arrays.asList("IRON_INGOT:3:100"));
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_inventory");

        final EntityDeathEvent death = this.killSpawnerMob(killer);

        assertTrue(death.getDrops().isEmpty(),
                "keep-on-ground false still left the drops on the ground: " + describe(death.getDrops()));
        int held = 0;
        for (final ItemStack item : killer.getInventory().getContents()) {
            if (item != null && item.getType() == Material.IRON_INGOT) {
                held += item.getAmount();
            }
        }
        assertEquals(3, held, "keep-on-ground false did not put the rolled ingots in the killer's inventory");
    }

    @Test
    public void aMobNoSpawnerSpawnedKeepsItsVanillaDrops() {
        writeConfig("mobstack.spawner.drops.ZOMBIE", Arrays.asList("DIAMOND:1:100"));
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_wild");
        final Zombie wild = (Zombie) this.world.spawnEntity(new Location(this.world, 40, 64, 40), EntityType.ZOMBIE);
        wild.setKiller(killer);

        final EntityDeathEvent death = this.die(wild);

        assertEquals(1, death.getDrops().size(), "a wild zombie's death was given the spawner table: "
                + describe(death.getDrops()));
        assertEquals(Material.ROTTEN_FLESH, death.getDrops().get(0).getType(),
                "a wild zombie lost its vanilla drop: " + describe(death.getDrops()));
    }

    @Test
    public void aSwitchedOffModuleLeavesTheDeathAlone() throws Exception {
        writeConfig("mobstack.spawner.drops.ZOMBIE", Arrays.asList("DIAMOND:1:100"));
        writeConfig("mobstack.spawner.economy.money-per-kill.ZOMBIE", 5.0D);
        this.ess.reload();
        final PlayerMock killer = this.server.addPlayer("drops_off");
        Economy.setMoney(killer.getName(), 0.0D);
        final Zombie marked = this.spawnerZombie(killer);
        marked.setKiller(killer);
        writeConfig("modules.mobstack.enabled", Boolean.FALSE);
        this.ess.reload();

        final EntityDeathEvent death = this.die(marked);

        assertEquals(1, death.getDrops().size(), "a switched-off module still rolled the spawner table: "
                + describe(death.getDrops()));
        assertEquals(Material.ROTTEN_FLESH, death.getDrops().get(0).getType(),
                "a switched-off module still replaced the vanilla drop: " + describe(death.getDrops()));
        assertEquals(0.0D, Economy.getMoney(killer.getName()), 0.001D,
                "a switched-off module still paid the kill");
    }

    private EntityDeathEvent killSpawnerMob(final PlayerMock killer) {
        final Zombie zombie = this.spawnerZombie(killer);
        zombie.setKiller(killer);
        return this.die(zombie);
    }

    private Zombie spawnerZombie(final PlayerMock placer) {
        final int x = this.nextX;
        this.nextX += 20;
        final Block block = this.world.getBlockAt(x, 64, 80);
        block.setType(Material.SPAWNER);
        this.world.loadChunk(x >> 4, 80 >> 4);
        writeConfig("mobstack.radius", 0.0D);
        this.ess.reload();
        final Block against = this.world.getBlockAt(x, 63, 80);
        against.setType(Material.STONE);
        placer.addAttachment(this.ess, SpawnerAccess.PLACE, true);
        final BlockPlaceEvent place = new BlockPlaceEvent(block, against.getState(), against,
                spawnerItem(), placer, true, EquipmentSlot.HAND);
        Essence.TESTING = false;
        try {
            new SpawnerBlockListener(this.ess).onPlace(place);
        } finally {
            Essence.TESTING = true;
        }
        this.ess.getSpawnerRunner().run(1000L);
        for (final Zombie zombie : this.world.getEntitiesByClass(Zombie.class)) {
            return zombie;
        }
        throw new AssertionError("the spawner did not spawn a zombie: "
                + this.world.getEntities().size() + " entities in the world");
    }

    private EntityDeathEvent die(final Zombie zombie) {
        final List<ItemStack> vanilla = new ArrayList<>();
        vanilla.add(new ItemStack(Material.ROTTEN_FLESH));
        final EntityDeathEvent death = new EntityDeathEvent(zombie,
                DamageSource.builder(DamageType.GENERIC).build(), vanilla, 5);
        this.server.getPluginManager().callEvent(death);
        return death;
    }

    private ItemStack spawnerItem() {
        final ItemStack item = new ItemStack(Material.SPAWNER);
        final ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(TYPE_KEY, PersistentDataType.STRING, EntityType.ZOMBIE.name());
        meta.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING, "drops-owner");
        item.setItemMeta(meta);
        return item;
    }

    private static List<String> describe(final List<ItemStack> drops) {
        final List<String> names = new ArrayList<>();
        for (final ItemStack item : drops) {
            names.add(item.getType().name() + "x" + item.getAmount());
        }
        return names;
    }

    private boolean warned(final String text) {
        for (final LogRecord record : this.warnings) {
            if (String.valueOf(record.getMessage()).contains(text)) {
                return true;
            }
        }
        return false;
    }

    private String warningText() {
        final StringBuilder builder = new StringBuilder();
        for (final LogRecord record : this.warnings) {
            builder.append(record.getMessage()).append('\n');
        }
        return builder.toString();
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(configFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped config.yml", ex);
        }
    }

    private void writeConfig(final String path, final Object value) {
        final File file = configFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + path + " into config.yml", ex);
        }
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }
}
