package dev.essence.core.protect;

import dev.essence.core.utils.EnumUtil;
import dev.essence.core.utils.MaterialUtil;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Item;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.WitherSkull;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.PortalCreateEvent;

import java.util.Set;

public class EssenceProtectBlockListener implements Listener {

    private static final Set<Material> WATER_TYPES = EnumUtil.getAllMatching(Material.class, "WATER", "STATIONARY_WATER");
    private static final Set<Material> LAVA_TYPES = EnumUtil.getAllMatching(Material.class, "LAVA", "STATIONARY_LAVA");

    final private IProtect prot;

    EssenceProtectBlockListener(final IProtect parent) {
        this.prot = parent;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockIgnite(final BlockIgniteEvent event) {
        if (event.getBlock().getType() == Material.OBSIDIAN || event.getBlock().getRelative(BlockFace.DOWN).getType() == Material.OBSIDIAN) {
            // Only an ignition that portal creation is being prevented for stops here. Falling through when it is not
            // keeps each key to its own rule: an obsidian floor is not a portal frame, so a fire on one is governed by
            // prevent.fire-spread and the two spread keys like any other block.
            if (prot.getSettingBool(ProtectConfig.prevent_portal_creation)) {
                event.setCancelled(true);
                this.answerIgniter(event, "light a portal");
                return;
            }
        }

        if (event.getCause().equals(BlockIgniteEvent.IgniteCause.SPREAD)) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_fire_spread));
            return;
        }

        if (event.getCause().equals(BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL)) {
            final boolean refuse = prot.getSettingBool(ProtectConfig.prevent_flint_fire);
            event.setCancelled(refuse);
            if (refuse) {
                this.answerIgniter(event, "light a fire");
            }
            return;
        }

        if (event.getCause().equals(BlockIgniteEvent.IgniteCause.LAVA)) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_lava_fire_spread));
            return;
        }
        if (event.getCause().equals(BlockIgniteEvent.IgniteCause.LIGHTNING)) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_lightning_fire_spread));
            return;
        }

        if (event.getCause().equals(BlockIgniteEvent.IgniteCause.FIREBALL)) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_fireball_fire));
        }
    }

    /**
     * Tells the player whose ignition was refused which action did not happen.
     *
     * <p>{@code BlockIgniteEvent#getPlayer} is null for every cause a player did not cause, so the cause has to be the
     * one that names them; the caller only reaches here for a cause it knows.</p>
     *
     * @param event the ignition being refused
     * @param action the action to name in the refusal
     */
    private void answerIgniter(final BlockIgniteEvent event, final String action) {
        if (event.getPlayer() != null) {
            prot.getEssence().getUser(event.getPlayer()).sendTl("protectPreventAction", action);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Item) {
            if (event.getCause() == EntityDamageEvent.DamageCause.FIRE || event.getCause() == EntityDamageEvent.DamageCause.FIRE_TICK || event.getCause() == EntityDamageEvent.DamageCause.LAVA) {
                event.setCancelled(prot.getSettingBool(ProtectConfig.disable_lava_item_dmg));
            }

            if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
                if (event.getDamager() instanceof TNTPrimed) {
                    event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_tnt_itemdmg));
                }

                if (event.getDamager() instanceof Creeper) {
                    event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_creeper_itemdmg));
                }

                if (event.getDamager() instanceof ExplosiveMinecart) {
                    event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_tntminecart_itemdmg));
                }

                if (event.getDamager() instanceof WitherSkull) {
                    event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_witherskull_itemdmg));
                }

                if (event.getDamager() instanceof Fireball) {
                    event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_fireball_itemdmg));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFromTo(final BlockFromToEvent event) {
        final Block block = event.getBlock();

        if (WATER_TYPES.contains(block.getType())) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_water_flow));
            return;
        }

        if (LAVA_TYPES.contains(block.getType())) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_lava_flow));
        }
    }

    /**
     * Stops a bucket being emptied into the world when the server prevents that.
     *
     * <p>Water only: lava has its own key in the config and its own flow check above. A {@code BlockFromToEvent}'s block
     * is the fluid a flow comes from, so the flow handler is the wrong place for this key: it used to ask that block
     * whether it was air, which a source fluid never is.</p>
     *
     * @param event the bucket being emptied
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(final PlayerBucketEmptyEvent event) {
        if (event.getBucket() == Material.WATER_BUCKET && prot.getSettingBool(ProtectConfig.prevent_water_bucket_flow)) {
            event.setCancelled(true);
            prot.getEssence().getUser(event.getPlayer()).sendTl("protectPreventAction", "empty a bucket");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBurn(final BlockBurnEvent event) {
        if (prot.getSettingBool(ProtectConfig.prevent_fire_spread)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortalLight(final PortalCreateEvent event) {
        if (event.getReason() == PortalCreateEvent.CreateReason.FIRE) {
            event.setCancelled(prot.getSettingBool(ProtectConfig.prevent_portal_creation));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerInteract(final PlayerInteractEvent event) {
        if (!event.getAction().equals(Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        final Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        final World.Environment environment = block.getWorld().getEnvironment();
        if (MaterialUtil.isBed(block.getType()) && !environment.equals(World.Environment.NORMAL)) {
            final boolean refuse = prot.getSettingBool(ProtectConfig.prevent_bed_explosion);
            event.setCancelled(refuse);
            if (refuse) {
                prot.getEssence().getUser(event.getPlayer()).sendTl("protectPreventBed");
            }
        }
    }
}
