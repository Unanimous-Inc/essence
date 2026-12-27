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
package dev.essence.core.enchants;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.RegistryUtil;
import org.bukkit.entity.Damageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Runs the custom enchantments stamped on the item a player used: a hit, a bow shot or a broken block rolls the
 * chance of every enchantment whose trigger matches that event and applies its effects.
 *
 * <p>The listener is registered only while {@code modules.enchants.enabled} is on and every handler checks the same
 * toggle. A hit enchantment's extra damage fires a nested damage event from the same attacker; the {@link #firing}
 * set keeps that nested event from rolling the same effects again.</p>
 */
public final class EnchantListener implements Listener {

    private static final int TICKS_PER_SECOND = 20;
    private static final PotionEffectType SLOWNESS = RegistryUtil.valueOf(PotionEffectType.class, "SLOW", "SLOWNESS");

    private final Essence ess;
    private final Random random = new Random();
    private final Set<UUID> firing = new HashSet<>();

    /**
     * Creates the listener.
     *
     * @param ess the plugin
     */
    public EnchantListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(final EntityDamageByEntityEvent event) {
        final Enchants enchants = this.enchants();
        if (enchants == null) {
            return;
        }
        final Entity damager = event.getDamager();
        final Player attacker;
        final EnchantTrigger trigger;
        if (damager instanceof Player) {
            attacker = (Player) damager;
            trigger = EnchantTrigger.HIT;
        } else if (damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof Player) {
            attacker = (Player) ((Projectile) damager).getShooter();
            trigger = EnchantTrigger.BOW_SHOT;
        } else {
            return;
        }
        final Entity victim = event.getEntity();
        if (victim == null || victim.getUniqueId().equals(attacker.getUniqueId())) {
            return;
        }
        if (!this.firing.add(attacker.getUniqueId())) {
            return;
        }
        try {
            final ItemStack item = attacker.getInventory().getItemInMainHand();
            this.fireCombat(enchants, attacker, victim, trigger, item);
        } finally {
            this.firing.remove(attacker.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(final BlockBreakEvent event) {
        final Enchants enchants = this.enchants();
        if (enchants == null) {
            return;
        }
        final Player player = event.getPlayer();
        final Map<String, Integer> applied = EnchantItem.read(this.ess, player.getInventory().getItemInMainHand());
        if (applied.isEmpty()) {
            return;
        }
        for (final Map.Entry<String, Integer> entry : applied.entrySet()) {
            final CustomEnchantment definition = enchants.get(entry.getKey());
            if (definition == null || definition.getTrigger() != EnchantTrigger.BLOCK_BREAK) {
                continue;
            }
            if (!this.triggers(definition)) {
                continue;
            }
            final int level = entry.getValue().intValue();
            for (final EnchantEffect effect : definition.getEffects()) {
                final double amount = effect.scaledAmount(level);
                if (effect.getType() == EnchantEffect.Type.EXP) {
                    player.giveExp((int) Math.round(amount));
                } else if (effect.getType() == EnchantEffect.Type.HEAL) {
                    player.heal(amount);
                }
            }
        }
    }

    private void fireCombat(final Enchants enchants, final Player attacker, final Entity victim,
            final EnchantTrigger trigger, final ItemStack item) {
        final Map<String, Integer> applied = EnchantItem.read(this.ess, item);
        if (applied.isEmpty()) {
            return;
        }
        for (final Map.Entry<String, Integer> entry : applied.entrySet()) {
            final CustomEnchantment definition = enchants.get(entry.getKey());
            if (definition == null || definition.getTrigger() != trigger) {
                continue;
            }
            if (!this.triggers(definition)) {
                continue;
            }
            final int level = entry.getValue().intValue();
            for (final EnchantEffect effect : definition.getEffects()) {
                switch (effect.getType()) {
                    case DAMAGE:
                        if (victim instanceof Damageable) {
                            ((Damageable) victim).damage(effect.scaledAmount(level), attacker);
                        }
                        break;
                    case IGNITE:
                        victim.setFireTicks(Math.max(victim.getFireTicks(),
                                (int) Math.round(effect.scaledAmount(level) * TICKS_PER_SECOND)));
                        break;
                    case SLOW:
                        if (victim instanceof LivingEntity) {
                            final int ticks = (int) Math.round(effect.scaledAmount(level) * TICKS_PER_SECOND);
                            ((LivingEntity) victim).addPotionEffect(new PotionEffect(SLOWNESS, ticks, 0));
                        }
                        break;
                    case HEAL:
                        attacker.heal(effect.scaledAmount(level));
                        break;
                    case EXP:
                        attacker.giveExp((int) Math.round(effect.scaledAmount(level)));
                        break;
                    default:
                        break;
                }
            }
        }
    }

    private boolean triggers(final CustomEnchantment definition) {
        if (definition.getChance() <= 0D) {
            return false;
        }
        return definition.getChance() >= 100D || this.random.nextDouble() * 100D < definition.getChance();
    }

    private Enchants enchants() {
        if (!this.ess.getModules().isEnabled(CoreModule.ENCHANTS)) {
            return null;
        }
        return this.ess.getEnchants();
    }
}
