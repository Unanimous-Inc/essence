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

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opens a temporary real sign so Bukkit's SignChangeEvent is fired reliably,
 * then restores the original block. Ownership is tied to the exact Player
 * instance from the click, never to a client-supplied UUID. Paper also binds
 * the open editor to that player's server-authenticated session, so a client
 * cannot submit on anyone else's behalf.
 */
public final class SignInputSupport {

    /** Prefix used for the question lines; ignored when the answer is read. */
    public static final String QUESTION_PREFIX = "? ";

    private static final Map<UUID, PendingBlock> ORIGINAL_BLOCKS = new ConcurrentHashMap<>();

    private SignInputSupport() {
    }

    /** The editor is available on every supported Bukkit/Paper version. */
    public static boolean isAvailable() {
        return true;
    }

    public static void open(final Player player, final String label, final String command, final Location location) {
        open(player, label, command, location,
                "§cSign editor unavailable — type the answer in chat instead.");
    }

    /**
     * Opens the prompt sign with the wording shown when the server cannot open a sign editor.
     *
     * @param player the player answering the prompt
     * @param label the question prompt
     * @param command the command the answer belongs to
     * @param location where the temporary sign stands
     * @param unavailable what to tell the player when the editor cannot open
     */
    public static void open(final Player player, final String label, final String command, final Location location,
                            final String unavailable) {
        if (location == null) {
            return;
        }
        // One pending block is held per player, and a second prompt can start before the first is answered, so the
        // block the earlier prompt took is put back here or it never is.
        restore(player);
        final Block block = location.getBlock();
        ORIGINAL_BLOCKS.put(player.getUniqueId(), new PendingBlock(player, block.getState(), location.clone()));
        block.setType(Material.OAK_SIGN, false);

        final BlockState state = block.getState();
        if (state instanceof Sign) {
            final Sign sign = (Sign) state;
            // Lines 0-1 hold the question, lines 2-3 are free space for the answer.
            sign.setLine(0, ChatColor.translateAlternateColorCodes('&', "&e" + fit(QUESTION_PREFIX + "Enter " + label)));
            sign.setLine(1, ChatColor.translateAlternateColorCodes('&', "&7" + fit(QUESTION_PREFIX + command)));
            sign.setLine(2, "");
            sign.setLine(3, "");
            // Force the new lines to the client; otherwise the previous
            // editor's text can linger when a later prompt opens a sign.
            sign.update(true, false);
            openEditor(player, sign, unavailable);
        } else {
            restore(player);
        }
    }

    private static String fit(final String value) {
        return value.length() <= 15 ? value : value.substring(0, 15);
    }

    private static void openEditor(final Player player, final Sign sign, final String unavailable) {
        try {
            final Method method = Player.class.getMethod("openSign", Sign.class, Side.class);
            method.invoke(player, sign, Side.FRONT);
        } catch (final Throwable ignored) {
            // Legacy Bukkit only has openSign(Sign).
            try {
                final Method method = Player.class.getMethod("openSign", Sign.class);
                method.invoke(player, sign);
            } catch (final Throwable e) {
                player.sendMessage(unavailable);
            }
        }
    }

    /** True if this block is a sign currently used by any pending prompt. */
    public static boolean isPendingSignAt(final Block block) {
        if (block == null) {
            return false;
        }
        return findPending(block) != null;
    }

    /**
     * True only for the exact Player instance that opened this sign. UUID
     * equality is deliberately not enough here.
     */
    public static boolean isSignOwner(final Block block, final Player player) {
        final PendingBlock pending = findPending(block);
        return pending != null && player != null && pending.owner == player;
    }

    private static PendingBlock findPending(final Block block) {
        if (block == null) {
            return null;
        }
        for (final PendingBlock pending : ORIGINAL_BLOCKS.values()) {
            if (sameBlock(pending.location, block.getLocation())) {
                return pending;
            }
        }
        return null;
    }

    private static boolean sameBlock(final Location first, final Location second) {
        return first != null && second != null
                && first.getWorld() != null && first.getWorld().equals(second.getWorld())
                && first.getBlockX() == second.getBlockX()
                && first.getBlockY() == second.getBlockY()
                && first.getBlockZ() == second.getBlockZ();
    }

    /** Restores the real block and clears the stored original state. */
    public static void restore(final Player player) {
        if (player == null) {
            return;
        }
        final PendingBlock pending = ORIGINAL_BLOCKS.get(player.getUniqueId());
        if (pending != null && pending.owner == player && ORIGINAL_BLOCKS.remove(player.getUniqueId(), pending)) {
            restoreBlock(pending);
        }
    }

    /** Restores any sign blocks still pending (quit, reload, disable). */
    public static void restoreAll() {
        for (final PendingBlock pending : ORIGINAL_BLOCKS.values()) {
            restoreBlock(pending);
        }
        ORIGINAL_BLOCKS.clear();
    }

    public static void onQuit(final Player player) {
        restore(player);
    }

    private static void restoreBlock(final PendingBlock pending) {
        final Block block = pending.location.getBlock();
        if (block.getType() == Material.OAK_SIGN) {
            block.setBlockData(pending.state.getBlockData(), false);
        }
    }

    private static final class PendingBlock {
        private final Player owner;
        private final BlockState state;
        private final Location location;

        private PendingBlock(final Player owner, final BlockState state, final Location location) {
            this.owner = owner;
            this.state = state;
            this.location = location;
        }
    }
}
