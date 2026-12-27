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
package dev.essence.core.claims;

import org.bukkit.Location;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One protected cuboid of blocks, owned by a player with a per-player trust list and three protection flags.
 *
 * <p>A claim is immutable: every change (a new owner, a trust entry, a flag, a sale price) builds a new instance,
 * and the store publishes the new map of claims only after the file holds the change.</p>
 */
public final class Claim {

    /** Trust permission that lets a player place and break blocks inside the claim. */
    public static final String PERMISSION_BUILD = "build";
    /** Trust permission that lets a player open containers inside the claim. */
    public static final String PERMISSION_CONTAINERS = "containers";
    /** Every permission a bare trust grants. */
    public static final Set<String> ALL_PERMISSIONS = Collections.unmodifiableSet(new LinkedHashSet<>(
            java.util.Arrays.asList(PERMISSION_BUILD, PERMISSION_CONTAINERS)));

    private final String name;
    private final UUID owner;
    private final String ownerName;
    private final String world;
    private final int minX;
    private final int minY;
    private final int minZ;
    private final int maxX;
    private final int maxY;
    private final int maxZ;
    private final boolean protectBuild;
    private final boolean protectContainers;
    private final boolean pvpAllowed;
    private final Map<UUID, Trust> trusted;
    private final BigDecimal forSale;

    Claim(final String name, final UUID owner, final String ownerName, final String world, final int minX,
            final int minY, final int minZ, final int maxX, final int maxY, final int maxZ, final boolean protectBuild,
            final boolean protectContainers, final boolean pvpAllowed, final Map<UUID, Trust> trusted,
            final BigDecimal forSale) {
        this.name = name;
        this.owner = owner;
        this.ownerName = ownerName == null ? "" : ownerName;
        this.world = world;
        this.minX = Math.min(minX, maxX);
        this.minY = Math.min(minY, maxY);
        this.minZ = Math.min(minZ, maxZ);
        this.maxX = Math.max(minX, maxX);
        this.maxY = Math.max(minY, maxY);
        this.maxZ = Math.max(minZ, maxZ);
        this.protectBuild = protectBuild;
        this.protectContainers = protectContainers;
        this.pvpAllowed = pvpAllowed;
        this.trusted = Collections.unmodifiableMap(trusted);
        this.forSale = forSale == null ? BigDecimal.ZERO : forSale;
    }

    public String getName() {
        return this.name;
    }

    public UUID getOwner() {
        return this.owner;
    }

    public String getOwnerName() {
        return this.ownerName;
    }

    public String getWorld() {
        return this.world;
    }

    public int getMinX() {
        return this.minX;
    }

    public int getMinY() {
        return this.minY;
    }

    public int getMinZ() {
        return this.minZ;
    }

    public int getMaxX() {
        return this.maxX;
    }

    public int getMaxY() {
        return this.maxY;
    }

    public int getMaxZ() {
        return this.maxZ;
    }

    public boolean isBuildProtected() {
        return this.protectBuild;
    }

    public boolean isContainerProtected() {
        return this.protectContainers;
    }

    public boolean isPvpAllowed() {
        return this.pvpAllowed;
    }

    public Map<UUID, Trust> getTrusted() {
        return this.trusted;
    }

    public BigDecimal getForSale() {
        return this.forSale;
    }

    /** Whether this claim is listed for another player to buy. */
    public boolean isForSale() {
        return this.forSale.signum() > 0;
    }

    /** How many blocks the cuboid holds, width times height times depth. */
    public long blocks() {
        return (long) (this.maxX - this.minX + 1) * (long) (this.maxY - this.minY + 1)
                * (long) (this.maxZ - this.minZ + 1);
    }

    /** Whether a location falls inside this claim's world and block bounds. */
    public boolean contains(final Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        return contains(location.getWorld().getName(), location.getBlockX(), location.getBlockY(),
                location.getBlockZ());
    }

    /** Whether a block coordinate in a world falls inside this claim. */
    public boolean contains(final String worldName, final int x, final int y, final int z) {
        return this.world.equals(worldName) && x >= this.minX && x <= this.maxX && y >= this.minY && y <= this.maxY
                && z >= this.minZ && z <= this.maxZ;
    }

    /**
     * Whether this claim's cuboid overlaps another claim's cuboid in the same world.
     */
    public boolean overlaps(final String otherWorld, final int otherMinX, final int otherMinY, final int otherMinZ,
            final int otherMaxX, final int otherMaxY, final int otherMaxZ) {
        if (!this.world.equals(otherWorld)) {
            return false;
        }
        return this.minX <= Math.max(otherMinX, otherMaxX) && this.maxX >= Math.min(otherMinX, otherMaxX)
                && this.minY <= Math.max(otherMinY, otherMaxY) && this.maxY >= Math.min(otherMinY, otherMaxY)
                && this.minZ <= Math.max(otherMinZ, otherMaxZ) && this.maxZ >= Math.min(otherMinZ, otherMaxZ);
    }

    /** Whether the player owns this claim. */
    public boolean isOwner(final UUID player) {
        return this.owner.equals(player);
    }

    /** Whether the player holds a trust permission on this claim. */
    public boolean isTrustedFor(final UUID player, final String permission) {
        final Trust trust = this.trusted.get(player);
        return trust != null && trust.getPermissions().contains(permission);
    }

    /** Whether the player may place and break blocks inside this claim. */
    public boolean canBuild(final UUID player) {
        if (!this.protectBuild || isOwner(player)) {
            return true;
        }
        return isTrustedFor(player, PERMISSION_BUILD);
    }

    /** Whether the player may open containers inside this claim. */
    public boolean canUseContainers(final UUID player) {
        if (!this.protectContainers || isOwner(player)) {
            return true;
        }
        return isTrustedFor(player, PERMISSION_CONTAINERS);
    }

    Claim withOwner(final UUID newOwner, final String newOwnerName) {
        return new Claim(this.name, newOwner, newOwnerName, this.world, this.minX, this.minY, this.minZ, this.maxX,
                this.maxY, this.maxZ, this.protectBuild, this.protectContainers, this.pvpAllowed, this.trusted,
                BigDecimal.ZERO);
    }

    Claim withTrusted(final UUID player, final Trust trust) {
        final Map<UUID, Trust> updated = new java.util.LinkedHashMap<>(this.trusted);
        if (trust == null) {
            updated.remove(player);
        } else {
            updated.put(player, trust);
        }
        return new Claim(this.name, this.owner, this.ownerName, this.world, this.minX, this.minY, this.minZ, this.maxX,
                this.maxY, this.maxZ, this.protectBuild, this.protectContainers, this.pvpAllowed, updated,
                this.forSale);
    }

    Claim withFlag(final String flag, final boolean value) {
        final boolean build = "build".equals(flag) ? value : this.protectBuild;
        final boolean containers = "containers".equals(flag) ? value : this.protectContainers;
        final boolean pvp = "pvp".equals(flag) ? value : this.pvpAllowed;
        return new Claim(this.name, this.owner, this.ownerName, this.world, this.minX, this.minY, this.minZ, this.maxX,
                this.maxY, this.maxZ, build, containers, pvp, this.trusted, this.forSale);
    }

    Claim withForSale(final BigDecimal price) {
        return new Claim(this.name, this.owner, this.ownerName, this.world, this.minX, this.minY, this.minZ, this.maxX,
                this.maxY, this.maxZ, this.protectBuild, this.protectContainers, this.pvpAllowed, this.trusted,
                price);
    }

    /** One trusted player and the permissions they hold on this claim. */
    public static final class Trust {
        private final String name;
        private final Set<String> permissions;

        Trust(final String name, final Set<String> permissions) {
            this.name = name == null ? "" : name;
            this.permissions = Collections.unmodifiableSet(new LinkedHashSet<>(permissions));
        }

        public String getName() {
            return this.name;
        }

        public Set<String> getPermissions() {
            return this.permissions;
        }
    }
}
