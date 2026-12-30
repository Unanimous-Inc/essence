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

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.UUID;

/**
 * The per-player cap on placed spawner blocks.
 *
 * <p>The cap counts the spawner blocks in {@code spawners.yml} whose owner is the player, so a block the player
 * breaks or an upgrade that stacks onto an already registered block never takes a second slot. The cap starts at
 * {@code mobstack.spawner.limits.default} and the highest {@code essence.spawner.limit.<n>} node the player holds
 * raises it; {@code essence.spawner.limit.bypass} and {@code essence.spawner.admin} lift it.</p>
 */
public final class SpawnerLimits {

    /** The cap a player with no higher limit node gets when {@code mobstack.spawner.limits.default} is unset. */
    public static final int DEFAULT_CAP = 10;

    private final Essence ess;

    /**
     * Reads the cap off the live config and the spawner store.
     *
     * @param ess the plugin
     */
    public SpawnerLimits(final Essence ess) {
        this.ess = ess;
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** Whether the cap is enforced at all. */
    public boolean enabled() {
        return this.config().getBoolean("mobstack.spawner.limits.enabled", false);
    }

    /** The cap a player with no limit node of their own gets. */
    public int defaultCap() {
        return Math.max(0, this.config().getInt("mobstack.spawner.limits.default", DEFAULT_CAP));
    }

    /**
     * The most spawner blocks one player may own: the default cap, or the highest
     * {@code essence.spawner.limit.<n>} node they hold when that is larger.
     *
     * @param user the player placing the spawner
     * @return the cap that applies to them
     */
    public int capFor(final User user) {
        int cap = this.defaultCap();
        for (final PermissionAttachmentInfo info : user.getBase().getEffectivePermissions()) {
            if (!info.getValue()) {
                continue;
            }
            final String node = info.getPermission();
            if (node == null || !node.startsWith(SpawnerAccess.LIMIT_PREFIX)) {
                continue;
            }
            try {
                cap = Math.max(cap, Integer.parseInt(node.substring(SpawnerAccess.LIMIT_PREFIX.length())));
            } catch (final NumberFormatException notANumber) {
                // A node such as the bypass one carries no number and grants no cap of its own.
            }
        }
        return cap;
    }

    /**
     * How many spawner blocks a player owns.
     *
     * @param owner the player the spawners were placed by
     * @return the count of registered spawner blocks carrying that owner
     */
    public int ownedCount(final UUID owner) {
        final String id = owner.toString();
        int count = 0;
        for (final SpawnerEntry entry : this.ess.getSpawners().all()) {
            if (id.equals(entry.getOwner())) {
                count++;
            }
        }
        return count;
    }

    /**
     * Whether the cap does not apply to this player.
     *
     * @param user the player placing the spawner
     * @return true when they may place without being counted
     */
    public boolean bypassed(final User user) {
        return SpawnerAccess.allows(user, SpawnerAccess.LIMIT_BYPASS);
    }
}
