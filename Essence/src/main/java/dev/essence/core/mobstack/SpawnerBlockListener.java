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
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.EnumUtil;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Keeps a spawner block and the spawner item that carries its type and owner in step: placing the item registers the
 * spawner, and mining the block removes the registration and drops the same item back.
 */
public final class SpawnerBlockListener implements Listener {

    /** The item key holding the uuid of the player who placed the spawner. */
    public static final NamespacedKey OWNER_KEY = new NamespacedKey("essence", "spawner-owner");

    private static final Material SPAWNER_BLOCK = EnumUtil.getMaterial("SPAWNER", "MOB_SPAWNER");

    private final Essence ess;

    /**
     * Listens for the plugin's spawner store.
     *
     * @param ess the plugin
     */
    public SpawnerBlockListener(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Registers a placed spawner item with the mob type and owner it carries.
     *
     * @param event the placement
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(final BlockPlaceEvent event) {
        final Block block = event.getBlock();
        if (block.getType() != SPAWNER_BLOCK || !this.ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            return;
        }
        final ItemStack item = event.getItemInHand();
        final ItemMeta meta = item == null ? null : item.getItemMeta();
        EntityType type = EntityType.PIG;
        String owner = "";
        final BlockState carried = meta instanceof BlockStateMeta
                ? ((BlockStateMeta) meta).getBlockState() : null;
        if (carried instanceof CreatureSpawner) {
            final CreatureSpawner spawner = (CreatureSpawner) carried;
            final EntityType stored = spawner.getSpawnedType();
            if (stored != null) {
                type = stored;
            }
            final String carriedOwner = spawner.getPersistentDataContainer().get(OWNER_KEY, PersistentDataType.STRING);
            if (carriedOwner != null) {
                owner = carriedOwner;
            }
        }
        try {
            this.ess.getSpawners().set(block.getLocation(), type, 0, owner);
        } catch (final IllegalStateException refused) {
            this.ess.getLogger().warning("spawners.yml refused the placed spawner: " + refused.getMessage());
            return;
        }
        silenceVanilla(block);
    }

    /**
     * Removes a mined spawner from the store and drops the spawner item with its type and owner intact.
     *
     * @param event the break
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(final BlockBreakEvent event) {
        final Block block = event.getBlock();
        if (block.getType() != SPAWNER_BLOCK || !this.ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            return;
        }
        final SpawnerEntry entry = this.ess.getSpawners().at(block.getLocation());
        if (entry == null) {
            return;
        }
        try {
            this.ess.getSpawners().remove(block.getLocation());
        } catch (final IllegalStateException refused) {
            event.setCancelled(true);
            return;
        }
        event.setDropItems(false);
        block.getWorld().dropItemNaturally(block.getLocation().add(0.5D, 0.5D, 0.5D),
                itemOf(entry, block.getState()));
    }

    /**
     * Stops the vanilla spawner from spawning a second mob beside the store's cycle.
     *
     * @param block the spawner block
     */
    public static void silenceVanilla(final Block block) {
        final BlockState state = block.getState();
        if (state instanceof CreatureSpawner) {
            final CreatureSpawner spawner = (CreatureSpawner) state;
            spawner.setRequiredPlayerRange(0);
            spawner.update();
        }
    }

    /**
     * The spawner item that carries one entry's mob type and owner, built on the mined block's own spawner state.
     *
     * @param entry the spawner
     * @param state the mined block's state
     * @return the item dropped when its block is mined
     */
    public static ItemStack itemOf(final SpawnerEntry entry, final BlockState state) {
        final ItemStack item = new ItemStack(SPAWNER_BLOCK);
        final ItemMeta raw = item.getItemMeta();
        if (raw instanceof BlockStateMeta && state instanceof CreatureSpawner) {
            final BlockStateMeta meta = (BlockStateMeta) raw;
            final CreatureSpawner spawner = (CreatureSpawner) state;
            spawner.setSpawnedType(entry.getType());
            if (!entry.getOwner().isEmpty()) {
                spawner.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING, entry.getOwner());
            }
            meta.setBlockState(spawner);
        }
        item.setItemMeta(raw);
        return item;
    }
}
