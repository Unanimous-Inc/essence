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
package dev.essence.core.anticheat;

import dev.essence.core.Essence;
import dev.essence.core.I18n;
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

/**
 * The staff screen: a paged list of the online players, and one player's freeze, vanish and teleport buttons.
 *
 * <p>A vanished player is left off the list unless the viewer holds {@code essence.vanish.see}; the buttons open
 * regardless of the viewer's nodes so a click answers with the node it needs rather than the button silently
 * disappearing.</p>
 */
public final class AnticheatStaffMenu implements InventoryHolder {

    /** Which screen the holder describes. */
    public enum View {
        LIST, DETAIL
    }

    public static final int PAGE_SIZE = 45;
    public static final int SLOT_PREVIOUS = 45;
    public static final int SLOT_BACK = 48;
    public static final int SLOT_CLOSE = 49;
    public static final int SLOT_NEXT = 53;
    public static final int SLOT_FREEZE = 20;
    public static final int SLOT_VANISH = 22;
    public static final int SLOT_TELEPORT = 24;

    private final View view;
    private final int page;
    private final String target;
    private final List<String> entries;
    private final Inventory inventory;

    private AnticheatStaffMenu(final View view, final int page, final String target, final List<String> entries,
                               final String title) {
        this.view = view;
        this.page = page;
        this.target = target;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        this.inventory = Bukkit.createInventory(this, 54, title);
    }

    /**
     * Builds the paged list of online players a viewer may see.
     *
     * @param ess the plugin
     * @param viewer the staff member opening the screen
     * @param requestedPage the zero-based page asked for
     * @return the built screen, already filled
     */
    public static AnticheatStaffMenu list(final Essence ess, final Player viewer, final int requestedPage) {
        final List<String> all = visiblePlayers(ess, viewer);
        final int maxPage = Math.max(0, (all.size() - 1) / PAGE_SIZE);
        final int page = Math.max(0, Math.min(requestedPage, maxPage));
        final List<String> names = new ArrayList<>();
        for (int index = page * PAGE_SIZE; index < all.size() && index < (page + 1) * PAGE_SIZE; index++) {
            names.add(all.get(index));
        }
        final String title = I18n.tlLiteral("anticheatStaffTitle", String.valueOf(all.size()));
        final AnticheatStaffMenu menu = new AnticheatStaffMenu(View.LIST, page, null, names, title);
        menu.fillList(ess, viewer, all.size());
        return menu;
    }

    /**
     * Builds one player's action screen.
     *
     * @param ess the plugin
     * @param viewer the staff member opening the screen
     * @param targetName the player whose actions are shown
     * @return the built screen, or the list when that player is no longer online
     */
    public static AnticheatStaffMenu detail(final Essence ess, final Player viewer, final String targetName,
                                            final int page) {
        final Player target = targetName == null ? null : Bukkit.getPlayerExact(targetName);
        if (target == null) {
            return list(ess, viewer, page);
        }
        final User targetUser = ess.getUser(target);
        final String title = I18n.tlLiteral("anticheatStaffDetailTitle", targetName);
        final AnticheatStaffMenu menu = new AnticheatStaffMenu(View.DETAIL, page, targetName,
                Collections.<String>emptyList(), title);
        menu.fillDetail(ess, viewer, target, targetUser);
        return menu;
    }

    /** Online players visible to the viewer, sorted by name. */
    public static List<String> visiblePlayers(final Essence ess, final Player viewer) {
        final List<String> names = new ArrayList<>();
        final User viewerUser = ess.getUser(viewer);
        final boolean seeVanished = viewerUser != null && viewerUser.isAuthorized("essence.vanish.see");
        final boolean listVanished = ess.getAnticheat() != null
                && ess.getAnticheat().vanishVisibleInStaffScreen();
        for (final Player online : Bukkit.getOnlinePlayers()) {
            if (online.getUniqueId().equals(viewer.getUniqueId())) {
                continue;
            }
            final User user = ess.getUser(online);
            if (user != null && user.isVanished() && !(listVanished && seeVanished)) {
                continue;
            }
            names.add(online.getName());
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private void fillList(final Essence ess, final Player viewer, final int total) {
        if (this.entries.isEmpty()) {
            this.inventory.setItem(22, item(Material.PAPER, I18n.tlLiteral("anticheatStaffEmpty"), null));
        }
        for (int index = 0; index < this.entries.size(); index++) {
            final String name = this.entries.get(index);
            final Player online = Bukkit.getPlayerExact(name);
            final List<String> lore = new ArrayList<>();
            if (online != null) {
                final User user = ess.getUser(online);
                if (user != null) {
                    if (user.isFreeze()) {
                        lore.add(I18n.tlLiteral("anticheatStaffPlayerFrozen"));
                    }
                    if (user.isVanished()) {
                        lore.add(I18n.tlLiteral("anticheatStaffPlayerVanished"));
                    }
                }
            }
            lore.add(I18n.tlLiteral("anticheatStaffPlayerClick"));
            this.inventory.setItem(index, item(Material.PLAYER_HEAD,
                    ChatColor.GOLD.toString() + ChatColor.BOLD + name, lore));
        }
        controls(this.page, total, true, false);
    }

    private void fillDetail(final Essence ess, final Player viewer, final Player target, final User targetUser) {
        final boolean frozen = targetUser != null && targetUser.isFreeze();
        final boolean vanished = targetUser != null && targetUser.isVanished();
        final List<String> targetLore = new ArrayList<>();
        targetLore.add(I18n.tlLiteral(frozen ? "anticheatStaffPlayerFrozen" : "anticheatStaffPlayerOnline"));
        if (vanished) {
            targetLore.add(I18n.tlLiteral("anticheatStaffPlayerVanished"));
        }
        this.inventory.setItem(13, item(Material.PLAYER_HEAD,
                ChatColor.GOLD.toString() + ChatColor.BOLD + target.getName(), targetLore));
        this.inventory.setItem(SLOT_FREEZE, item(Material.ICE,
                I18n.tlLiteral(frozen ? "anticheatStaffUnfreeze" : "anticheatStaffFreeze"), null));
        this.inventory.setItem(SLOT_VANISH, item(Material.GLASS,
                I18n.tlLiteral(vanished ? "anticheatStaffUnvanish" : "anticheatStaffVanish"), null));
        this.inventory.setItem(SLOT_TELEPORT, item(Material.ENDER_PEARL,
                I18n.tlLiteral("anticheatStaffTeleport"), null));
        this.inventory.setItem(SLOT_BACK, item(Material.ARROW, I18n.tlLiteral("anticheatStaffBack"), null));
        this.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, I18n.tlLiteral("anticheatStaffClose"), null));
    }

    private void controls(final int page, final int total, final boolean nav, final boolean back) {
        if (nav) {
            if (page > 0) {
                this.inventory.setItem(SLOT_PREVIOUS, item(Material.ARROW, I18n.tlLiteral("anticheatStaffPrevious"), null));
            }
            if ((page + 1) * PAGE_SIZE < total) {
                this.inventory.setItem(SLOT_NEXT, item(Material.ARROW, I18n.tlLiteral("anticheatStaffNext"), null));
            }
        }
        if (back) {
            this.inventory.setItem(SLOT_BACK, item(Material.ARROW, I18n.tlLiteral("anticheatStaffBack"), null));
        }
        this.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, I18n.tlLiteral("anticheatStaffClose"), null));
    }

    private static ItemStack item(final Material material, final String display, final List<String> lore) {
        final ItemStack stack = new ItemStack(material, 1);
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(display);
            if (lore != null && !lore.isEmpty()) {
                meta.setLore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Which screen this is. */
    public View getView() {
        return this.view;
    }

    /** The zero-based page shown. */
    public int getPage() {
        return this.page;
    }

    /** The player whose action screen this is, or null on the list. */
    public String getTarget() {
        return this.target;
    }

    /** The player names on this screen, in slot order. */
    public List<String> getEntries() {
        return this.entries;
    }

    @Override
    public Inventory getInventory() {
        return this.inventory;
    }
}
