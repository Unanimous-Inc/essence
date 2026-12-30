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
import dev.essence.core.Settings;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The ways a spawner item is obtained: a configurable shaped recipe, a shop price lookup and the item builder shared
 * with the admin give command.
 */
public final class SpawnerObtaining {

    private static final String RECIPE_ROOT = "mobstack.spawner.obtaining.recipe";
    private static final String SHOP_ROOT = "mobstack.spawner.obtaining.shop";
    private static final String RECIPE_KEY_NAME = "spawner";
    private static final String DEFAULT_TYPE = "PIG";
    private static final double DEFAULT_SHOP_PRICE = 0.0D;

    private final Essence ess;
    private NamespacedKey recipeKey;
    private boolean recipeRegistered;

    /**
     * Binds the obtaining settings to the plugin.
     *
     * @param ess the plugin
     */
    public SpawnerObtaining(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Registers or unregisters the spawner recipe to match the module switch and the recipe switch.
     *
     * @param moduleEnabled whether the mobstack module is on
     */
    public void apply(final boolean moduleEnabled) {
        this.unregister();
        if (!moduleEnabled || !config().getBoolean(RECIPE_ROOT + ".enabled", false)) {
            return;
        }
        final NamespacedKey key = new NamespacedKey(this.ess, RECIPE_KEY_NAME);
        final ShapedRecipe recipe = this.buildRecipe(key);
        if (recipe == null) {
            return;
        }
        Bukkit.addRecipe(recipe);
        this.recipeKey = key;
        this.recipeRegistered = true;
    }

    /** Whether the spawner recipe is currently registered with the server. */
    public boolean isRecipeRegistered() {
        return this.recipeRegistered;
    }

    /** The key of the spawner recipe, or null when none has been built. */
    public NamespacedKey recipeKey() {
        return this.recipeKey;
    }

    private void unregister() {
        if (this.recipeRegistered && this.recipeKey != null) {
            Bukkit.removeRecipe(this.recipeKey);
            this.recipeRegistered = false;
        }
    }

    private ShapedRecipe buildRecipe(final NamespacedKey key) {
        final EssenceConfiguration config = config();
        final List<String> pattern = new ArrayList<>();
        for (final String row : config.getList(RECIPE_ROOT + ".pattern", String.class)) {
            if (row == null || row.isEmpty() || row.length() > 3) {
                this.refuse("pattern rows must hold one to three ingredient keys, found '" + row + "'");
                return null;
            }
            pattern.add(row.toUpperCase(Locale.ENGLISH));
        }
        if (pattern.isEmpty() || pattern.size() > 3) {
            this.refuse("pattern must have one to three rows");
            return null;
        }
        final int width = pattern.get(0).length();
        for (final String row : pattern) {
            if (row.length() != width) {
                this.refuse("pattern rows must all be the same length");
                return null;
            }
        }
        final Map<String, String> items = config.getStringMap(RECIPE_ROOT + ".items");
        if (items.isEmpty()) {
            this.refuse("items must map every pattern key to a material");
            return null;
        }
        final Map<Character, Material> ingredients = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : items.entrySet()) {
            if (entry.getKey() == null || entry.getKey().length() != 1) {
                this.refuse("items keys must be one character, found '" + entry.getKey() + "'");
                return null;
            }
            final String raw = entry.getValue() == null ? "" : entry.getValue().trim();
            final Material material = Material.matchMaterial(raw);
            if (material == null || material.isAir()) {
                this.refuse("items." + entry.getKey() + " names unknown material '" + raw + "'");
                return null;
            }
            ingredients.put(entry.getKey().toUpperCase(Locale.ENGLISH).charAt(0), material);
        }
        for (final String row : pattern) {
            for (final char slot : row.toCharArray()) {
                if (slot != ' ' && !ingredients.containsKey(slot)) {
                    this.refuse("pattern key '" + slot + "' is not in items");
                    return null;
                }
            }
        }
        final String rawType = config.getString(RECIPE_ROOT + ".type", DEFAULT_TYPE);
        final EntityType type = typeOf(rawType);
        if (type == null || !type.isSpawnable() || !type.isAlive()) {
            this.refuse("type names unknown spawner mob '" + rawType + "'");
            return null;
        }
        final ShapedRecipe recipe = new ShapedRecipe(key, item(type, ""));
        recipe.shape(pattern.toArray(new String[0]));
        for (final String row : pattern) {
            for (final char slot : row.toCharArray()) {
                if (slot != ' ') {
                    recipe.setIngredient(slot, ingredients.get(slot));
                }
            }
        }
        return recipe;
    }

    /**
     * Builds a spawner item carrying its mob type and owner on the same item keys the core uses.
     *
     * @param type the mob the spawner carries
     * @param owner the uuid of the player who placed it, or an empty string when unknown
     * @return the spawner item
     */
    public static ItemStack item(final EntityType type, final String owner) {
        return SpawnerBlockListener.itemOf(new SpawnerEntry("", "", 0, 0, 0, type, 1, owner));
    }

    /**
     * The price of one spawner in a shop, with a per-type override when one is configured.
     *
     * @param type the mob the spawner carries
     * @return the price, never negative
     */
    public BigDecimal shopPrice(final EntityType type) {
        final EssenceConfiguration config = config();
        double price = config.getDouble(SHOP_ROOT + ".price", DEFAULT_SHOP_PRICE);
        final CommentedConfigurationNode perType = config.getSection(SHOP_ROOT + ".per-type");
        if (perType != null && type != null) {
            for (final Map.Entry<Object, CommentedConfigurationNode> entry : perType.childrenMap().entrySet()) {
                if (type.name().equalsIgnoreCase(String.valueOf(entry.getKey()))) {
                    price = entry.getValue().getDouble(price);
                    break;
                }
            }
        }
        return BigDecimal.valueOf(Math.max(0.0D, price));
    }

    private void refuse(final String reason) {
        this.ess.getLogger().warning(RECIPE_ROOT + " was not registered: " + reason);
    }

    private static EntityType typeOf(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return EntityType.valueOf(raw.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException notAType) {
            return null;
        }
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }
}
