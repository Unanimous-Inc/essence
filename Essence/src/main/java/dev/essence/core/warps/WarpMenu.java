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
package dev.essence.core.warps;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The warp menu: a paged list of the categories a player may see, and a paged list of the warps inside one
 * category.
 *
 * <p>Every entry is a read-only icon owned by this holder; {@link WarpMenuListener} turns a category click into
 * the category's warp list and a warp click into {@link WarpTeleporter#teleport(Essence, User, String)}.</p>
 */
public final class WarpMenu implements InventoryHolder {

    /** Which screen the holder describes. */
    public enum View {
        CATEGORIES, WARPS
    }

    public static final int PAGE_SIZE = 45;
    public static final int SLOT_PREVIOUS = 45;
    public static final int SLOT_CLOSE = 49;
    public static final int SLOT_NEXT = 53;

    private final View view;
    private final String category;
    private final int page;
    private final List<String> ids;
    private final Inventory inventory;

    private WarpMenu(final View view, final String category, final int page, final List<String> ids,
                     final String title) {
        this.view = view;
        this.category = category;
        this.page = page;
        this.ids = Collections.unmodifiableList(new ArrayList<>(ids));
        this.inventory = Bukkit.createInventory(this, 54, title);
    }

    /**
     * Builds the category screen for a viewer.
     *
     * @param ess the plugin
     * @param viewer the player opening the menu
     * @param page the zero-based page asked for
     * @return the built screen, already filled
     */
    public static WarpMenu categories(final Essence ess, final Player viewer, final int page) {
        final WarpCategories categories = new WarpCategories(ess);
        final Map<String, List<String>> visible = categories.visible(ess.getUser(viewer));
        final List<String> all = new ArrayList<>(visible.keySet());
        final int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        final int safePage = Math.max(0, Math.min(page, maxPage));
        final List<String> pageIds = slice(all, safePage);
        final WarpMenu menu = new WarpMenu(View.CATEGORIES, null, safePage, pageIds,
                text(ess, viewer, "warpsGuiTitle"));
        menu.fillCategories(ess, viewer, categories, visible, all.size());
        return menu;
    }

    /**
     * Builds the warp list of one category for a viewer.
     *
     * @param ess the plugin
     * @param viewer the player opening the menu
     * @param category the category id
     * @param page the zero-based page asked for
     * @return the built screen, already filled
     */
    public static WarpMenu warps(final Essence ess, final Player viewer, final String category, final int page) {
        final WarpCategories categories = new WarpCategories(ess);
        final List<String> all = categories.warpsIn(ess.getUser(viewer), category);
        final int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        final int safePage = Math.max(0, Math.min(page, maxPage));
        final List<String> pageIds = slice(all, safePage);
        final String title = ChatColor.translateAlternateColorCodes('&', categories.titleOf(category));
        final WarpMenu menu = new WarpMenu(View.WARPS, category, safePage, pageIds, title);
        menu.fillWarps(ess, viewer, all.size());
        return menu;
    }

    private static List<String> slice(final List<String> all, final int page) {
        final List<String> ids = new ArrayList<>();
        for (int index = page * PAGE_SIZE; index < all.size() && index < (page + 1) * PAGE_SIZE; index++) {
            ids.add(all.get(index));
        }
        return ids;
    }

    private void fillCategories(final Essence ess, final Player viewer, final WarpCategories categories,
                                final Map<String, List<String>> visible, final int total) {
        final ItemStack pane = icon(paneMaterial(), " ", null);
        for (int slot = 0; slot < 54; slot++) {
            this.inventory.setItem(slot, pane);
        }
        for (int index = 0; index < this.ids.size(); index++) {
            final String id = this.ids.get(index);
            final String iconName = categories.iconOf(id);
            Material material = iconName == null ? null : Material.matchMaterial(iconName);
            if (material == null) {
                material = fallbackIcon();
            }
            final String title = ChatColor.translateAlternateColorCodes('&', categories.titleOf(id));
            final List<String> lore = new ArrayList<>();
            lore.add(text(ess, viewer, "warpsCategoryCount", String.valueOf(visible.get(id).size())));
            lore.add(text(ess, viewer, "warpsGuiCategoryClick"));
            this.inventory.setItem(index, icon(material, title, lore));
        }
        controls(ess, viewer, total);
    }

    private void fillWarps(final Essence ess, final Player viewer, final int total) {
        final ItemStack pane = icon(paneMaterial(), " ", null);
        for (int slot = 0; slot < 54; slot++) {
            this.inventory.setItem(slot, pane);
        }
        for (int index = 0; index < this.ids.size(); index++) {
            final String warp = this.ids.get(index);
            final String iconName = ess.getWarps().getIcon(warp);
            Material material = iconName == null ? null : Material.matchMaterial(iconName);
            if (material == null) {
                material = fallbackIcon();
            }
            final String title = ess.getWarps().getTitle(warp);
            final List<String> lore = new ArrayList<>();
            lore.add(text(ess, viewer, "warpsGuiWarpClick"));
            this.inventory.setItem(index, icon(material,
                    ChatColor.translateAlternateColorCodes('&', title == null ? warp : title), lore));
        }
        controls(ess, viewer, total);
    }

    private void controls(final Essence ess, final Player viewer, final int total) {
        if (this.page > 0) {
            this.inventory.setItem(SLOT_PREVIOUS, icon(arrowMaterial(),
                    text(ess, viewer, "warpsGuiPrevious"), null));
        }
        this.inventory.setItem(SLOT_CLOSE, icon(closeMaterial(), text(ess, viewer, "warpsGuiClose"), null));
        if ((this.page + 1) * PAGE_SIZE < total) {
            this.inventory.setItem(SLOT_NEXT, icon(arrowMaterial(), text(ess, viewer, "warpsGuiNext"), null));
        }
    }

    private static String text(final Essence ess, final Player viewer, final String key, final Object... args) {
        final User user = ess.getUser(viewer);
        final String raw = user.playerTl(key, args);
        return ess.getAdventureFacet().adventureToLegacy(ess.getAdventureFacet().deserializeMiniMessage(raw));
    }

    private static ItemStack icon(final Material material, final String name, final List<String> lore) {
        final ItemStack stack = new ItemStack(material, 1);
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) {
                meta.setLore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static Material fallbackIcon() {
        return pick("PAPER", "STONE");
    }

    private static Material paneMaterial() {
        return pick("GRAY_STAINED_GLASS_PANE", "STAINED_GLASS_PANE", "GLASS");
    }

    private static Material arrowMaterial() {
        return pick("ARROW", "STONE");
    }

    private static Material closeMaterial() {
        return pick("BARRIER", "STONE");
    }

    private static Material pick(final String... names) {
        for (final String name : names) {
            final Material material = Material.matchMaterial(name);
            if (material != null) {
                return material;
            }
        }
        return Material.STONE;
    }

    @Override
    public Inventory getInventory() {
        return this.inventory;
    }

    /** Which screen this is. */
    public View getView() {
        return this.view;
    }

    /** The category the warp list belongs to, or null on the category screen. */
    public String getCategory() {
        return this.category;
    }

    /** The zero-based page shown. */
    public int getPage() {
        return this.page;
    }

    /** The category ids or warp names on this screen, in slot order. */
    public List<String> getIds() {
        return this.ids;
    }
}
