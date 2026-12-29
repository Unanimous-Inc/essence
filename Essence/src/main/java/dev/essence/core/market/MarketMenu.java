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
package dev.essence.core.market;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.NumberUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The market screens: a paged browse view of every listing a player may see, and a confirmation screen for one
 * purchase.
 *
 * <p>Both screens are read-only inventories owned by this holder; {@link MarketListener} turns a click on a listing
 * into a confirmation screen and a click on the confirmation button into {@link Market#buy(Player, MarketEntry)}.</p>
 */
public final class MarketMenu implements InventoryHolder {

    /** Which screen the holder describes. */
    public enum View {
        BROWSE, CONFIRM
    }

    public static final int PAGE_SIZE = 45;
    public static final int SLOT_PREVIOUS = 45;
    public static final int SLOT_CLOSE = 49;
    public static final int SLOT_NEXT = 53;
    public static final int SLOT_CONFIRM = 11;
    public static final int SLOT_CONFIRM_ITEM = 13;
    public static final int SLOT_CANCEL = 15;

    private final View view;
    private final int page;
    private final List<String> ids;
    private final String selectedId;
    private final Inventory inventory;

    private MarketMenu(final View view, final int page, final List<String> ids, final String selectedId,
                       final String title) {
        this.view = view;
        this.page = page;
        this.ids = Collections.unmodifiableList(new ArrayList<>(ids));
        this.selectedId = selectedId;
        this.inventory = Bukkit.createInventory(this, 54, title);
    }

    /**
     * Builds the browse screen for a viewer, showing only the listings their permissions allow.
     *
     * @param ess    the plugin
     * @param viewer the player browsing
     * @param page   the zero-based page requested
     * @return the built screen, already filled
     */
    public static MarketMenu browse(final Essence ess, final Player viewer, final int page) {
        final Market market = ess.getMarket();
        final User user = ess.getUser(viewer);
        final boolean canBrowse = viewer.hasPermission("essence.market");
        final List<MarketEntry> visible = new ArrayList<>();
        for (final MarketEntry entry : market.all().values()) {
            if (!entry.isVisibleTo(viewer)) {
                continue;
            }
            if (canBrowse || entry.getSeller().equals(viewer.getUniqueId())) {
                visible.add(entry);
            }
        }
        final int maxPage = Math.max(0, (visible.size() - 1) / PAGE_SIZE);
        final int safePage = Math.max(0, Math.min(page, maxPage));
        final List<String> pageIds = new ArrayList<>();
        for (int index = safePage * PAGE_SIZE; index < visible.size() && index < (safePage + 1) * PAGE_SIZE;
             index++) {
            pageIds.add(visible.get(index).getId());
        }
        final String title = text(ess, user, "marketGuiBrowseTitle");
        final MarketMenu menu = new MarketMenu(View.BROWSE, safePage, pageIds, null, title);
        menu.fillBrowse(ess, viewer, user, visible.size());
        return menu;
    }

    /**
     * Builds the confirmation screen for one listing.
     *
     * @param ess    the plugin
     * @param viewer the player confirming the purchase
     * @param entry  the listing they picked
     * @return the built screen, already filled
     */
    public static MarketMenu confirm(final Essence ess, final Player viewer, final MarketEntry entry) {
        final User user = ess.getUser(viewer);
        final String title = text(ess, user, "marketGuiConfirmTitle");
        final MarketMenu menu = new MarketMenu(View.CONFIRM, 0, Collections.singletonList(entry.getId()),
                entry.getId(), title);
        menu.fillConfirm(ess, user, entry);
        return menu;
    }

    private void fillBrowse(final Essence ess, final Player viewer, final User user, final int total) {
        final ItemStack pane = icon(paneMaterial(), " ");
        for (int slot = 0; slot < 54; slot++) {
            this.inventory.setItem(slot, pane);
        }
        final Market market = ess.getMarket();
        final long now = System.currentTimeMillis();
        final long wait = market.cooldownRemaining(viewer.getUniqueId());
        for (int index = 0; index < this.ids.size(); index++) {
            final MarketEntry entry = market.get(this.ids.get(index));
            if (entry == null) {
                continue;
            }
            final ItemStack shown = entry.getItem().clone();
            final ItemMeta meta = shown.getItemMeta();
            if (meta != null) {
                final List<String> lore = new ArrayList<>();
                lore.add(text(ess, user, "marketGuiListingPrice", NumberUtil.displayCurrency(entry.getPrice(), ess)));
                lore.add(text(ess, user, "marketGuiListingSeller", entry.getSellerName()));
                lore.add(text(ess, user, "marketGuiListingExpires",
                        remaining(Math.max(0L, entry.getExpiresAt() - now))));
                if (wait > 0L) {
                    lore.add(text(ess, user, "marketGuiCooldown", DurationFormat.formatSeconds(wait)));
                }
                lore.add(text(ess, user, "marketGuiListingClick"));
                meta.setLore(lore);
                shown.setItemMeta(meta);
            }
            this.inventory.setItem(index, shown);
        }
        if (this.page > 0) {
            this.inventory.setItem(SLOT_PREVIOUS, icon(arrowMaterial(), text(ess, user, "marketGuiPrevious")));
        }
        this.inventory.setItem(SLOT_CLOSE, icon(closeMaterial(), text(ess, user, "marketGuiClose")));
        if ((this.page + 1) * PAGE_SIZE < total) {
            this.inventory.setItem(SLOT_NEXT, icon(arrowMaterial(), text(ess, user, "marketGuiNext")));
        }
    }

    private void fillConfirm(final Essence ess, final User user, final MarketEntry entry) {
        final ItemStack pane = icon(paneMaterial(), " ");
        for (int slot = 0; slot < 54; slot++) {
            this.inventory.setItem(slot, pane);
        }
        final ItemStack shown = entry.getItem().clone();
        final ItemMeta shownMeta = shown.getItemMeta();
        if (shownMeta != null) {
            final List<String> lore = new ArrayList<>();
            lore.add(text(ess, user, "marketGuiListingPrice", NumberUtil.displayCurrency(entry.getPrice(), ess)));
            lore.add(text(ess, user, "marketGuiListingSeller", entry.getSellerName()));
            shownMeta.setLore(lore);
            shown.setItemMeta(shownMeta);
        }
        this.inventory.setItem(SLOT_CONFIRM_ITEM, shown);
        final ItemStack confirm = icon(confirmMaterial(), text(ess, user, "marketGuiConfirmBuy"));
        final ItemMeta confirmMeta = confirm.getItemMeta();
        if (confirmMeta != null) {
            final List<String> lore = new ArrayList<>();
            lore.add(text(ess, user, "marketGuiListingPrice", NumberUtil.displayCurrency(entry.getPrice(), ess)));
            confirmMeta.setLore(lore);
            confirm.setItemMeta(confirmMeta);
        }
        this.inventory.setItem(SLOT_CONFIRM, confirm);
        this.inventory.setItem(SLOT_CANCEL, icon(cancelMaterial(), text(ess, user, "marketGuiCancel")));
    }

    private static String text(final Essence ess, final User user, final String key, final Object... args) {
        final String raw = user.playerTl(key, args);
        return ess.getAdventureFacet().adventureToLegacy(ess.getAdventureFacet().deserializeMiniMessage(raw));
    }

    private static String remaining(final long millis) {
        final long minutes = millis / 60_000L;
        if (minutes >= 60L) {
            return (minutes / 60L) + "h " + (minutes % 60L) + "m";
        }
        return minutes + "m";
    }

    private static ItemStack icon(final Material material, final String name) {
        final ItemStack stack = new ItemStack(material, 1);
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            stack.setItemMeta(meta);
        }
        return stack;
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

    private static Material confirmMaterial() {
        return pick("LIME_STAINED_GLASS_PANE", "EMERALD_BLOCK", "EMERALD");
    }

    private static Material cancelMaterial() {
        return pick("RED_STAINED_GLASS_PANE", "REDSTONE_BLOCK", "REDSTONE");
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

    /** The zero-based page the browse screen is showing. */
    public int getPage() {
        return this.page;
    }

    /** The listing ids on this screen, in slot order. */
    public List<String> getIds() {
        return this.ids;
    }

    /** The listing the confirmation screen is about, or null on the browse screen. */
    public String getSelectedId() {
        return this.selectedId;
    }
}
