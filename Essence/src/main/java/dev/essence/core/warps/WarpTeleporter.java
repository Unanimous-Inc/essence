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
package dev.essence.core.warps;

import dev.essence.core.Essence;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * The warp teleport a menu click runs: the same trade charge, per-warp permission and async move that
 * {@code /warp <name>} charges, so a warp entered from the menu cannot be cheaper or freer than the command.
 */
public final class WarpTeleporter {

    private WarpTeleporter() {
    }

    /**
     * Moves a player to a warp, charging what the command would.
     *
     * @param ess the plugin
     * @param player the traveller
     * @param typedName the warp name as chosen
     * @throws TranslatableException when the warp is missing, the player may not use it, or cannot pay
     */
    public static void teleport(final Essence ess, final User player, final String typedName)
            throws TranslatableException {
        if (!ess.getWarps().isWarp(typedName)) {
            throw new TranslatableException("warpNotExist");
        }
        final String name = ess.getWarps().canonicalName(typedName);
        final Trade chargeWarp = new Trade("warp-" + name.toLowerCase(Locale.ENGLISH).replace('_', '-'), ess);
        final Trade chargeCmd = new Trade("warps", ess);
        final BigDecimal fullCharge = chargeWarp.getCommandCost(player).add(chargeCmd.getCommandCost(player));
        final Trade charge = new Trade(fullCharge, ess);
        charge.isAffordableFor(player);
        if (!WarpCategories.canUse(ess, player, name)) {
            throw new TranslatableException("warpUsePermission");
        }
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        player.getAsyncTeleport().warp(player, name, charge, TeleportCause.PLUGIN, future);
        future.thenAccept(success -> {
            if (!success) {
                player.sendTl("teleportRefused");
            }
        });
        MetricsAccess.increment(ess, MetricsCatalog.KEY_WARPS_USED);
    }

    /**
     * The warp a menu click opens, refusing a warp this player may no longer use.
     *
     * @param ess the plugin
     * @param viewer the player
     * @param warp the warp name as listed
     * @throws TranslatableException when the warp is gone or not this player's
     */
    public static void requireUsable(final Essence ess, final User viewer, final String warp)
            throws TranslatableException {
        if (!ess.getWarps().isWarp(warp)) {
            throw new TranslatableException("warpNotExist");
        }
        if (!WarpCategories.canUse(ess, viewer, ess.getWarps().canonicalName(warp))) {
            throw new TranslatableException("warpUsePermission");
        }
    }
}
