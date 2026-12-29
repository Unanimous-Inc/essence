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
import dev.essence.core.User;
import dev.essence.core.utils.EnumUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * The spawner upgrade screen: the tier the spawner stands at, and the next tier with its price and what it improves.
 */
public final class SpawnerUpgradeMenu implements InventoryHolder {

    public static final int SIZE = 27;
    public static final int SLOT_CURRENT = 11;
    public static final int SLOT_NEXT = 15;
    public static final int SLOT_CLOSE = 22;

    private final Location block;
    private final Inventory inventory;

    private SpawnerUpgradeMenu(final Location block, final String title) {
        this.block = block;
        this.inventory = Bukkit.createInventory(this, SIZE, title);
    }

    /**
     * Builds the screen for one spawner.
     *
     * @param ess the plugin
     * @param viewer the player opening it
     * @param block the spawner's block
     * @return the built screen, or null when the block carries no spawner
     */
    public static SpawnerUpgradeMenu build(final Essence ess, final Player viewer, final Location block) {
        final SpawnerEntry entry = ess.getSpawners().at(block);
        if (entry == null) {
            return null;
        }
        final User user = ess.getUser(viewer);
        final SpawnerUpgradeMenu menu = new SpawnerUpgradeMenu(block.clone(),
                text(ess, user, "spawnerUpgradeTitle"));
        menu.fill(ess, user, entry);
        return menu;
    }

    /** The block whose spawner this screen upgrades. */
    public Location getBlock() {
        return this.block;
    }

    @Override
    public Inventory getInventory() {
        return this.inventory;
    }

    private void fill(final Essence ess, final User user, final SpawnerEntry entry) {
        final SpawnerRules rules = ess.getUpgrades().rules();
        final int max = rules.maxTier();
        final List<String> current = new ArrayList<>();
        current.add(text(ess, user, "spawnerUpgradeCurrent", entry.getTier(), max));
        current.add(text(ess, user, "spawnerUpgradeSpeed", rules.tierSpeedPercent(entry.getTier())));
        current.add(text(ess, user, "spawnerUpgradeDrops", rules.tierDropMultiplier(entry.getTier())));
        current.add(text(ess, user, "spawnerUpgradeCapacity", rules.capacity(entry.getTier())));
        this.inventory.setItem(SLOT_CURRENT, icon(pick("SPAWNER", "MOB_SPAWNER"),
                text(ess, user, "spawnerUpgradeCurrentName", entry.getType().name(), entry.getTier()), current));

        final int next = entry.getTier() + 1;
        if (rules.upgradesEnabled() && next <= max) {
            final List<String> lore = new ArrayList<>();
            final String item = rules.tierItem(next);
            if (item.isEmpty()) {
                lore.add(text(ess, user, "spawnerUpgradeCostMoney", rules.tierCost(next)));
            } else {
                lore.add(text(ess, user, "spawnerUpgradeCostItem", rules.tierItemAmount(next), item));
            }
            lore.add(text(ess, user, "spawnerUpgradeSpeed", rules.tierSpeedPercent(next)));
            lore.add(text(ess, user, "spawnerUpgradeDrops", rules.tierDropMultiplier(next)));
            lore.add(text(ess, user, "spawnerUpgradeCapacity", rules.capacity(next)));
            this.inventory.setItem(SLOT_NEXT, icon(pick("NETHER_STAR", "GOLD_INGOT"),
                    text(ess, user, "spawnerUpgradeNextName", next), lore));
        } else {
            this.inventory.setItem(SLOT_NEXT, icon(pick("BARRIER", "STONE"),
                    text(ess, user, "spawnerUpgradeMaxName"), null));
        }
        this.inventory.setItem(SLOT_CLOSE, icon(pick("BARRIER", "STONE"),
                text(ess, user, "spawnerUpgradeClose"), null));
    }

    private static String text(final Essence ess, final User user, final String key, final Object... args) {
        final String raw = user.playerTl(key, args);
        return ess.getAdventureFacet().adventureToLegacy(ess.getAdventureFacet().deserializeMiniMessage(raw));
    }

    private static Material pick(final String modern, final String legacy) {
        final Material material = EnumUtil.getMaterial(modern, legacy);
        return material == null ? Material.STONE : material;
    }

    private static ItemStack icon(final Material material, final String name, final List<String> lore) {
        final ItemStack stack = new ItemStack(material, 1);
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) {
                meta.setLore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
