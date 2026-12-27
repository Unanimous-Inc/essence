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

import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * The two crate inventories: the loot preview that lists each drop with its chance, and the opening window whose reel
 * spins over the crate's table until the reward lands in the middle.
 *
 * <p>The holder type is what the crates listener recognises to cancel clicks and drags, so an opener can watch the
 * roll without moving anything.</p>
 */
public final class CrateGui implements InventoryHolder {

    /** What one of these inventories is for. */
    public enum Mode {
        /** The loot preview opened by {@code /crates preview}. */
        PREVIEW,
        /** The roll animation opened by using a key on a crate block. */
        OPENING
    }

    public static final int PREVIEW_SIZE = 54;
    public static final int PREVIEW_KEY_SLOT = 49;
    public static final int OPENING_SIZE = 27;
    public static final int OPENING_FIRST_SLOT = 9;
    public static final int OPENING_REEL_SLOTS = 9;
    public static final int OPENING_REWARD_SLOT = 13;

    private final Mode mode;
    private final String crateId;
    private final Inventory inventory;

    private CrateGui(final Mode mode, final String crateId, final int size, final String title) {
        this.mode = mode;
        this.crateId = crateId;
        this.inventory = Bukkit.createInventory(this, size, title);
    }

    /**
     * Builds the loot preview inventory: one item per drop, its chance and weight in the lore, and the crate's key in
     * the footer.
     *
     * @param crate the crate to preview
     * @return the preview GUI
     */
    public static CrateGui preview(final CrateDefinition crate) {
        final CrateGui gui = new CrateGui(Mode.PREVIEW, crate.getId(), PREVIEW_SIZE, crate.display());
        int slot = 0;
        for (final LootEntry entry : crate.getLoot()) {
            if (slot >= PREVIEW_KEY_SLOT) {
                break;
            }
            gui.inventory.setItem(slot++, entry.previewStack(crate.chanceOf(entry)));
        }
        return gui;
    }

    /**
     * Builds the empty opening window for a crate.
     *
     * @param crate the crate being opened
     * @return the opening GUI
     */
    public static CrateGui opening(final CrateDefinition crate) {
        return new CrateGui(Mode.OPENING, crate.getId(), OPENING_SIZE, crate.display());
    }

    /**
     * Paints one frame of the opening reel.
     *
     * @param crate the crate whose loot table spins
     * @param frame the frame number
     */
    public void renderOpeningFrame(final CrateDefinition crate, final int frame) {
        final int lootSize = crate.getLoot().size();
        if (lootSize <= 0) {
            return;
        }
        for (int i = 0; i < OPENING_REEL_SLOTS; i++) {
            final LootEntry entry = crate.getLoot().get(Math.floorMod(frame + i, lootSize));
            this.inventory.setItem(OPENING_FIRST_SLOT + i, entry.createItem());
        }
    }

    /**
     * Paints the won drop in the middle of the opening window.
     *
     * @param reward the drop won
     */
    public void renderOpeningReward(final LootEntry reward) {
        this.inventory.clear();
        this.inventory.setItem(OPENING_REWARD_SLOT, reward.createItem());
    }

    /**
     * Sets the key item shown in the preview footer.
     *
     * @param key the crate key
     */
    public void setKey(final ItemStack key) {
        this.inventory.setItem(PREVIEW_KEY_SLOT, key);
    }

    /**
     * What this inventory is for.
     *
     * @return the mode
     */
    public Mode getMode() {
        return this.mode;
    }

    /**
     * The crate this inventory belongs to.
     *
     * @return the crate id
     */
    public String getCrateId() {
        return this.crateId;
    }

    @Override
    public Inventory getInventory() {
        return this.inventory;
    }
}
