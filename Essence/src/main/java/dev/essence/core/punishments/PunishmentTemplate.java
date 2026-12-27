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

/** A named punishment a moderator can apply to a player without retyping its kind, reason and duration. */
public final class PunishmentTemplate {

    private final String name;
    private final PunishmentType type;
    private final String reason;
    private final long durationSeconds;

    /**
     * Builds one template.
     *
     * @param name the template name, lower case
     * @param type the punishment kind applied
     * @param reason the reason recorded with it
     * @param durationSeconds how long it lasts, or 0 for a permanent one
     */
    public PunishmentTemplate(final String name, final PunishmentType type, final String reason,
                              final long durationSeconds) {
        this.name = name;
        this.type = type;
        this.reason = reason == null ? "" : reason;
        this.durationSeconds = Math.max(0L, durationSeconds);
    }

    public String getName() {
        return this.name;
    }

    public PunishmentType getType() {
        return this.type;
    }

    public String getReason() {
        return this.reason;
    }

    public long getDurationSeconds() {
        return this.durationSeconds;
    }
}
