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
import dev.essence.core.api.Economy;
import dev.essence.core.api.NoLoanPermittedException;
import dev.essence.core.api.UserDoesNotExistException;
import dev.essence.core.modules.CoreModule;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Rewards a kill of a spawner block's mob: the mob's configured loot table, the experience it drops and the money
 * the killer is paid. The {@code mobstack} module switch turns the whole reward off, leaving the vanilla death.
 */
public final class SpawnerDropListener implements Listener {

    private final Essence ess;
    private final Random random = new Random();

    /**
     * Listens for the spawner's mob deaths.
     *
     * @param ess the plugin
     */
    public SpawnerDropListener(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Rolls the spawner's loot table and payouts for a mob a spawner block spawned.
     *
     * @param event the death
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(final EntityDeathEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            return;
        }
        final LivingEntity dead = event.getEntity();
        if (!SpawnerDrops.isSpawnerMob(dead)) {
            return;
        }
        final SpawnerRules rules = new SpawnerRules(this.ess);
        final EntityType type = dead.getType();
        final List<ItemStack> rolled = SpawnerDrops.roll(this.ess, type, this.random);
        scaleByTier(rules, dead, rolled);
        if (rules.dropsReplace()) {
            event.getDrops().clear();
        }
        final Player killer = dead.getKiller();
        if (!rules.keepOnGround() && killer != null) {
            this.give(killer, dead, rolled);
        } else {
            event.getDrops().addAll(rolled);
        }
        final int xp = rules.xpPerKill(type);
        if (xp > 0) {
            event.setDroppedExp(xp);
        }
        if (killer != null) {
            this.pay(killer, type, rules.moneyPerKill(type));
        }
    }

    private static void scaleByTier(final SpawnerRules rules, final LivingEntity dead, final List<ItemStack> rolled) {
        final Integer tier = dead.getPersistentDataContainer()
                .get(SpawnerBlockListener.TIER_KEY, PersistentDataType.INTEGER);
        if (tier == null || tier <= 0) {
            return;
        }
        final double multiplier = rules.tierDropMultiplier(tier);
        if (multiplier <= 1.0D) {
            return;
        }
        for (final ItemStack item : rolled) {
            item.setAmount(Math.max(item.getAmount(), (int) Math.round(item.getAmount() * multiplier)));
        }
    }

    private void give(final Player killer, final LivingEntity dead, final List<ItemStack> rolled) {
        for (final ItemStack item : rolled) {
            final Map<Integer, ItemStack> left = killer.getInventory().addItem(item);
            for (final ItemStack leftover : left.values()) {
                dead.getWorld().dropItemNaturally(dead.getLocation(), leftover);
            }
        }
    }

    private void pay(final Player killer, final EntityType type, final double amount) {
        if (amount <= 0.0D) {
            return;
        }
        try {
            Economy.add(killer.getUniqueId(), BigDecimal.valueOf(amount));
        } catch (final UserDoesNotExistException | NoLoanPermittedException | MaxMoneyException
                | ArithmeticException refused) {
            this.ess.getLogger().warning("the spawner kill payout of " + amount + " for " + type.name()
                    + " was refused: " + refused.getMessage());
        }
    }
}
