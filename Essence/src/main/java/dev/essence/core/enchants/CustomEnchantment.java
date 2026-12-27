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

import org.bukkit.ChatColor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One custom enchantment from {@code enchants.yml}: its trigger, chance, level range and effects. */
public final class CustomEnchantment {

    private final String id;
    private final String displayName;
    private final EnchantTrigger trigger;
    private final double chance;
    private final int minLevel;
    private final int maxLevel;
    private final List<EnchantEffect> effects;

    /**
     * Creates an enchantment definition.
     *
     * @param id          the enchantment id, lowercase
     * @param displayName the name with {@code &} colour codes
     * @param trigger     the event that rolls its chance
     * @param chance      the trigger chance in percent, 0..100
     * @param minLevel    the lowest level it can be given at
     * @param maxLevel    the highest level it accepts
     * @param effects     the effects applied when it triggers
     */
    public CustomEnchantment(final String id, final String displayName, final EnchantTrigger trigger,
            final double chance, final int minLevel, final int maxLevel, final List<EnchantEffect> effects) {
        this.id = id;
        this.displayName = displayName;
        this.trigger = trigger;
        this.chance = chance;
        this.minLevel = Math.max(1, minLevel);
        this.maxLevel = Math.max(this.minLevel, maxLevel);
        this.effects = Collections.unmodifiableList(new ArrayList<>(effects));
    }

    /**
     * The enchantment id used in commands and stored on items.
     *
     * @return the id
     */
    public String getId() {
        return this.id;
    }

    /**
     * The configured display name, still carrying its {@code &} colour codes.
     *
     * @return the raw display name
     */
    public String getDisplayName() {
        return this.displayName;
    }

    /**
     * The display name with its colour codes applied.
     *
     * @return the coloured display name
     */
    public String display() {
        return ChatColor.translateAlternateColorCodes('&', this.displayName);
    }

    /**
     * The event that rolls this enchantment's chance.
     *
     * @return the trigger
     */
    public EnchantTrigger getTrigger() {
        return this.trigger;
    }

    /**
     * The chance in percent that one trigger fires this enchantment.
     *
     * @return the chance, 0..100
     */
    public double getChance() {
        return this.chance;
    }

    /**
     * The lowest level it can be given at.
     *
     * @return the minimum level
     */
    public int getMinLevel() {
        return this.minLevel;
    }

    /**
     * The highest level it accepts.
     *
     * @return the maximum level
     */
    public int getMaxLevel() {
        return this.maxLevel;
    }

    /**
     * The effects applied at each trigger.
     *
     * @return the effects
     */
    public List<EnchantEffect> getEffects() {
        return this.effects;
    }

    /**
     * Copies this definition with a different trigger chance.
     *
     * @param newChance the new chance, 0..100
     * @return the updated definition
     */
    public CustomEnchantment withChance(final double newChance) {
        return new CustomEnchantment(this.id, this.displayName, this.trigger, newChance, this.minLevel, this.maxLevel,
                this.effects);
    }
}
