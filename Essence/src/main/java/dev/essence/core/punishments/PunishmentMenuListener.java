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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;

/** Handles clicks on the punishment history screen: page turns and close. */
public final class PunishmentMenuListener implements Listener {

    private final Essence ess;

    public PunishmentMenuListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(final InventoryClickEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof PunishmentMenu) || !(event.getWhoClicked() instanceof Player)) {
            return;
        }
        final boolean alreadyCancelled = event.isCancelled();
        event.setCancelled(true);
        if (alreadyCancelled || event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        final Player player = (Player) event.getWhoClicked();
        final PunishmentMenu menu = (PunishmentMenu) holder;
        final int slot = event.getRawSlot();
        if (slot == PunishmentMenu.SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        if (slot == PunishmentMenu.SLOT_PREVIOUS) {
            this.open(player, menu, Math.max(0, menu.getPage() - 1));
            return;
        }
        if (slot == PunishmentMenu.SLOT_NEXT) {
            this.open(player, menu, menu.getPage() + 1);
        }
    }

    private void open(final Player player, final PunishmentMenu menu, final int page) {
        final Punishments store = this.ess.getPunishments();
        final CommandSource sender = new CommandSource(this.ess, player);
        final long now = System.currentTimeMillis();
        final java.util.List<PunishmentEntry> visible = new java.util.ArrayList<>();
        final java.util.UUID target = this.ess.getUser(menu.getTargetName()).getBase().getUniqueId();
        for (final PunishmentEntry entry : store.history(target)) {
            if (PunishmentVisibility.visible(sender, entry, now)) {
                visible.add(entry);
            }
        }
        player.openInventory(PunishmentMenu.build(this.ess, player, menu.getTargetName(), visible, page)
                .getInventory());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof PunishmentMenu) {
            event.setCancelled(true);
        }
    }
}
