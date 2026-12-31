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
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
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
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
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

    /** The item key holding how many spawners the item stands for when it is placed. */
    public static final NamespacedKey STACK_KEY = new NamespacedKey("essence", "spawner-stack");

    /** The item key holding the upgrade tier bought for the spawner the item carries. */
    public static final NamespacedKey TIER_KEY = new NamespacedKey("essence", "spawner-tier");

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
        if (!SpawnerAccess.allows(user, SpawnerAccess.PLACE)) {
            event.setCancelled(true);
            user.sendTl("spawnerNoPlace");
            return;
        }
        if (existing == null) {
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
        final SpawnerRules rules = new SpawnerRules(this.ess);
        final int amount = amountOf(meta);
        if (existing != null && existing.getType() == type && existing.getStack() + amount > rules.stackCap()) {
            event.setCancelled(true);
            return;
        }
        final SpawnerEntry entry;
        try {
            entry = this.ess.getSpawners().place(block.getLocation(), type, 0, owner, amount, rules.stackCap(),
                    tierOf(meta));
        } catch (final IllegalStateException refused) {
            this.ess.getLogger().warning("spawners.yml refused the placed spawner: " + refused.getMessage());
            return;
        }
        SpawnerHologram.sync(this.ess, entry);
        silenceVanilla(block);
    }

    private static int tierOf(final ItemMeta meta) {
        if (meta == null) {
            return 0;
        }
        final Integer carried = meta.getPersistentDataContainer().get(TIER_KEY, PersistentDataType.INTEGER);
        return carried == null || carried < 0 ? 0 : carried;
    }

    private static int amountOf(final ItemMeta meta) {
        if (meta == null) {
            return 1;
        }
        final Integer carried = meta.getPersistentDataContainer().get(STACK_KEY, PersistentDataType.INTEGER);
        return carried == null || carried < 1 ? 1 : carried;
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
        SpawnerHologram.clear(this.ess, block.getLocation());
        this.dropAll(entry);
    }

    /**
     * Drops every spawner a stack holds, one item per spawner with the type and owner intact.
     *
     * @param event the explosion
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(final EntityExplodeEvent event) {
        this.breakAll(event.blockList());
    }

    /**
     * Drops every spawner a stack holds when a block explosion breaks its block.
     *
     * @param event the explosion
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(final BlockExplodeEvent event) {
        this.breakAll(event.blockList());
    }

    private void breakAll(final List<Block> blocks) {
        if (!this.ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            return;
        }
        for (final Block block : new ArrayList<>(blocks)) {
            if (block.getType() != SPAWNER_BLOCK) {
                continue;
            }
            final SpawnerEntry entry = this.ess.getSpawners().at(block.getLocation());
            if (entry == null) {
                continue;
            }
            try {
                this.ess.getSpawners().remove(block.getLocation());
            } catch (final IllegalStateException refused) {
                blocks.remove(block);
                continue;
            }
            SpawnerHologram.clear(this.ess, block.getLocation());
            this.dropAll(entry);
        }
    }

    /**
     * Re-renders the stack holograms of spawners in a world that has just loaded, for stacks whose restoration was
     * skipped while their world was unloaded.
     *
     * @param event the world load
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldLoad(final WorldLoadEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.HOLOGRAMS)) {
            return;
        }
        this.ess.getSpawners().syncHolograms();
    }

    private void dropAll(final SpawnerEntry entry) {
        final Location at = new Location(Bukkit.getWorld(entry.getWorld()), entry.getX() + 0.5D,
                entry.getY() + 0.5D, entry.getZ() + 0.5D);
        if (at.getWorld() == null) {
            return;
        }
        for (int index = 0; index < entry.getStack(); index++) {
            at.getWorld().dropItemNaturally(at, namedItem(entry));
        }
    }

    private ItemStack namedItem(final SpawnerEntry entry) {
        final SpawnerRules rules = new SpawnerRules(this.ess);
        final ItemStack item = itemOf(entry);
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        meta.setDisplayName(colour(SpawnerHologram.format(rules.nameFormat(), entry)));
        if (entry.getTier() > 0) {
            meta.getPersistentDataContainer().set(TIER_KEY, PersistentDataType.INTEGER, entry.getTier());
        }
        final List<String> lore = new ArrayList<>();
        lore.add(colour(SpawnerHologram.format(rules.stackLore(), entry)));
        if (entry.getTier() > 0) {
            lore.add(colour(rules.tierLore().replace("{tier}", String.valueOf(entry.getTier()))));
        }
        if (!entry.getOwner().isEmpty()) {
            lore.add(colour(rules.ownerLore().replace("{owner}", entry.getOwner())
                    .replace("{stack}", String.valueOf(entry.getStack()))
                    .replace("{type}", entry.getType().name().toLowerCase(Locale.ENGLISH))));
        }
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private static String colour(final String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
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
        raw.getPersistentDataContainer().set(STACK_KEY, PersistentDataType.INTEGER, 1);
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
