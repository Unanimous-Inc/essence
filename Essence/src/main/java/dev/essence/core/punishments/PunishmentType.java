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
package dev.essence.core.punishments;

import java.util.Locale;

/** The kind of punishment a history entry or a template stands for. */
public enum PunishmentType {
    BAN, TEMP_BAN, KICK, MUTE, TEMP_MUTE, WARN, JAIL;

    /**
     * Reads a type by name, whatever case it was typed in.
     *
     * @param raw the name
     * @return the type, or null when no type answers to it
     */
    public static PunishmentType parse(final String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException unknown) {
            return null;
        }
    }

    /** Whether this type carries a deadline that may be set. */
    public boolean timed() {
        return this == TEMP_BAN || this == TEMP_MUTE;
    }
}
