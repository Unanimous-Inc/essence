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
package dev.essence.core.perm;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reads numeric values spelled as permission suffixes, such as {@code essence.homes.limit.5}.
 *
 * <p>The node name is the value, so the server cannot ask for one candidate name. Effective permissions are the
 * only list the server exposes, and it carries the grants a player holds directly or through their group.</p>
 */
public final class PermissionNumbers {

    private PermissionNumbers() {
    }

    /**
     * The largest non-negative whole number held below a permission prefix.
     *
     * @param user the player whose grants are read
     * @param prefix the node prefix, including its trailing separator
     * @return the largest value, or null when no active node carries one
     */
    public static Integer highestNonNegativeInt(final User user, final String prefix) {
        Integer highest = null;
        for (final String node : activeNodes(user, prefix)) {
            final String suffix = node.substring(prefix.length());
            if (!isAsciiDigits(suffix)) {
                continue;
            }
            try {
                final int value = Integer.parseInt(suffix);
                if (highest == null || value > highest) {
                    highest = value;
                }
            } catch (final NumberFormatException outOfRange) {
                // A suffix longer than an int still names no limit this server can serve.
            }
        }
        return highest;
    }

    /**
     * The smallest non-negative whole number held below a permission prefix.
     *
     * @param user the player whose grants are read
     * @param prefix the node prefix, including its trailing separator
     * @return the smallest value, or null when no active node carries one
     */
    public static Long lowestNonNegativeLong(final User user, final String prefix) {
        Long lowest = null;
        for (final String node : activeNodes(user, prefix)) {
            final String suffix = node.substring(prefix.length());
            if (!isAsciiDigits(suffix)) {
                continue;
            }
            try {
                final long value = Long.parseLong(suffix);
                if (lowest == null || value < lowest) {
                    lowest = value;
                }
            } catch (final NumberFormatException outOfRange) {
                // A suffix longer than a long still names no wait this server can serve.
            }
        }
        return lowest;
    }

    private static List<String> activeNodes(final User user, final String prefix) {
        if (Essence.TESTING || user == null) {
            return Collections.emptyList();
        }
        final Player base = user.getBase();
        if (base == null || !base.isOnline()) {
            return Collections.emptyList();
        }
        final List<String> nodes = new ArrayList<>();
        for (final PermissionAttachmentInfo info : base.getEffectivePermissions()) {
            if (info.getValue() && info.getPermission().startsWith(prefix)) {
                nodes.add(info.getPermission());
            }
        }
        return nodes;
    }

    private static boolean isAsciiDigits(final String suffix) {
        if (suffix.isEmpty()) {
            return false;
        }
        for (int i = 0; i < suffix.length(); i++) {
            final char c = suffix.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
