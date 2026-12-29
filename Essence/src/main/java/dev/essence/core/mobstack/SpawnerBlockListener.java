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

import java.util.Locale;

/**
 * Keeps a spawner block and the spawner item that carries its type and owner in step: placing the item registers the
 * spawner, and mining the block removes the registration and drops the same item back.
 */
public final class SpawnerBlockListener implements Listener {

    /** The item key holding the uuid of the player who placed the spawner. */
    public static final NamespacedKey OWNER_KEY = new NamespacedKey("essence", "spawner-owner");

    /** The item key holding the mob type name beside the block state, for servers that read it back. */
    public static final NamespacedKey TYPE_KEY = new NamespacedKey("essence", "spawner-type");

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
        final User user = this.ess.getUser(event.getPlayer());
        final SpawnerEntry existing = this.ess.getSpawners().at(block.getLocation());
        if (existing != null) {
            if (!SpawnerAccess.allows(user, SpawnerAccess.UPGRADE)) {
                event.setCancelled(true);
                user.sendTl("spawnerNoUpgrade");
                return;
            }
        } else {
            if (!SpawnerAccess.allows(user, SpawnerAccess.PLACE)) {
                event.setCancelled(true);
                user.sendTl("spawnerNoPlace");
                return;
            }
            final SpawnerLimits limits = new SpawnerLimits(this.ess);
            final int cap = limits.capFor(user);
            if (limits.enabled() && !limits.bypassed(user) && limits.ownedCount(user.getUUID()) >= cap) {
                event.setCancelled(true);
                user.sendTl("spawnerLimit", String.valueOf(cap));
                return;
            }
        }
        final ItemStack item = event.getItemInHand();
        final ItemMeta meta = item == null ? null : item.getItemMeta();
        EntityType type = EntityType.PIG;
        String owner = "";
        if (meta != null) {
            final CreatureSpawner carried = spawnerState(meta);
            if (carried != null) {
                final EntityType stored = carried.getSpawnedType();
                if (stored != null) {
                    type = stored;
                }
                final String stateOwner = carried.getPersistentDataContainer().get(OWNER_KEY, PersistentDataType.STRING);
                if (stateOwner != null) {
                    owner = stateOwner;
                }
            }
            final String named = meta.getPersistentDataContainer().get(TYPE_KEY, PersistentDataType.STRING);
            if (named != null) {
                final EntityType stored = typeOf(named);
                if (stored != null) {
                    type = stored;
                }
            }
            final String carriedOwner = meta.getPersistentDataContainer().get(OWNER_KEY, PersistentDataType.STRING);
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
        final User user = this.ess.getUser(event.getPlayer());
        if (!SpawnerAccess.allows(user, SpawnerAccess.BREAK)) {
            event.setCancelled(true);
            user.sendTl("spawnerNoBreak");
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
        block.getWorld().dropItemNaturally(block.getLocation().add(0.5D, 0.5D, 0.5D), itemOf(entry));
    }

    /**
     * Stops the vanilla spawner from spawning a second mob beside the store's cycle.
     *
     * @param block the spawner block
     */
    public static void silenceVanilla(final Block block) {
        try {
            final BlockState state = block.getState();
            if (state instanceof CreatureSpawner) {
                final CreatureSpawner spawner = (CreatureSpawner) state;
                spawner.setRequiredPlayerRange(0);
                spawner.update();
            }
        } catch (final RuntimeException unsupported) {
            // A server without spawner block states runs the store's cycle either way.
        }
    }

    /**
     * The spawner item that carries one entry's mob type and owner, on its block state and on its own keys.
     *
     * @param entry the spawner
     * @return the item dropped when its block is mined
     */
    public static ItemStack itemOf(final SpawnerEntry entry) {
        final ItemStack item = new ItemStack(SPAWNER_BLOCK);
        final ItemMeta raw = item.getItemMeta();
        if (raw == null) {
            return item;
        }
        raw.getPersistentDataContainer().set(TYPE_KEY, PersistentDataType.STRING, entry.getType().name());
        if (!entry.getOwner().isEmpty()) {
            raw.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING, entry.getOwner());
        }
        final CreatureSpawner spawner = spawnerState(raw);
        if (spawner != null) {
            spawner.setSpawnedType(entry.getType());
            if (!entry.getOwner().isEmpty()) {
                spawner.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING, entry.getOwner());
            }
            ((BlockStateMeta) raw).setBlockState(spawner);
        }
        item.setItemMeta(raw);
        return item;
    }

    private static EntityType typeOf(final String raw) {
        try {
            return EntityType.valueOf(raw.toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException notAType) {
            return null;
        }
    }

    private static CreatureSpawner spawnerState(final ItemMeta meta) {
        if (!(meta instanceof BlockStateMeta)) {
            return null;
        }
        try {
            final BlockState state = ((BlockStateMeta) meta).getBlockState();
            return state instanceof CreatureSpawner ? (CreatureSpawner) state : null;
        } catch (final RuntimeException unsupported) {
            return null;
        }
    }
}
