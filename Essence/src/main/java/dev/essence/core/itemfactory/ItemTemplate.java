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
package dev.essence.core.itemfactory;

import org.bukkit.inventory.ItemStack;

/**
 * One named item template read from {@code items.yml}.
 */
public final class ItemTemplate {

    private final String id;
    private final ItemStack item;
    private final String permission;

    /**
     * Creates a template.
     *
     * @param id the template id
     * @param item the item the template gives
     * @param permission the permission a viewer needs to see it in the menu
     */
    public ItemTemplate(final String id, final ItemStack item, final String permission) {
        this.id = id;
        this.item = item.clone();
        this.permission = permission;
    }

    /**
     * The template id.
     *
     * @return the id
     */
    public String id() {
        return this.id;
    }

    /**
     * A copy of the template's item so a caller cannot mutate the served snapshot.
     *
     * @return a copy of the item
     */
    public ItemStack item() {
        return this.item.clone();
    }

    /**
     * The permission a viewer needs to see this template in the menu.
     *
     * @return the permission node
     */
    public String permission() {
        return this.permission;
    }
}
