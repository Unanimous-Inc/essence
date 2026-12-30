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
import dev.essence.core.modules.CoreModule;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/**
 * Scales the drops of a mob an upgraded spawner spawned by its tier's drop multiplier.
 *
 * <p>The runner stamps the tier on every mob it spawns, so a mob another source spawned is left alone.</p>
 */
public final class SpawnerDropListener implements Listener {

    private final Essence ess;
    private final SpawnerRules rules;

    /**
     * Listens for the plugin and its spawner rules.
     *
     * @param ess the plugin
     */
    public SpawnerDropListener(final Essence ess) {
        this.ess = ess;
        this.rules = new SpawnerRules(ess);
    }

    /**
     * Multiplies the drops of a mob spawned by an upgraded spawner.
     *
     * @param event the death
     */
    @EventHandler(ignoreCancelled = true)
    public void onDeath(final EntityDeathEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.MOBSTACK)) {
            return;
        }
        final Integer tier = event.getEntity().getPersistentDataContainer()
                .get(SpawnerBlockListener.TIER_KEY, PersistentDataType.INTEGER);
        if (tier == null || tier <= 0) {
            return;
        }
        final double multiplier = this.rules.tierDropMultiplier(tier);
        if (multiplier <= 1.0D) {
            return;
        }
        final List<ItemStack> drops = event.getDrops();
        for (final ItemStack drop : drops) {
            drop.setAmount(Math.max(drop.getAmount(), (int) Math.round(drop.getAmount() * multiplier)));
        }
    }
}
