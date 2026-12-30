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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.EnumUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;

/**
 * Opens the spawner upgrade screen when a player right-clicks a registered spawner, and buys the next tier from it.
 */
public final class SpawnerUpgradeListener implements Listener {

    private static final Material SPAWNER_BLOCK = EnumUtil.getMaterial("SPAWNER", "MOB_SPAWNER");

    private final Essence ess;

    /**
     * Listens for the plugin's spawner store.
     *
     * @param ess the plugin
     */
    public SpawnerUpgradeListener(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Opens the upgrade screen when a player right-clicks a registered spawner block.
     *
     * @param event the interaction
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(final PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        final Block block = event.getClickedBlock();
        if (block == null || block.getType() != SPAWNER_BLOCK) {
            return;
        }
        if (!this.ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            return;
        }
        final Location at = block.getLocation();
        if (this.ess.getSpawners().at(at) == null || !new SpawnerRules(this.ess).upgradesEnabled()) {
            return;
        }
        if (!this.ess.getUser(event.getPlayer()).isAuthorized("essence.spawner.upgrade")) {
            return;
        }
        final SpawnerUpgradeMenu menu = SpawnerUpgradeMenu.build(this.ess, event.getPlayer(), at);
        if (menu == null) {
            return;
        }
        event.setCancelled(true);
        event.getPlayer().openInventory(menu.getInventory());
    }

    /**
     * Handles a click on the upgrade screen: buying the next tier and closing it.
     *
     * @param event the click
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(final InventoryClickEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof SpawnerUpgradeMenu) || !(event.getWhoClicked() instanceof Player)) {
            return;
        }
        final boolean alreadyCancelled = event.isCancelled();
        event.setCancelled(true);
        if (alreadyCancelled || event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        final Player player = (Player) event.getWhoClicked();
        final SpawnerUpgradeMenu menu = (SpawnerUpgradeMenu) holder;
        final int slot = event.getRawSlot();
        if (slot == SpawnerUpgradeMenu.SLOT_CLOSE) {
            player.closeInventory();
            return;
        }
        if (slot != SpawnerUpgradeMenu.SLOT_NEXT) {
            return;
        }
        final User shopper = this.ess.getUser(player);
        if (!SpawnerAccess.allows(shopper, SpawnerAccess.UPGRADE)) {
            shopper.sendTl("spawnerNoUpgrade");
            return;
        }
        final SpawnerEntry before = this.ess.getSpawners().at(menu.getBlock());
        final int next = before == null ? 0 : before.getTier() + 1;
        final SpawnerUpgrades.Result result = this.ess.getUpgrades().buy(player, menu.getBlock());
        this.answer(player, result, next);
        final SpawnerUpgradeMenu rebuilt = SpawnerUpgradeMenu.build(this.ess, player, menu.getBlock());
        if (rebuilt == null) {
            player.closeInventory();
        } else {
            player.openInventory(rebuilt.getInventory());
        }
    }

    private void answer(final Player player, final SpawnerUpgrades.Result result, final int next) {
        final User user = this.ess.getUser(player);
        final SpawnerRules rules = new SpawnerRules(this.ess);
        switch (result) {
            case BOUGHT:
                user.sendTl("spawnerUpgradeBought", next);
                break;
            case MAX_TIER:
                user.sendTl("spawnerUpgradeMaxTier", this.topTier());
                break;
            case CANNOT_PAY:
                final String item = rules.tierItem(next);
                if (item.isEmpty()) {
                    user.sendTl("spawnerUpgradeNoMoney", rules.tierCost(next));
                } else {
                    user.sendTl("spawnerUpgradeNoItems", rules.tierItemAmount(next), item);
                }
                break;
            case OFF:
                user.sendTl("spawnerUpgradeOff");
                break;
            case NO_SPAWNER:
            default:
                user.sendTl("spawnerUpgradeNone");
                break;
        }
    }

    private int topTier() {
        return new SpawnerRules(this.ess).maxTier();
    }

    /**
     * Stops a drag from moving items into or out of the upgrade screen.
     *
     * @param event the drag
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(final InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof SpawnerUpgradeMenu) {
            event.setCancelled(true);
        }
    }
}
