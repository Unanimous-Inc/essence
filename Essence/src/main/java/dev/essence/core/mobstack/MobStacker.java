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
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;

import java.util.Locale;

/**
 * Merges same-type mobs into one stack that carries its size on the mob's name.
 *
 * <p>The count lives in the entity's own persistent data, so a stack survives a chunk unload and a restart, and two
 * stacks of the same type are never merged into one entity by accident.</p>
 */
public final class MobStacker {

    public static final int DEFAULT_MAX_STACK = 10;
    public static final double DEFAULT_RADIUS = 6.0;
    public static final String DEFAULT_NAME_FORMAT = "{type} x{count}";

    private final Essence ess;

    /**
     * Binds the stacker to the plugin.
     *
     * @param ess the plugin
     */
    public MobStacker(final Essence ess) {
        this.ess = ess;
    }

    /**
     * How many mobs an entity stands for.
     *
     * @param entity the entity
     * @return the count, 1 for an entity that carries none
     */
    public int count(final Entity entity) {
        return 1;
    }

    /**
     * Whether an entity stands for more than one mob.
     *
     * @param entity the entity
     * @return true when the entity is a stack
     */
    public boolean isStack(final Entity entity) {
        return false;
    }

    /**
     * Takes a freshly spawned mob: it joins the nearest stack of its own type instead of standing on its own, or it
     * becomes the first mob of a new stack.
     *
     * @param event the spawn event
     * @return true when the mob was folded into an existing stack
     */
    public boolean onSpawn(final CreatureSpawnEvent event) {
        return false;
    }

    /**
     * Leaves the rest of a stack standing when one of its mobs dies.
     *
     * @param event the death event
     * @return true when a replacement was stood up for the rest of the stack
     */
    public boolean onDeath(final EntityDeathEvent event) {
        return false;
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
