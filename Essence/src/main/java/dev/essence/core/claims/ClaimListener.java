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
package dev.essence.core.claims;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Arrays;
import java.util.UUID;

/**
 * Hears the claim wand clicks and refuses the protected actions other players try inside a claim.
 *
 * <p>The listener is registered only while the {@code claims} module is enabled, so switching the module off also
 * switches off the protection and the wand.</p>
 */
public final class ClaimListener implements Listener {

    /** The name on the wand item, stripped of colour, that tells it apart from an ordinary stick. */
    public static final String WAND_NAME = "Claim Wand";
    private static final String BYPASS_NODE = "essence.claim.bypass";

    private final Essence ess;
    private final Claims claims;

    /**
     * Builds the listener around the running plugin and its claim store.
     *
     * @param ess the plugin
     * @param claims the claim store
     */
    public ClaimListener(final Essence ess, final Claims claims) {
        this.ess = ess;
        this.claims = claims;
    }

    /**
     * Builds a fresh claim wand item.
     *
     * @return the wand
     */
    public static ItemStack wand() {
        final ItemStack item = new ItemStack(Material.STICK);
        final ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.GOLD + WAND_NAME);
            meta.setLore(Arrays.asList(ChatColor.GRAY + "Left-click one corner of your land.",
                    ChatColor.GRAY + "Right-click the other corner."));
            item.setItemMeta(meta);
        }
        return item;
    }

    /**
     * Whether an item is a claim wand.
     *
     * @param item the item, possibly null
     * @return true when it is a stick named as the claim wand
     */
    public static boolean isWand(final ItemStack item) {
        if (item == null || item.getType() != Material.STICK || !item.hasItemMeta()) {
            return false;
        }
        final ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        final String name = meta.getDisplayName();
        return name != null && ChatColor.stripColor(name).contains(WAND_NAME);
    }

    /**
     * Records a wand corner, or refuses a container someone untrusted is trying to open.
     *
     * @param event the interaction
     */
    @EventHandler(ignoreCancelled = true)
    public void onInteract(final PlayerInteractEvent event) {
        final Player player = event.getPlayer();
        if (isWand(event.getItem())) {
            if (event.getClickedBlock() == null) {
                return;
            }
            event.setCancelled(true);
            final boolean second = event.getAction() == Action.RIGHT_CLICK_BLOCK;
            if (event.getAction() != Action.LEFT_CLICK_BLOCK && !second) {
                return;
            }
            this.claims.select(player.getUniqueId(), event.getClickedBlock().getLocation(), second);
            final User user = this.ess.getUser(player);
            if (user == null) {
                return;
            }
            final int x = event.getClickedBlock().getX();
            final int y = event.getClickedBlock().getY();
            final int z = event.getClickedBlock().getZ();
            if (second) {
                final Claims.Selection selection = this.claims.selection(player.getUniqueId());
                final long blocks = selection == null ? 0L : selection.blocks();
                user.sendTl("claimPos2Set", String.valueOf(x), String.valueOf(y), String.valueOf(z),
                        String.valueOf(blocks));
            } else {
                user.sendTl("claimPos1Set", String.valueOf(x), String.valueOf(y), String.valueOf(z));
            }
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || !isContainer(event.getClickedBlock().getType())) {
            return;
        }
        final Claim claim = this.claims.at(event.getClickedBlock().getLocation());
        if (claim == null || !claim.isContainerProtected() || bypasses(player)) {
            return;
        }
        if (!claim.canUseContainers(player.getUniqueId())) {
            event.setCancelled(true);
            answer(player, "claimProtectContainers", claim.getName());
        }
    }

    /**
     * Refuses a block break inside a claim by a player without the build permission.
     *
     * @param event the break
     */
    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        if (!allowedToBuild(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    /**
     * Refuses a block placement inside a claim by a player without the build permission.
     *
     * @param event the placement
     */
    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(final BlockPlaceEvent event) {
        if (!allowedToBuild(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    /**
     * Refuses PvP between two players inside a claim whose pvp flag is off.
     *
     * @param event the damage
     */
    @EventHandler(ignoreCancelled = true)
    public void onEntityDamage(final EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        final Player attacker;
        if (event.getDamager() instanceof Player) {
            attacker = (Player) event.getDamager();
        } else if (event.getDamager() instanceof Projectile && ((Projectile) event.getDamager()).getShooter() instanceof Player) {
            attacker = (Player) ((Projectile) event.getDamager()).getShooter();
        } else {
            return;
        }
        final Claim claim = this.claims.at(event.getEntity().getLocation());
        if (claim == null || claim.isPvpAllowed() || bypasses(attacker)) {
            return;
        }
        event.setCancelled(true);
        answer(attacker, "claimProtectPvp", claim.getName());
    }

    private boolean allowedToBuild(final Player player, final org.bukkit.Location location) {
        final Claim claim = this.claims.at(location);
        if (claim == null || !claim.isBuildProtected() || bypasses(player)) {
            return true;
        }
        if (claim.canBuild(player.getUniqueId())) {
            return true;
        }
        answer(player, "claimProtectBuild", claim.getName());
        return false;
    }

    private static boolean bypasses(final Player player) {
        return player.hasPermission(BYPASS_NODE);
    }

    private void answer(final Player player, final String key, final String claimName) {
        final User user = this.ess.getUser(player);
        if (user == null) {
            return;
        }
        final UUID id = player.getUniqueId();
        if (id == null) {
            return;
        }
        user.sendTl(key, claimName);
    }

    private static boolean isContainer(final Material material) {
        if (material == null) {
            return false;
        }
        if (material.name().endsWith("_SHULKER_BOX")) {
            return true;
        }
        switch (material) {
            case CHEST:
            case TRAPPED_CHEST:
            case BARREL:
            case HOPPER:
            case DROPPER:
            case DISPENSER:
            case FURNACE:
            case BLAST_FURNACE:
            case SMOKER:
            case BREWING_STAND:
            case BEACON:
            case LECTERN:
                return true;
            default:
                return false;
        }
    }
}
