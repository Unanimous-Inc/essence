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
package dev.essence.core.quests;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * One quest or achievement definition read from {@code quests.yml}.
 *
 * <p>A definition names an objective the player advances by playing: breaking blocks of a material, killing mobs of a
 * type, or standing inside a radius of a place. A quest completes when the amount reaches the target and pays its
 * money reward once; an achievement is the same record flagged so its completion is announced separately.</p>
 */
public final class Quest {

    /** What a definition belongs to: the {@code quests:} or the {@code achievements:} section of {@code quests.yml}. */
    public enum Kind {

        QUEST("quests"),
        ACHIEVEMENT("achievements");

        private final String key;

        Kind(final String key) {
            this.key = key;
        }

        /**
         * The section key in {@code quests.yml} this kind is read from.
         *
         * @return the section key
         */
        public String key() {
            return this.key;
        }
    }

    /** The kind of play an objective counts. */
    public enum Objective {

        BREAK_BLOCK("break-block"),
        KILL_MOB("kill-mob"),
        REACH_PLACE("reach-place");

        private final String key;

        Objective(final String key) {
            this.key = key;
        }

        /**
         * The objective key as {@code quests.yml} spells it.
         *
         * @return the objective key
         */
        public String key() {
            return this.key;
        }

        /**
         * Parses one objective key, ignoring case and surrounding space.
         *
         * @param raw the value from the file, or null
         * @return the objective, or null when the key names none
         */
        public static Objective parse(final String raw) {
            if (raw == null) {
                return null;
            }
            final String key = raw.trim().toLowerCase(Locale.ENGLISH);
            for (final Objective objective : values()) {
                if (objective.key.equals(key)) {
                    return objective;
                }
            }
            return null;
        }
    }

    private final Kind kind;
    private final String id;
    private final String name;
    private final String description;
    private final Objective objective;
    private final String target;
    private final int amount;
    private final String world;
    private final double x;
    private final double y;
    private final double z;
    private final double radius;
    private final BigDecimal reward;

    Quest(final Kind kind, final String id, final String name, final String description, final Objective objective,
          final String target, final int amount, final String world, final double x, final double y, final double z,
          final double radius, final BigDecimal reward) {
        this.kind = kind;
        this.id = id;
        this.name = name;
        this.description = description;
        this.objective = objective;
        this.target = target;
        this.amount = amount;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.reward = reward;
    }

    /**
     * The section this definition belongs to.
     *
     * @return the kind
     */
    public Kind getKind() {
        return this.kind;
    }

    /**
     * The definition's id, lowercased.
     *
     * @return the id
     */
    public String getId() {
        return this.id;
    }

    /**
     * The display name shown to players and in the progress GUI.
     *
     * @return the name
     */
    public String getName() {
        return this.name;
    }

    /**
     * The optional one-line description shown under the name.
     *
     * @return the description, empty when none was set
     */
    public String getDescription() {
        return this.description;
    }

    /**
     * What the player has to do.
     *
     * @return the objective
     */
    public Objective getObjective() {
        return this.objective;
    }

    /**
     * The material name, entity type name or world name the objective matches.
     *
     * @return the target, uppercase for materials and mobs
     */
    public String getTarget() {
        return this.target;
    }

    /**
     * How many times the objective has to be recorded for a block or mob objective.
     *
     * @return the required amount, at least one
     */
    public int getAmount() {
        return this.amount;
    }

    /**
     * The world a reach-place objective is placed in.
     *
     * @return the world name, or null for the other objectives
     */
    public String getWorld() {
        return this.world;
    }

    /**
     * The x coordinate of a reach-place objective.
     *
     * @return the x coordinate
     */
    public double getX() {
        return this.x;
    }

    /**
     * The y coordinate of a reach-place objective.
     *
     * @return the y coordinate
     */
    public double getY() {
        return this.y;
    }

    /**
     * The z coordinate of a reach-place objective.
     *
     * @return the z coordinate
     */
    public double getZ() {
        return this.z;
    }

    /**
     * How close to the place a player has to stand, in blocks.
     *
     * @return the radius
     */
    public double getRadius() {
        return this.radius;
    }

    /**
     * The money paid when the definition completes.
     *
     * @return the reward, never negative
     */
    public BigDecimal getReward() {
        return this.reward;
    }

    /**
     * Whether breaking a block of this material advances this definition.
     *
     * @param material the block material
     * @return true when the objective counts this material
     */
    public boolean matchesBreak(final Material material) {
        return this.objective == Objective.BREAK_BLOCK && material != null
                && this.target.equalsIgnoreCase(material.name());
    }

    /**
     * Whether killing this kind of entity advances this definition.
     *
     * @param type the dead entity's type
     * @return true when the objective counts this type
     */
    public boolean matchesKill(final EntityType type) {
        return this.objective == Objective.KILL_MOB && type != null && this.target.equalsIgnoreCase(type.name());
    }

    /**
     * Whether standing at this location completes this definition.
     *
     * @param location where the player now is
     * @return true when the location is in the configured world inside the radius
     */
    public boolean matchesPlace(final Location location) {
        if (this.objective != Objective.REACH_PLACE || location == null || location.getWorld() == null) {
            return false;
        }
        if (!this.world.equalsIgnoreCase(location.getWorld().getName())) {
            return false;
        }
        final double dx = location.getX() - this.x;
        final double dy = location.getY() - this.y;
        final double dz = location.getZ() - this.z;
        return dx * dx + dy * dy + dz * dz <= this.radius * this.radius;
    }
}
