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
package dev.essence.core.crates;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Hears the right-clicks on bound crate blocks and keeps the crate inventories locked while a preview or an opening
 * is on screen.
 *
 * <p>The listener is only registered while {@code modules.crates.enabled} is on, and every handler also checks the
 * toggle so a reload that switched the module off cannot leave one last event working. A bound block is always
 * cancelled when clicked, so its container never opens behind the crate.</p>
 */
public final class CrateListener implements Listener {

    private final Essence ess;

    /**
     * Creates the listener.
     *
     * @param ess the plugin
     */
    public CrateListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerInteract(final PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }
        if (!this.ess.getModules().isEnabled(CoreModule.CRATES)) {
            return;
        }
        final Crates crates = this.ess.getCrates();
        if (crates == null) {
            return;
        }
        final String boundId = crates.crateAt(event.getClickedBlock().getLocation());
        if (boundId == null) {
            return;
        }
        event.setCancelled(true);
        final Player player = event.getPlayer();
        if (crates.isOpening(player.getUniqueId())) {
            return;
        }
        final CommandSource source = new CommandSource(this.ess, player);
        if (!player.hasPermission("essence.crates.open")) {
            source.sendTl("noPerm", "essence.crates.open");
            return;
        }
        final CrateDefinition crate = crates.get(boundId);
        if (crate == null) {
            source.sendTl("cratesUnknown", boundId);
            return;
        }
        final ItemStack held = heldItem(player, event);
        final String keyCrate = CrateKey.crateIdOf(this.ess, held);
        if (keyCrate == null) {
            source.sendTl("cratesKeyRequired", crate.display());
            return;
        }
        if (!keyCrate.equals(crate.getId())) {
            source.sendTl("cratesWrongKey", crate.display());
            return;
        }
        consumeHeld(player, event, held);
        crates.open(player, crate, crates.roll(crate));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(final InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof CrateGui) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof CrateGui) {
            event.setCancelled(true);
        }
    }

    private static ItemStack heldItem(final Player player, final PlayerInteractEvent event) {
        final ItemStack fromEvent = event.getItem();
        if (fromEvent != null && fromEvent.getType() != Material.AIR) {
            return fromEvent;
        }
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            return player.getInventory().getItemInOffHand();
        }
        return player.getInventory().getItemInMainHand();
    }

    private static void consumeHeld(final Player player, final PlayerInteractEvent event, final ItemStack held) {
        final ItemStack remaining = held.getAmount() <= 1 ? null : new ItemStack(held.getType(), held.getAmount() - 1);
        if (remaining != null) {
            remaining.setItemMeta(held.getItemMeta());
        }
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            player.getInventory().setItemInOffHand(remaining);
        } else {
            player.getInventory().setItemInMainHand(remaining);
        }
    }
}
