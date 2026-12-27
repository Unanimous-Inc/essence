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

/** One effect a custom enchantment applies when it triggers, scaled by the enchantment's level. */
public final class EnchantEffect {

    /** The effects a custom enchantment can carry. */
    public enum Type {
        /** Extra damage dealt to the victim, in health points per level. */
        DAMAGE,
        /** Seconds of fire set on the victim per level. */
        IGNITE,
        /** Seconds of slowness applied to the victim per level. */
        SLOW,
        /** Health points healed on the attacker per level. */
        HEAL,
        /** Experience points granted to the attacker per level. */
        EXP;

        /**
         * Parses an effect type name from {@code enchants.yml}.
         *
         * @param raw the configured value
         * @return the type, or null when the value names none
         */
        public static Type parse(final String raw) {
            if (raw == null) {
                return null;
            }
            final String name = raw.trim().toLowerCase(Locale.ENGLISH).replace('-', '_');
            switch (name) {
                case "damage":
                    return DAMAGE;
                case "ignite":
                case "fire":
                    return IGNITE;
                case "slow":
                case "slowness":
                    return SLOW;
                case "heal":
                    return HEAL;
                case "exp":
                case "experience":
                    return EXP;
                default:
                    return null;
            }
        }
    }

    private final Type type;
    private final double amount;

    /**
     * Creates an effect.
     *
     * @param type   the effect
     * @param amount the amount applied per enchantment level
     */
    public EnchantEffect(final Type type, final double amount) {
        this.type = type;
        this.amount = amount;
    }

    /**
     * The effect kind.
     *
     * @return the type
     */
    public Type getType() {
        return this.type;
    }

    /**
     * The amount applied at level one.
     *
     * @return the base amount
     */
    public double getAmount() {
        return this.amount;
    }

    /**
     * The amount applied at a level, multiplied by the level.
     *
     * @param level the enchantment level
     * @return the scaled amount
     */
    public double scaledAmount(final int level) {
        return this.amount * Math.max(1, level);
    }
}
