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
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Buys the next upgrade tier of a placed spawner with money or with the configured item.
 *
 * <p>The tier is written to the spawner's entry before the player is charged, so a refused write costs nothing; a
 * player who cannot pay is refused before anything is written.</p>
 */
public final class SpawnerUpgrades {

    /** What one attempt to buy a tier did. */
    public enum Result {
        BOUGHT, NO_SPAWNER, OFF, MAX_TIER, CANNOT_PAY
    }

    private final Essence ess;

    /**
     * Binds the upgrade purchases to the plugin.
     *
     * @param ess the plugin
     */
    public SpawnerUpgrades(final Essence ess) {
        this.ess = ess;
    }

    /** The rules the tier curve is read from. */
    public SpawnerRules rules() {
        return new SpawnerRules(this.ess);
    }

    /**
     * The next tier a spawner is offered, or zero when it is at the top or upgrades are off.
     *
     * @param location the spawner's block
     * @return the tier that would be bought next
     */
    public int nextTier(final Location location) {
        final SpawnerEntry entry = this.ess.getSpawners().at(location);
        if (entry == null) {
            return 0;
        }
        final SpawnerRules rules = this.rules();
        if (!rules.upgradesEnabled()) {
            return 0;
        }
        final int next = entry.getTier() + 1;
        return next <= rules.maxTier() ? next : 0;
    }

    /**
     * Buys the next tier for the spawner on a block.
     *
     * @param player the player buying
     * @param location the spawner's block
     * @return what the attempt did
     */
    public Result buy(final Player player, final Location location) {
        final Spawners store = this.ess.getSpawners();
        final SpawnerEntry entry = store.at(location);
        if (entry == null) {
            return Result.NO_SPAWNER;
        }
        final SpawnerRules rules = this.rules();
        if (!rules.upgradesEnabled()) {
            return Result.OFF;
        }
        final int next = entry.getTier() + 1;
        if (next > rules.maxTier()) {
            return Result.MAX_TIER;
        }
        final String item = rules.tierItem(next);
        if (!item.isEmpty()) {
            return this.buyWithItem(player, location, next, item, rules.tierItemAmount(next));
        }
        return this.buyWithMoney(player, location, next, rules.tierCost(next));
    }

    private Result buyWithMoney(final Player player, final Location location, final int next, final double cost) {
        final User user = this.ess.getUser(player);
        final BigDecimal price = BigDecimal.valueOf(cost);
        if (price.signum() > 0 && user.getMoney().compareTo(price) < 0) {
            return Result.CANNOT_PAY;
        }
        try {
            this.ess.getSpawners().upgrade(location, next);
        } catch (final IllegalStateException refused) {
            this.ess.getLogger().warning("spawners.yml refused the tier: " + refused.getMessage());
            return Result.OFF;
        }
        if (price.signum() > 0) {
            user.takeMoney(price);
        }
        return Result.BOUGHT;
    }

    private Result buyWithItem(final Player player, final Location location, final int next, final String item,
                               final int amount) {
        final Material material = Material.matchMaterial(item.toUpperCase(Locale.ENGLISH));
        if (material == null) {
            return Result.OFF;
        }
        if (count(player, material) < amount) {
            return Result.CANNOT_PAY;
        }
        try {
            this.ess.getSpawners().upgrade(location, next);
        } catch (final IllegalStateException refused) {
            this.ess.getLogger().warning("spawners.yml refused the tier: " + refused.getMessage());
            return Result.OFF;
        }
        remove(player, material, amount);
        return Result.BOUGHT;
    }

    private static int count(final Player player, final Material material) {
        int held = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                held += stack.getAmount();
            }
        }
        return held;
    }

    private static void remove(final Player player, final Material material, final int amount) {
        int left = amount;
        final ItemStack[] contents = player.getInventory().getContents();
        for (int index = 0; index < contents.length && left > 0; index++) {
            final ItemStack stack = contents[index];
            if (stack == null || stack.getType() != material) {
                continue;
            }
            final int taken = Math.min(left, stack.getAmount());
            left -= taken;
            if (taken >= stack.getAmount()) {
                player.getInventory().setItem(index, null);
            } else {
                stack.setAmount(stack.getAmount() - taken);
            }
        }
    }
}
