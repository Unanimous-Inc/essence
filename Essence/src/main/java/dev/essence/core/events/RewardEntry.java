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
package dev.essence.core.events;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * One prize in a random event's reward table: a material, an amount range and the weight it is drawn with.
 */
public final class RewardEntry {

    private final Material material;
    private final int minAmount;
    private final int maxAmount;
    private final int weight;

    public RewardEntry(final Material material, final int minAmount, final int maxAmount, final int weight) {
        this.material = material;
        this.minAmount = Math.max(1, Math.min(minAmount, maxAmount));
        this.maxAmount = Math.max(this.minAmount, maxAmount);
        this.weight = Math.max(1, weight);
    }

    public Material getMaterial() {
        return this.material;
    }

    public int getMinAmount() {
        return this.minAmount;
    }

    public int getMaxAmount() {
        return this.maxAmount;
    }

    public int getWeight() {
        return this.weight;
    }

    /**
     * Builds the stack this entry stands for, choosing an amount in its range.
     *
     * @param roll a value in [0, 1) that picks the amount
     * @return the stack
     */
    public ItemStack toStack(final double roll) {
        final int span = this.maxAmount - this.minAmount + 1;
        final int amount = this.minAmount + (int) Math.floor(Math.min(0.999999D, Math.max(0D, roll)) * span);
        return new ItemStack(this.material, Math.max(1, amount));
    }
}
