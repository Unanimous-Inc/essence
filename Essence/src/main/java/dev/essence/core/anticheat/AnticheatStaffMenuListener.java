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
import dev.essence.core.User;
import dev.essence.core.modules.CoreModule;
import dev.essence.legacy.api.events.VanishStatusChangeEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;

/**
 * Handles clicks on the staff screen: choosing a player, then freezing, vanishing or teleporting to them.
 *
 * <p>Runs at {@code LOWEST} so the screen cancels before anti-build hears about the click; every button checks the
 * node it needs and answers with it when missing.</p>
 */
public final class AnticheatStaffMenuListener implements Listener {

    private final Essence ess;

    public AnticheatStaffMenuListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(final InventoryClickEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof AnticheatStaffMenu) || !(event.getWhoClicked() instanceof Player)) {
            return;
        }
        final boolean alreadyCancelled = event.isCancelled();
        event.setCancelled(true);
        if (alreadyCancelled || !this.ess.getModules().isEnabled(CoreModule.ANTICHEAT)) {
            return;
        }
        if (event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        final Player player = (Player) event.getWhoClicked();
        final User viewer = this.ess.getUser(player);
        if (viewer == null) {
            return;
        }
        final AnticheatStaffMenu menu = (AnticheatStaffMenu) holder;
        final int slot = event.getRawSlot();
        if (slot == AnticheatStaffMenu.SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        if (menu.getView() == AnticheatStaffMenu.View.LIST) {
            if (slot == AnticheatStaffMenu.SLOT_PREVIOUS) {
                this.openList(player, Math.max(0, menu.getPage() - 1));
                return;
            }
            if (slot == AnticheatStaffMenu.SLOT_NEXT) {
                this.openList(player, menu.getPage() + 1);
                return;
            }
            if (slot >= menu.getEntries().size()) {
                return;
            }
            final String target = menu.getEntries().get(slot);
            player.openInventory(AnticheatStaffMenu.detail(this.ess, player, target, menu.getPage()).getInventory());
            return;
        }
        if (slot == AnticheatStaffMenu.SLOT_BACK) {
            this.openList(player, menu.getPage());
            return;
        }
        final Player target = menu.getTarget() == null ? null : Bukkit.getPlayerExact(menu.getTarget());
        if (target == null) {
            viewer.sendTl("anticheatTargetGone", menu.getTarget() == null ? "" : menu.getTarget());
            this.openList(player, menu.getPage());
            return;
        }
        final User targetUser = this.ess.getUser(target);
        if (targetUser == null) {
            this.openList(player, menu.getPage());
            return;
        }
        if (slot == AnticheatStaffMenu.SLOT_FREEZE) {
            this.freeze(player, viewer, target, targetUser, menu);
            return;
        }
        if (slot == AnticheatStaffMenu.SLOT_VANISH) {
            this.vanish(player, viewer, target, targetUser, menu);
            return;
        }
        if (slot == AnticheatStaffMenu.SLOT_TELEPORT) {
            this.teleport(player, viewer, target, menu);
        }
    }

    private void openList(final Player player, final int page) {
        player.openInventory(AnticheatStaffMenu.list(this.ess, player, page).getInventory());
    }

    private void freeze(final Player player, final User viewer, final Player target, final User targetUser,
                        final AnticheatStaffMenu menu) {
        final String node = viewer.getBase().getUniqueId().equals(target.getUniqueId())
                ? "essence.freeze" : "essence.freeze.others";
        if (!viewer.isAuthorized(node)) {
            viewer.sendTl("noPerm", node);
            return;
        }
        final boolean now = !targetUser.isFreeze();
        if (now && targetUser.isAuthorized("essence.freeze.exempt")) {
            viewer.sendTl("anticheatFreezeExempt", target.getDisplayName());
            return;
        }
        this.ess.getAnticheat().setFrozen(targetUser, now);
        viewer.sendTl(now ? "anticheatFroze" : "anticheatUnfroze", target.getDisplayName());
        if (!viewer.getBase().getUniqueId().equals(target.getUniqueId())) {
            targetUser.sendTl(now ? "anticheatFrozenYou" : "anticheatUnfrozenYou");
        }
        player.openInventory(AnticheatStaffMenu.detail(this.ess, player, menu.getTarget(), menu.getPage()).getInventory());
    }

    private void vanish(final Player player, final User viewer, final Player target, final User targetUser,
                        final AnticheatStaffMenu menu) {
        final String node = viewer.getBase().getUniqueId().equals(target.getUniqueId())
                ? "essence.vanish" : "essence.vanish.others";
        if (!viewer.isAuthorized(node)) {
            viewer.sendTl("noPerm", node);
            return;
        }
        final boolean enabled = !targetUser.isVanished();
        final VanishStatusChangeEvent event = new VanishStatusChangeEvent(targetUser, viewer, enabled);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            viewer.sendTl("anticheatVanishRefused", target.getDisplayName());
            return;
        }
        targetUser.setVanished(enabled);
        viewer.sendTl(enabled ? "anticheatVanished" : "anticheatUnvanished", target.getDisplayName());
        if (!viewer.getBase().getUniqueId().equals(target.getUniqueId())) {
            targetUser.sendTl(enabled ? "anticheatVanishedYou" : "anticheatUnvanishedYou");
        }
        player.openInventory(AnticheatStaffMenu.detail(this.ess, player, menu.getTarget(), menu.getPage()).getInventory());
    }

    private void teleport(final Player player, final User viewer, final Player target, final AnticheatStaffMenu menu) {
        if (!viewer.isAuthorized("essence.tp.others")) {
            viewer.sendTl("noPerm", "essence.tp.others");
            return;
        }
        if (!targetUser(target).isTeleportEnabled()) {
            viewer.sendTl("teleportDisabled", target.getDisplayName());
            return;
        }
        player.closeInventory();
        player.teleport(target.getLocation());
        viewer.sendTl("anticheatTeleported", target.getDisplayName());
    }

    private User targetUser(final Player target) {
        return this.ess.getUser(target);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof AnticheatStaffMenu) {
            event.setCancelled(true);
        }
    }
}
