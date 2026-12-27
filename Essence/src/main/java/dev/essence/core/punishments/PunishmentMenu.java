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
package dev.essence.core.punishments;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.utils.DateUtil;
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
 * The punishment history screen: one icon per entry the viewer is allowed to read, oldest first, paged.
 *
 * <p>The entries shown are already filtered by the caller ({@link Punishments#history(java.util.UUID)} narrowed to
 * the ones the viewer may read), so the screen never carries a line the viewer is not entitled to read.</p>
 */
public final class PunishmentMenu implements InventoryHolder {

    public static final int PAGE_SIZE = 45;
    public static final int SLOT_PREVIOUS = 45;
    public static final int SLOT_CLOSE = 49;
    public static final int SLOT_NEXT = 53;

    private final String targetName;
    private final int page;
    private final List<PunishmentEntry> entries;
    private final Inventory inventory;

    private PunishmentMenu(final String targetName, final int page, final List<PunishmentEntry> entries,
                           final String title) {
        this.targetName = targetName;
        this.page = page;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        this.inventory = Bukkit.createInventory(this, 54, title);
    }

    /**
     * Builds the history screen for a viewer.
     *
     * @param ess the plugin
     * @param viewer the player opening the screen
     * @param targetName the player whose history is shown
     * @param entries the entries the viewer may read
     * @param page the zero-based page asked for
     * @return the built screen, already filled
     */
    public static PunishmentMenu build(final Essence ess, final Player viewer, final String targetName,
                                       final List<PunishmentEntry> entries, final int page) {
        final User user = ess.getUser(viewer);
        final int maxPage = Math.max(0, (entries.size() - 1) / PAGE_SIZE);
        final int safePage = Math.max(0, Math.min(page, maxPage));
        final List<PunishmentEntry> shown = new ArrayList<>();
        for (int index = safePage * PAGE_SIZE; index < entries.size() && index < (safePage + 1) * PAGE_SIZE;
             index++) {
            shown.add(entries.get(index));
        }
        final PunishmentMenu menu = new PunishmentMenu(targetName, safePage, shown,
                text(ess, user, "punishmentsGuiTitle", targetName));
        menu.fill(ess, user, entries.size());
        return menu;
    }

    private void fill(final Essence ess, final User user, final int total) {
        final ItemStack pane = icon(paneMaterial(), " ", null);
        for (int slot = 0; slot < 54; slot++) {
            this.inventory.setItem(slot, pane);
        }
        for (int index = 0; index < this.entries.size(); index++) {
            final PunishmentEntry entry = this.entries.get(index);
            final List<String> lore = new ArrayList<>();
            lore.add(text(ess, user, "punishmentsGuiStaff", entry.getStaffName().isEmpty() ? "-" : entry.getStaffName()));
            lore.add(text(ess, user, "punishmentsGuiWhen", DateUtil.formatDateDiff(entry.getAt())));
            lore.add(text(ess, user, "punishmentsGuiReason", entry.getReason().isEmpty() ? "-" : entry.getReason()));
            lore.add(text(ess, user, entry.isActive(System.currentTimeMillis())
                    ? "punishmentsGuiActive" : "punishmentsGuiExpired"));
            this.inventory.setItem(index, icon(iconFor(entry.getType()), entry.getType().name(), lore));
        }
        if (this.page > 0) {
            this.inventory.setItem(SLOT_PREVIOUS, icon(arrowMaterial(),
                    text(ess, user, "punishmentsGuiPrevious"), null));
        }
        this.inventory.setItem(SLOT_CLOSE, icon(closeMaterial(), text(ess, user, "punishmentsGuiClose"), null));
        if ((this.page + 1) * PAGE_SIZE < total) {
            this.inventory.setItem(SLOT_NEXT, icon(arrowMaterial(),
                    text(ess, user, "punishmentsGuiNext"), null));
        }
    }

    private static String text(final Essence ess, final User user, final String key, final Object... args) {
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

    private static Material iconFor(final PunishmentType type) {
        switch (type) {
            case BAN:
            case TEMP_BAN:
                return pick("BARRIER", "STONE");
            case KICK:
                return pick("LEATHER_BOOT", "STONE");
            case MUTE:
            case TEMP_MUTE:
                return pick("NOTE_BLOCK", "STONE");
            case WARN:
                return pick("PAPER", "STONE");
            case JAIL:
            default:
                return pick("IRON_BARS", "STONE");
        }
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

    /** The player whose history this screen shows. */
    public String getTargetName() {
        return this.targetName;
    }

    /** The zero-based page shown. */
    public int getPage() {
        return this.page;
    }

    /** The entries on this page. */
    public List<PunishmentEntry> getEntries() {
        return this.entries;
    }
}
