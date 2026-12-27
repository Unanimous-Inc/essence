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
package dev.essence.core.enchants;

import java.util.Locale;

/** The game event that rolls a custom enchantment's chance. */
public enum EnchantTrigger {
    /** A melee hit by a player. */
    HIT("hit"),
    /** A block broken by a player. */
    BLOCK_BREAK("block-break"),
    /** A projectile fired by a player hitting an entity. */
    BOW_SHOT("bow-shot");

    private final String configName;

    EnchantTrigger(final String configName) {
        this.configName = configName;
    }

    /**
     * The name {@code enchants.yml} uses for this trigger.
     *
     * @return the config name
     */
    public String configName() {
        return this.configName;
    }

    /**
     * Parses a trigger name from {@code enchants.yml}.
     *
     * @param raw the configured value
     * @return the trigger, or null when the value names none
     */
    public static EnchantTrigger parse(final String raw) {
        if (raw == null) {
            return null;
        }
        final String name = raw.trim().toLowerCase(Locale.ENGLISH).replace('_', '-');
        if ("hit".equals(name) || "attack".equals(name) || "melee".equals(name)) {
            return HIT;
        }
        if ("block-break".equals(name) || "break".equals(name) || "mine".equals(name)) {
            return BLOCK_BREAK;
        }
        if ("bow-shot".equals(name) || "bow".equals(name) || "projectile".equals(name)) {
            return BOW_SHOT;
        }
        return null;
    }
}
