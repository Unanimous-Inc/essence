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

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One reward in a crate's loot table: the item stack handed out and the weight it is rolled with.
 *
 * <p>A drop with {@code commands} also runs those console commands when it is won, with {@code {player}}
 * replaced by the opener's name; the item itself is still given first.</p>
 */
public final class LootEntry {

    private final Material material;
    private final int amount;
    private final int weight;
    private final String displayName;
    private final List<String> lore;
    private final List<String> commands;

    /**
     * Creates a loot entry.
     *
     * @param material    the item to give
     * @param amount      how many to give, at least one
     * @param weight      the relative chance weight, positive
     * @param displayName the item's name with {@code &} colour codes, or null for the material's own name
     * @param lore        extra lore lines with {@code &} colour codes, or empty
     * @param commands    console commands to run on a win, or empty
     */
    public LootEntry(final Material material, final int amount, final int weight, final String displayName,
            final List<String> lore, final List<String> commands) {
        this.material = material;
        this.amount = Math.max(1, amount);
        this.weight = Math.max(0, weight);
        this.displayName = displayName;
        this.lore = lore == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<>(lore));
        this.commands = commands == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<>(commands));
    }

    /**
     * The item this entry gives.
     *
     * @return the material
     */
    public Material getMaterial() {
        return this.material;
    }

    /**
     * How many of the item a win gives.
     *
     * @return the amount
     */
    public int getAmount() {
        return this.amount;
    }

    /**
     * The relative chance weight.
     *
     * @return the weight
     */
    public int getWeight() {
        return this.weight;
    }

    /**
     * The configured name, still carrying its {@code &} colour codes, or null.
     *
     * @return the raw display name
     */
    public String getDisplayName() {
        return this.displayName;
    }

    /**
     * The configured extra lore lines, still carrying their {@code &} colour codes.
     *
     * @return the lore lines
     */
    public List<String> getLore() {
        return this.lore;
    }

    /**
     * The console commands run when this drop is won.
     *
     * @return the commands
     */
    public List<String> getCommands() {
        return this.commands;
    }

    /**
     * The name a message shows for this drop: its configured name coloured, or the material name in words.
     *
     * @return the display label
     */
    public String label() {
        if (this.displayName != null && !this.displayName.isEmpty()) {
            return ChatColor.translateAlternateColorCodes('&', this.displayName);
        }
        return this.material.name().toLowerCase(Locale.ENGLISH).replace('_', ' ');
    }

    /**
     * Builds the stacks a win hands over, split at the material's stack size.
     *
     * @return the item stacks, never empty
     */
    public List<ItemStack> createStacks() {
        final List<ItemStack> stacks = new ArrayList<>();
        int remaining = this.amount;
        final int max = Math.max(1, this.material.getMaxStackSize());
        while (remaining > 0) {
            final int size = Math.min(remaining, max);
            final ItemStack stack = new ItemStack(this.material, size);
            applyMeta(stack);
            stacks.add(stack);
            remaining -= size;
        }
        return stacks;
    }

    /**
     * Builds one stack for display (the inventory animation and the preview), capped at the stack size.
     *
     * @return the display stack
     */
    public ItemStack createItem() {
        final ItemStack stack = new ItemStack(this.material, Math.min(this.amount, Math.max(1, this.material.getMaxStackSize())));
        applyMeta(stack);
        return stack;
    }

    /**
     * Builds the item the preview GUI shows for this drop: the reward stack with its chance appended to the lore.
     *
     * @param chance the drop's chance in percent
     * @return the preview stack
     */
    public ItemStack previewStack(final double chance) {
        final ItemStack stack = this.createItem();
        final ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            final List<String> lines = meta.getLore() == null ? new ArrayList<String>() : new ArrayList<>(meta.getLore());
            lines.add(ChatColor.GRAY + "Chance: " + ChatColor.GREEN + formatChance(chance) + "%");
            lines.add(ChatColor.GRAY + "Weight: " + ChatColor.WHITE + this.weight);
            meta.setLore(lines);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void applyMeta(final ItemStack stack) {
        final ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return;
        }
        if (this.displayName != null && !this.displayName.isEmpty()) {
            meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', this.displayName));
        }
        if (!this.lore.isEmpty()) {
            final List<String> lines = new ArrayList<>();
            for (final String line : this.lore) {
                lines.add(ChatColor.translateAlternateColorCodes('&', line));
            }
            meta.setLore(lines);
        }
        stack.setItemMeta(meta);
    }

    private static String formatChance(final double chance) {
        return String.format(Locale.ENGLISH, "%.1f", chance);
    }
}
