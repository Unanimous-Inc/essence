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

import java.util.UUID;

/** One recorded punishment: who issued it, against whom, why, when, and when it ends. */
public final class PunishmentEntry {

    private final String id;
    private final PunishmentType type;
    private final UUID staff;
    private final String staffName;
    private final UUID target;
    private final String targetName;
    private final String reason;
    private final long at;
    private final long until;

    /**
     * Builds one history entry.
     *
     * @param id the entry id
     * @param type the punishment kind
     * @param staff the staff member's uuid, or null when the console issued it
     * @param staffName the staff member's name at the time
     * @param target the punished player's uuid
     * @param targetName the punished player's name at the time
     * @param reason the reason given
     * @param at when it was issued, in milliseconds
     * @param until when it ends, in milliseconds, or 0 for a permanent one
     */
    public PunishmentEntry(final String id, final PunishmentType type, final UUID staff, final String staffName,
                           final UUID target, final String targetName, final String reason, final long at,
                           final long until) {
        this.id = id;
        this.type = type;
        this.staff = staff;
        this.staffName = staffName == null ? "" : staffName;
        this.target = target;
        this.targetName = targetName == null ? "" : targetName;
        this.reason = reason == null ? "" : reason;
        this.at = at;
        this.until = until;
    }

    public String getId() {
        return this.id;
    }

    public PunishmentType getType() {
        return this.type;
    }

    public UUID getStaff() {
        return this.staff;
    }

    public String getStaffName() {
        return this.staffName;
    }

    public UUID getTarget() {
        return this.target;
    }

    public String getTargetName() {
        return this.targetName;
    }

    public String getReason() {
        return this.reason;
    }

    public long getAt() {
        return this.at;
    }

    public long getUntil() {
        return this.until;
    }

    /** Whether the punishment is still in force at a given moment. */
    public boolean isActive(final long now) {
        return this.until == 0L || this.until > now;
    }

    /**
     * Whether a viewer may read this entry: its own author always, anyone else only with the all-history node.
     *
     * @param viewer the viewer's uuid, or null for the console
     * @param seesAll whether the viewer holds the node that opens every staff member's entries
     * @return true when the entry may be shown
     */
    public boolean isVisibleTo(final UUID viewer, final boolean seesAll) {
        if (seesAll) {
            return true;
        }
        if (this.staff != null) {
            return this.staff.equals(viewer);
        }
        return viewer == null;
    }
}
