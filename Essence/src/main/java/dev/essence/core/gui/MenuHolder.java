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

import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Holds the state of an open Essence menu inventory. */
public final class MenuHolder implements InventoryHolder {

    /** The available menu types. */
    public enum Type {
        MAIN, HOMES, WARPS, KITS, TELEPORT, ECONOMY_PLAYER, MODERATION,
        PLAYERS, PLAYER_DETAIL, CATEGORIES, COMMANDS, WARNINGS, SEARCH,
        HOME_DETAIL, WARP_DETAIL, REQUESTS, CONFIG, KIT_DETAIL, EXP, JAILS,
        JAIL_DETAIL, JAILED_PLAYERS, SETTINGS, CONFIG_FILES, CONFIG_KEYS, CONFIG_LIST,
        WARNINGS_DETAIL, MUTES, BANS, WORLDS, WORLD_DETAIL, MAIL, MAIL_DETAIL, PERMISSIONS, CONFIG_LIVE, MODULES,
        HOLOGRAMS, HOLOGRAM_DETAIL, NPCS, NPC_DETAIL, REWARDS, REPORTS, KIT_SETTINGS, KIT_SETTINGS_DETAIL,
        WARP_SETTINGS, WARP_SETTINGS_DETAIL, QUESTS, MODULE_SETTINGS, TICKETS, TICKET_DETAIL
    }

    /** Slots reserved for the entries (6-row inventory). */
    public static final int PAGE_SIZE = 45;
    public static final int SLOT_BACK = 49;
    public static final int SLOT_PREVIOUS = 45;
    public static final int SLOT_NEXT = 53;
    public static final int SLOT_CLOSE = 50;
    /** A screen-specific action, e.g. the requests tab or a kit built from the kits screen. */
    public static final int SLOT_ACTION = 48;
    /** A second screen-specific action, e.g. the jailed-players tab. */
    public static final int SLOT_ACTION_2 = 46;
    /** Further screen tabs, e.g. the warnings and mutes lists on the moderation screen. */
    public static final int SLOT_ACTION_3 = 47;
    public static final int SLOT_ACTION_4 = 51;
    /** The bans tab on the moderation screen. */
    public static final int SLOT_ACTION_5 = 52;

    private final Type type;
    private final int page;
    private final List<String> entries;
    private final String target;
    private final String category;
    private final Type parent;
    private final Inventory inventory;

    public MenuHolder(final Type type, final int page, final List<String> entries, final String title) {
        this(type, page, entries, title, null, null, Type.MAIN);
    }

    public MenuHolder(final Type type, final int page, final List<String> entries, final String title,
                      final String target, final String category, final Type parent) {
        this.type = type;
        this.page = page;
        this.entries = entries == null ? Collections.<String>emptyList() : new ArrayList<>(entries);
        this.target = target;
        this.category = category;
        this.parent = parent == null ? Type.MAIN : parent;
        this.inventory = Bukkit.createInventory(this, 54, title);
    }

    public Type getType() {
        return type;
    }

    public int getPage() {
        return page;
    }

    public List<String> getEntries() {
        return Collections.unmodifiableList(entries);
    }

    /** Name of the player being inspected in a PLAYER_DETAIL menu, or null. */
    public String getTarget() {
        return target;
    }

    /** Command category id shown in a COMMANDS menu, or null. */
    public String getCategory() {
        return category;
    }

    /** Menu to return to with the Back button. */
    public Type getParent() {
        return parent;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
