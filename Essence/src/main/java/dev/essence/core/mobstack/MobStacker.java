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
import dev.essence.core.modules.CoreModule;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Merges same-type mobs into one stack that carries its size on the mob's name.
 *
 * <p>The count lives in the entity's own persistent data, so a stack survives a chunk unload and a restart, and a mob
 * that already carries a name of its own is never folded into a stack.</p>
 */
public final class MobStacker {

    public static final int DEFAULT_MAX_STACK = 10;
    public static final double DEFAULT_RADIUS = 6.0;
    public static final String DEFAULT_NAME_FORMAT = "{type} x{count}";

    private final Essence ess;
    private final NamespacedKey countKey;
    private final Map<String, Integer> standing = new HashMap<>();

    /**
     * Binds the stacker to the plugin.
     *
     * @param ess the plugin
     */
    public MobStacker(final Essence ess) {
        this.ess = ess;
        this.countKey = new NamespacedKey(ess, "mobstack-count");
    }

    /**
     * How many mobs an entity stands for.
     *
     * @param entity the entity
     * @return the count, 1 for an entity that carries none
     */
    public int count(final Entity entity) {
        final Integer stored = entity.getPersistentDataContainer().get(this.countKey, PersistentDataType.INTEGER);
        return stored == null || stored < 1 ? 1 : stored;
    }

    /**
     * Whether an entity stands for more than one mob.
     *
     * @param entity the entity
     * @return true when the entity is a stack
     */
    public boolean isStack(final Entity entity) {
        return count(entity) > 1;
    }

    /**
     * Takes a freshly spawned mob: it joins the nearest stack of its own type instead of standing on its own, or it
     * becomes the first mob of a new stack.
     *
     * @param event the spawn event
     * @return true when the mob was folded into an existing stack
     */
    public boolean onSpawn(final CreatureSpawnEvent event) {
        final LivingEntity incoming = event.getEntity();
        final String standingKey = SpawnerEntry.keyOf(incoming.getLocation());
        final Integer replacement = this.standing.remove(standingKey);
        if (replacement != null) {
            setCount(incoming, replacement);
            return false;
        }
        if (!enabled() || isStack(incoming) || incoming.getCustomName() != null) {
            return false;
        }
        final Entity into = nearestStack(incoming);
        if (into == null) {
            return false;
        }
        event.setCancelled(true);
        setCount(into, count(into) + 1);
        if (incoming.isValid()) {
            incoming.remove();
        }
        return true;
    }

    /**
     * Leaves the rest of a stack standing when one of its mobs dies.
     *
     * @param event the death event
     * @return true when a replacement was stood up for the rest of the stack
     */
    public boolean onDeath(final EntityDeathEvent event) {
        if (!enabled()) {
            return false;
        }
        final LivingEntity dead = event.getEntity();
        final int count = count(dead);
        if (count <= 1) {
            return false;
        }
        final int remaining = count - 1;
        final String standingKey = SpawnerEntry.keyOf(dead.getLocation());
        this.standing.put(standingKey, remaining);
        final Entity spawned;
        try {
            spawned = dead.getWorld().spawnEntity(dead.getLocation(), dead.getType());
        } finally {
            this.standing.remove(standingKey);
        }
        if (spawned instanceof LivingEntity && count(spawned) <= 1) {
            setCount(spawned, remaining);
        }
        return true;
    }

    private Entity nearestStack(final LivingEntity incoming) {
        final double radius = radius();
        final int cap = maxStack();
        if (radius <= 0.0D || cap <= 1) {
            return null;
        }
        final double limit = radius * radius;
        Entity best = null;
        double bestDistance = Double.MAX_VALUE;
        int bestCount = 0;
        for (final Entity candidate : incoming.getWorld()
                .getNearbyEntities(incoming.getLocation(), radius, radius, radius)) {
            if (candidate.getUniqueId().equals(incoming.getUniqueId()) || candidate.getType() != incoming.getType()) {
                continue;
            }
            if (!(candidate instanceof LivingEntity) || !candidate.isValid()) {
                continue;
            }
            final int held = count(candidate);
            if (held >= cap || (held <= 1 && candidate.getCustomName() != null)) {
                continue;
            }
            final double distance = candidate.getLocation().distanceSquared(incoming.getLocation());
            if (distance > limit) {
                continue;
            }
            if (best == null || distance < bestDistance || (distance == bestDistance && held > bestCount)) {
                best = candidate;
                bestDistance = distance;
                bestCount = held;
            }
        }
        return best;
    }

    private void setCount(final Entity entity, final int value) {
        entity.getPersistentDataContainer().set(this.countKey, PersistentDataType.INTEGER, value);
        entity.setCustomName(displayName(entity.getType(), value));
    }

    /** Whether the module is switched on. */
    public boolean enabled() {
        return this.ess.getModules().isEnabled(CoreModule.MOBSTACK);
    }

    /** The most mobs one stack holds. */
    public int maxStack() {
        return Math.max(1, settings().getConfig().getInt("mobstack.max-stack", DEFAULT_MAX_STACK));
    }

    /** How far, in blocks, a spawned mob looks for a stack of its own type. */
    public double radius() {
        return Math.max(0.0D, settings().getConfig().getDouble("mobstack.radius", DEFAULT_RADIUS));
    }

    /** How a stack's name reads. */
    public String nameFormat() {
        final String configured = settings().getConfig().getString("mobstack.name-format", DEFAULT_NAME_FORMAT);
        return configured == null || configured.isEmpty() ? DEFAULT_NAME_FORMAT : configured;
    }

    /**
     * The name a stack of a type reads as, or null for a count of one.
     *
     * @param type the mob type
     * @param count how many mobs the stack holds
     * @return the name, or null
     */
    public String displayName(final EntityType type, final int count) {
        if (count <= 1) {
            return null;
        }
        return nameFormat().replace("{type}", type.name().toLowerCase(Locale.ENGLISH).replace('_', ' '))
                .replace("{count}", String.valueOf(count));
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }
}
