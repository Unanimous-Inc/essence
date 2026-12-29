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
import dev.essence.core.User;
import dev.essence.core.commands.Commandspawner;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the spawner obtaining paths: the recipe shape and its switch, an unknown material refused with a log line, the
 * shop price lookup, the give command and its tab completion, and both ways the module can take the recipe away.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnerObtainingTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PlayerMock> players = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("obtainingWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readBytes(configFile());
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreConfig() {
        for (final PlayerMock player : this.players) {
            player.disconnect();
        }
        this.players.clear();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void theRecipeRegistersWithItsPatternIngredientsAndResultType() {
        configureRecipe("SKELETON", Arrays.asList("ABA", " C ", "ABA"),
                "A: STONE", "B: IRON_INGOT", "C: DIAMOND");
        this.ess.reload();

        assertTrue(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "the enabled recipe was not registered while the mobstack module was on");
        final Recipe found = this.server.getRecipe(this.ess.getSpawnerObtaining().recipeKey());
        assertNotNull(found, "the server did not serve the recipe the switch asked for");
        assertTrue(found instanceof ShapedRecipe, "the spawner recipe is not a shaped recipe");
        final ShapedRecipe recipe = (ShapedRecipe) found;
        assertArrayEquals(new String[]{"ABA", " C ", "ABA"}, recipe.getShape(),
                "the recipe shape does not match the configured pattern");

        assertEquals(Material.STONE, recipe.getIngredientMap().get('A').getType(),
                "pattern key A did not map to stone");
        assertEquals(Material.IRON_INGOT, recipe.getIngredientMap().get('B').getType(),
                "pattern key B did not map to an iron ingot");
        assertEquals(Material.DIAMOND, recipe.getIngredientMap().get('C').getType(),
                "pattern key C did not map to a diamond");

        final ItemStack result = recipe.getResult();
        final ItemMeta meta = result.getItemMeta();
        assertNotNull(meta, "the recipe result has no item meta");
        assertEquals("SKELETON", meta.getPersistentDataContainer().get(SpawnerBlockListener.TYPE_KEY,
                PersistentDataType.STRING), "the crafted spawner does not carry its mob type");
    }

    @Test
    public void anUnknownMaterialRefusesTheRecipeAndLogsTheKey() {
        configureRecipe("ZOMBIE", Arrays.asList("ABA", "ABA", "ABA"), "A: STONE", "B: NOT_A_REAL_MATERIAL");
        final List<String> warnings = new ArrayList<>();
        final Logger logger = Logger.getLogger(this.ess.getName());
        final Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        try {
            this.ess.reload();
        } finally {
            logger.removeHandler(capture);
        }

        assertFalse(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "a recipe with an unknown material was still registered");
        assertTrue(warnings.stream().anyMatch(line -> line.contains("NOT_A_REAL_MATERIAL")),
                "the unknown material was not named in a warning: " + warnings);
    }

    @Test
    public void theRecipeSwitchOffUnregistersTheRecipe() {
        configureRecipe("ZOMBIE", Arrays.asList("ABA", "ABA", "ABA"), "A: STONE", "B: IRON_INGOT");
        this.ess.reload();
        assertTrue(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "the enabled recipe did not register before the switch was turned off");

        writeConfig("mobstack.spawner.obtaining.recipe.enabled", Boolean.FALSE);
        this.ess.reload();

        assertFalse(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "the recipe switch off left the recipe registered");
    }

    @Test
    public void theModuleSwitchesTheRecipeOff() {
        configureRecipe("ZOMBIE", Arrays.asList("ABA", "ABA", "ABA"), "A: STONE", "B: IRON_INGOT");
        this.ess.reload();
        assertTrue(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "the enabled recipe did not register while the module was on");

        writeConfig("modules.mobstack.enabled", Boolean.FALSE);
        this.ess.reload();

        assertFalse(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "the mobstack module off left the recipe registered");
    }

    @Test
    public void aPatternKeyMissingFromItemsRefusesTheRecipe() {
        configureRecipe("ZOMBIE", Arrays.asList("ABA", "ABA", "ABA"), "A: STONE");
        this.ess.reload();

        assertFalse(this.ess.getSpawnerObtaining().isRecipeRegistered(),
                "a pattern using an unmapped ingredient key was still registered");
    }

    @Test
    public void theGiveCommandRefusesAStackOutsideOneToSixtyFour() {
        final PlayerMock admin = addPlayer("spawner_giver_stack", "essence.spawner", "essence.spawner.admin");
        final PlayerMock target = addPlayer("spawner_receiver_stack");
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(admin, "spawner give " + target.getName() + " zombie 65");
        } finally {
            Essence.TESTING = true;
        }

        assertNull(findSpawner(target), "a stack above 64 was still handed out");
        final String said = drain(admin);
        assertTrue(said.contains("whole stack"),
                "an out-of-range stack did not explain what was refused: " + said);
    }

    @Test
    public void theShopPriceUsesTheBaseAndPerTypeOverride() {
        writeConfig("mobstack.spawner.obtaining.shop.price", 100.5D);
        writeConfig("mobstack.spawner.obtaining.shop.per-type.ZOMBIE", 250.0D);
        this.ess.reload();

        assertEquals(0, this.ess.getSpawnerObtaining().shopPrice(EntityType.ZOMBIE)
                .compareTo(new BigDecimal("250.0")), "the per-type price override was not used");
        assertEquals(0, this.ess.getSpawnerObtaining().shopPrice(EntityType.SKELETON)
                .compareTo(new BigDecimal("100.5")), "a mob without an override did not use the base price");
    }

    @Test
    public void theGiveCommandGivesASpawnerCarryingItsTypeAndOwner() {
        final PlayerMock admin = addPlayer("spawner_giver", "essence.spawner", "essence.spawner.admin");
        final PlayerMock target = addPlayer("spawner_receiver");
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(admin, "spawner give " + target.getName() + " zombie 2");
        } finally {
            Essence.TESTING = true;
        }

        final ItemStack given = findSpawner(target);
        assertNotNull(given, "the give command did not put a spawner in the target's inventory");
        assertEquals(2, given.getAmount(), "the give command did not give the requested stack of two");
        final ItemMeta meta = given.getItemMeta();
        assertNotNull(meta, "the given spawner has no item meta");
        assertEquals("ZOMBIE", meta.getPersistentDataContainer().get(SpawnerBlockListener.TYPE_KEY,
                PersistentDataType.STRING), "the given spawner does not carry its mob type");
        assertEquals(target.getUniqueId().toString(), meta.getPersistentDataContainer().get(
                SpawnerBlockListener.OWNER_KEY, PersistentDataType.STRING),
                "the given spawner does not carry the recipient as owner");
    }

    @Test
    public void theGiveTabCompletionOffersPlayersThenMobs() {
        final PlayerMock admin = addPlayer("spawner_tabber", "essence.spawner", "essence.spawner.admin");
        final PlayerMock target = addPlayer("spawner_tab_target");
        final Commandspawner command = new Commandspawner();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        final User adminUser = this.ess.getUser(admin);
        try {
            final List<String> people = command.tabComplete(this.server, adminUser, "spawner", null,
                    new String[]{"give", target.getName().substring(0, 4)});
            assertTrue(people.contains(target.getName()),
                    "give tab completion did not offer the matching player: " + people);
            final List<String> mobs = command.tabComplete(this.server, adminUser, "spawner", null,
                    new String[]{"give", target.getName(), "zom"});
            assertTrue(mobs.contains("zombie") || mobs.stream().anyMatch(name -> name.equalsIgnoreCase("ZOMBIE")),
                    "give tab completion did not offer the matching mob: " + mobs);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theGiveCommandRefusesWhenTheModuleIsOff() {
        final PlayerMock admin = addPlayer("spawner_giver_off", "essence.spawner", "essence.spawner.admin");
        final PlayerMock target = addPlayer("spawner_receiver_off");
        writeConfig("modules.mobstack.enabled", Boolean.FALSE);
        this.ess.reload();
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(admin, "spawner give " + target.getName() + " zombie");
        } finally {
            Essence.TESTING = true;
        }
        assertNull(findSpawner(target), "the module-off give command still handed out a spawner");
        final String said = drain(admin);
        assertTrue(said.contains("module is off"),
                "the module-off give command did not say the module was off: " + said);
    }

    private ItemStack findSpawner(final PlayerMock player) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.SPAWNER) {
                return item;
            }
        }
        return null;
    }

    private PlayerMock addPlayer(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.players.add(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return player;
    }

    private void configureRecipe(final String type, final List<String> pattern, final String... items) {
        writeConfig("mobstack.spawner.obtaining.recipe.enabled", Boolean.TRUE);
        writeConfig("mobstack.spawner.obtaining.recipe.type", type);
        writeConfig("mobstack.spawner.obtaining.recipe.pattern", pattern);
        for (final String item : items) {
            final String[] parts = item.split(": ", 2);
            writeConfig("mobstack.spawner.obtaining.recipe.items." + parts[0], parts[1]);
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

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            said.append(message).append('\n');
            message = player.nextMessage();
        }
        return said.toString();
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private void restoreConfigFile() {
        try {
            Files.write(configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped config.yml", ex);
        }
    }

    private static byte[] readBytes(final File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read " + file, ex);
        }
    }
}
