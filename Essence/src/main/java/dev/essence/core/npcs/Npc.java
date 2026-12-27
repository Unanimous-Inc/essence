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
package dev.essence.core.npcs;

import org.bukkit.entity.Player;

/**
 * One NPC: where it stands, what it looks like, the command it runs when clicked and who may see it.
 *
 * <p>The definition is immutable; an edit replaces the snapshot the store serves with a new instance, so a reader
 * that took the previous definition never sees it half-changed.</p>
 */
public final class Npc {

    private final String id;
    private final String world;
    private final double x;
    private final double y;
    private final double z;
    private final String name;
    private final String type;
    private final String command;
    private final String permission;
    private final int cooldownMs;

    /**
     * Builds one NPC definition.
     *
     * @param id         the lowercased id the NPC is stored under
     * @param world      the world name it stands in
     * @param x          the x coordinate
     * @param y          the y coordinate
     * @param z          the z coordinate
     * @param name       the display name, with its colour codes untranslated
     * @param type       the Bukkit entity type it spawns as, or an empty string for the configured default
     * @param command    the command run when it is clicked, or an empty string for none
     * @param permission the node a viewer needs, or an empty string when everyone may see it
     */
    public Npc(final String id, final String world, final double x, final double y, final double z,
               final String name, final String type, final String command, final String permission) {
        this(id, world, x, y, z, name, type, command, permission, -1);
    }

    /**
     * Builds one NPC definition with its own click cooldown.
     *
     * @param id         the lowercased id the NPC is stored under
     * @param world      the world it stands in
     * @param x          the x coordinate
     * @param y          the y coordinate
     * @param z          the z coordinate
     * @param name       the display name, with its colour codes untranslated
     * @param type       the Bukkit entity type it spawns as, or an empty string for the configured default
     * @param command    the command run when it is clicked, or an empty string for none
     * @param permission the node a viewer needs, or an empty string when everyone may see it
     * @param cooldownMs the minimum milliseconds between clicks by one player, or -1 to use the server default
     */
    public Npc(final String id, final String world, final double x, final double y, final double z,
               final String name, final String type, final String command, final String permission,
               final int cooldownMs) {
        this.id = id;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.name = name == null ? "" : name;
        this.type = type == null ? "" : type.trim();
        this.command = command == null ? "" : command.trim();
        this.permission = permission == null ? "" : permission.trim();
        this.cooldownMs = cooldownMs;
    }

    public String getId() {
        return this.id;
    }

    public String getWorld() {
        return this.world;
    }

    public double getX() {
        return this.x;
    }

    public double getY() {
        return this.y;
    }

    public double getZ() {
        return this.z;
    }

    public String getName() {
        return this.name;
    }

    public String getType() {
        return this.type;
    }

    public String getCommand() {
        return this.command;
    }

    public String getPermission() {
        return this.permission;
    }

    /**
     * The NPC's own click cooldown in milliseconds.
     *
     * @return the cooldown, or -1 when the NPC inherits the server default
     */
    public int getCooldownMs() {
        return this.cooldownMs;
    }

    /**
     * Whether a player is allowed to see and click this NPC.
     *
     * @param player the viewer
     * @return true when the NPC states no permission, or the player holds it
     */
    public boolean isVisibleTo(final Player player) {
        return this.permission.isEmpty() || player.hasPermission(this.permission);
    }
}
