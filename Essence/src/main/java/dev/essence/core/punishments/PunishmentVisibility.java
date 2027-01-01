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

import dev.essence.core.CommandSource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Which punishment history rows a viewer may read: the ones whose author they are or hold the all-history node for,
 * and only the {@link PunishmentStatus} their view nodes cover.
 *
 * <p>{@code essence.punishments.view} covers every status; a viewer holding only some
 * {@code essence.punishments.view.<status>} nodes sees the rows standing in those statuses. An entry outside that set
 * is left out of the history and the menu alike, exactly like one written by another staff member.</p>
 */
public final class PunishmentVisibility {

    /** The view node that covers every status of the viewer's own history. */
    public static final String VIEW_NODE = "essence.punishments.view";
    /** The node for reading another player's history. */
    public static final String OTHERS_NODE = "essence.punishments.view.others";
    /** The node for reading entries recorded by another staff member. */
    public static final String ALL_NODE = "essence.punishments.view.all";
    /** The prefix a per-status view node carries: {@code essence.punishments.view.active} and so on. */
    public static final String STATUS_PREFIX = "essence.punishments.view.";

    private PunishmentVisibility() {
    }

    /**
     * The statuses a viewer may read: every status with {@code essence.punishments.view}, else the ones whose
     * {@code essence.punishments.view.<status>} node they hold.
     *
     * @param sender the viewer
     * @return the allowed statuses, in the enum's order
     */
    public static List<PunishmentStatus> statuses(final CommandSource sender) {
        return statuses(sender::isAuthorized);
    }

    /**
     * The statuses a viewer may read, judged by the given authorization test.
     *
     * @param authorized whether the viewer holds a node
     * @return the allowed statuses, in the enum's order
     */
    private static List<PunishmentStatus> statuses(final Predicate<String> authorized) {
        final List<PunishmentStatus> allowed = new ArrayList<>();
        if (authorized.test(VIEW_NODE)) {
            for (final PunishmentStatus status : PunishmentStatus.values()) {
                allowed.add(status);
            }
            return allowed;
        }
        for (final PunishmentStatus status : PunishmentStatus.values()) {
            if (authorized.test(STATUS_PREFIX + status.id())) {
                allowed.add(status);
            }
        }
        return allowed;
    }

    /**
     * Whether a viewer may see any punishment history at all: the view node or one of the per-status view nodes.
     * The command and the menu row ask this same question, so a holder of only a status node opens the history
     * and keeps the row.
     *
     * @param authorized whether the viewer holds a node
     * @return true when at least one status is readable
     */
    public static boolean mayView(final Predicate<String> authorized) {
        if (authorized.test(VIEW_NODE)) {
            return true;
        }
        for (final PunishmentStatus status : PunishmentStatus.values()) {
            if (authorized.test(STATUS_PREFIX + status.id())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a viewer may see any punishment history at all.
     *
     * @param sender the viewer
     * @return true when {@link #statuses(CommandSource)} names at least one status
     */
    public static boolean mayView(final CommandSource sender) {
        return mayView(sender::isAuthorized);
    }

    /**
     * Whether a viewer may read one history entry at a given moment.
     *
     * @param sender the viewer
     * @param entry the history entry
     * @param now the moment the entry's status is judged at
     * @return true when the entry may be shown
     */
    public static boolean visible(final CommandSource sender, final PunishmentEntry entry, final long now) {
        if (!statuses(sender).contains(PunishmentStatus.of(entry.getUntil(), now))) {
            return false;
        }
        final UUID viewer = sender.isPlayer() ? sender.getPlayer().getUniqueId() : null;
        return entry.isVisibleTo(viewer, sender.isAuthorized(ALL_NODE));
    }
}
