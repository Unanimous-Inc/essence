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
package dev.essence.core.gui;

import dev.essence.core.Essence;
import org.bukkit.ChatColor;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;

/** Reads answers from the temporary signs used by menu prompts. */
public final class GuiSignListener implements Listener {

    private final MenuManager menus;
    private final Essence ess;

    public GuiSignListener(final MenuManager menus, final Essence ess) {
        this.menus = menus;
        this.ess = ess;
    }

    /** Nobody but the prompt owner may click (and therefore edit) the sign. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(final PlayerInteractEvent event) {
        final Block block = event.getClickedBlock();
        if (SignInputSupport.isPendingSignAt(block)
                && !SignInputSupport.isSignOwner(block, event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** The temporary sign must not be broken while a prompt is open. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(final BlockBreakEvent event) {
        if (SignInputSupport.isPendingSignAt(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSignChange(final SignChangeEvent event) {
        final Player player = event.getPlayer();
        final Block block = event.getBlock();
        if (SignInputSupport.isPendingSignAt(block) && !SignInputSupport.isSignOwner(block, player)) {
            event.setCancelled(true);
            return;
        }
        if (!menus.hasPendingSignInput(player)) {
            return;
        }
        // A prompt answers for the block it opened and never for another: the identity of the block is the whole
        // guard. Without it any sign the player edited while the prompt waited was cancelled and its text taken
        // as the answer, so the sign they meant to write was lost.
        if (!SignInputSupport.isPendingSignAt(block)) {
            return;
        }
        event.setCancelled(true);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().info("[Essence] Sign lines submitted by " + player.getName()
                    + ": " + java.util.Arrays.toString(event.getLines()));
        }
        final StringBuilder text = new StringBuilder();
        for (final String line : event.getLines()) {
            final String value = ChatColor.stripColor(line).trim();
            if (value.isEmpty() || value.startsWith(SignInputSupport.QUESTION_PREFIX)) {
                continue;
            }
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(value);
        }
        menus.handleSignInput(player, text.toString());
    }
}
