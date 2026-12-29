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
package dev.essence.core.mobstack;

import dev.essence.core.User;

/**
 * Who may touch a placed spawner block: the three nodes a player holds for placing one, breaking one and upgrading
 * one, with {@code essence.spawner.admin} carrying all three.
 */
public final class SpawnerAccess {

    /** Carries the place, break and upgrade gates and the per-player limit. */
    public static final String ADMIN = "essence.spawner.admin";

    /** Placing a spawner block that is not already registered. */
    public static final String PLACE = "essence.spawner.place";

    /** Mining a spawner block. */
    public static final String BREAK = "essence.spawner.break";

    /** Placing a spawner onto a block that already carries a registered spawner. */
    public static final String UPGRADE = "essence.spawner.upgrade";

    /** Placing spawner blocks without counting them against the per-player cap. */
    public static final String LIMIT_BYPASS = "essence.spawner.limit.bypass";

    /** The prefix of the node that raises one player's cap; the number after it is the cap it grants. */
    public static final String LIMIT_PREFIX = "essence.spawner.limit.";

    private SpawnerAccess() {
    }

    /**
     * Whether the player may take the action the node names, the admin node carrying every action.
     *
     * @param user the player acting on the spawner
     * @param node the action node
     * @return true when the action is permitted
     */
    public static boolean allows(final User user, final String node) {
        return user.isAuthorized(ADMIN) || user.isAuthorized(node);
    }
}
