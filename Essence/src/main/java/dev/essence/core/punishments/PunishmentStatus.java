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

/** Where a recorded punishment stands right now: still running, run out, or issued without an end. */
public enum PunishmentStatus {
    ACTIVE("active"),
    EXPIRED("expired"),
    PERMANENT("permanent");

    private final String id;

    PunishmentStatus(final String id) {
        this.id = id;
    }

    /** The id its {@code essence.punishments.view.<id>} node and the messages use. */
    public String id() {
        return this.id;
    }

    /**
     * The status of a punishment that ends at {@code until} (0 for one that never ends) at {@code now}.
     *
     * @param until when it ends in milliseconds, or 0 for a permanent one
     * @param now the moment to judge it at
     * @return its status
     */
    public static PunishmentStatus of(final long until, final long now) {
        if (until == 0L) {
            return PERMANENT;
        }
        return until > now ? ACTIVE : EXPIRED;
    }
}
