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
package dev.essence.core.gui;

/**
 * The permissions page's only write path: one node for one player, through a permissions plugin's own API.
 *
 * <p>Essence keeps no permissions of its own. A server without such a plugin gets an editor that reports itself
 * unavailable, and the page then says so instead of offering an item that could not work.</p>
 */
interface PermissionEditor {

    /**
     * Whether a permissions plugin is present and its API can be reached, asked at the moment the page is drawn so a
     * plugin loaded later is picked up without a restart.
     *
     * @return true when {@link #setPermission} can write
     */
    boolean isAvailable();

    /**
     * The plugin the page names when it explains where the answer comes from.
     *
     * @return the plugin's name, never null
     */
    String pluginName();

    /**
     * Writes one node for one player and reports when the plugin has finished with it.
     *
     * @param target the player's name
     * @param node the node to write, already validated against the declared permissions
     * @param value true to grant it, false to revoke it
     * @param afterWrite what to do once the plugin has answered, run on the server thread
     */
    void setPermission(String target, String node, boolean value, Runnable afterWrite);
}
