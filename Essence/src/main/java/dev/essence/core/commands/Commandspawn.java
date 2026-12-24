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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.api.v2.events.UserTeleportSpawnEvent;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Teleports to the warp named {@code spawn}.
 *
 * <p>The spawn point is no longer owned by a separate module: it is an ordinary warp, so
 * {@code /setwarp spawn} (or {@code /setspawn}) defines it and this command consumes it.
 * {@link UserTeleportSpawnEvent} is still fired so plugins written against the old spawn
 * module keep working.
 */
public class Commandspawn extends EssenceCommand {
    static final String SPAWN_WARP = "spawn";

    public Commandspawn() {
        super("spawn");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        requireSpawnWarp();

        if (args.length > 0) {
            if (!user.isAuthorized("essence.spawn.others")) {
                throw new TranslatableException("noPerm", "essence.spawn.others");
            }
            final User otherUser = getPlayer(server, user, args, 0);
            if (isSpawnTeleportCancelled(otherUser, user)) {
                user.sendTl("cancelledByAPlugin");
            } else {
                warpUser(user, otherUser, commandLabel);
            }
        } else if (isSpawnTeleportCancelled(user, user)) {
            user.sendTl("cancelledByAPlugin");
        } else {
            warpUser(user, user, commandLabel);
        }

        throw new NoChargeException();
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        requireSpawnWarp();

        final User otherUser = getPlayer(server, args, 0, true, false);
        if (isSpawnTeleportCancelled(otherUser, null)) {
            sender.sendTl("cancelledByAPlugin");
        } else {
            final CompletableFuture<Boolean> future = getNewTeleportFuture(otherUser, sender, commandLabel);
            future.thenAccept(success -> {
                if (!success) {
                    // The traveller reads teleportRefused from the future; the console that typed /spawn <player>
                    // has no other signal that the player stayed where they were.
                    this.sendOnPrimaryThread(() -> sender.sendTl("teleportRefused"));
                }
            });
            otherUser.getAsyncTeleport().warp(otherUser, SPAWN_WARP, null, TeleportCause.COMMAND, future);
        }
        throw new NoChargeException();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1 && user.isAuthorized("essence.spawn.others")) {
            return getPlayers(user);
        }
        return Collections.emptyList();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }

    /**
     * Fails before any teleport is attempted so the sender gets a spawn-specific message
     * instead of the generic "that warp does not exist" from the teleport future.
     */
    private void requireSpawnWarp() throws TranslatableException {
        if (!ess.getWarps().isWarp(SPAWN_WARP)) {
            throw new TranslatableException("spawnNotSet");
        }
        if (!isSpawnWorldLoaded()) {
            throw spawnWorldNotLoaded();
        }
    }

    /**
     * Answers whether the spawn warp is set up for a world this server has loaded.
     *
     * <p>{@code Warps#getWarp} resolves the recorded world and reports an unloadable warp as missing, which is why
     * {@code requireSpawnWarp} checks the warp's existence first: only a warp that exists can be unloadable.</p>
     */
    private boolean isSpawnWorldLoaded() {
        try {
            ess.getWarps().getWarp(SPAWN_WARP);
            return true;
        } catch (final WarpNotFoundException notLoaded) {
            return false;
        }
    }

    /**
     * The refusal for a spawn warp whose world is not loaded, naming that world.
     *
     * <p>"Spawn has not been set" is the wrong diagnosis here: the warp is there and only its world is missing, so
     * an operator looking for a missing warp finds nothing to fix. The two situations need different repairs, so
     * they get different messages.</p>
     */
    private TranslatableException spawnWorldNotLoaded() {
        final String world = ess.getWarps().getWarpWorld(SPAWN_WARP);
        return new TranslatableException("spawnWorldNotLoaded", world == null || world.isEmpty() ? "unknown" : world);
    }

    /**
     * Fires {@link UserTeleportSpawnEvent} for API compatibility with the removed spawn module.
     *
     * @param teleportee the user being teleported
     * @param controller the user who caused the teleport, or null for the console
     * @return true if a listener cancelled the teleport
     */
    private boolean isSpawnTeleportCancelled(final User teleportee, final User controller) throws TranslatableException {
        final Location target;
        try {
            target = ess.getWarps().getWarp(SPAWN_WARP);
        } catch (final WarpNotFoundException e) {
            // requireSpawnWarp already proved the warp exists, so the only way the read fails is its world.
            throw spawnWorldNotLoaded();
        }

        final UserTeleportSpawnEvent event = new UserTeleportSpawnEvent(teleportee, controller, SPAWN_WARP, target);
        ess.getServer().getPluginManager().callEvent(event);
        return event.isCancelled();
    }

    private void warpUser(final User owner, final User user, final String commandLabel) throws Exception {
        // requireSpawnWarp has already proved a spawn warp exists, but the store matches names case-insensitively
        // while the per-warp node is spelled the way it holds the warp: a spawn warp stored as "Spawn" is authorized
        // as essence.warps.Spawn, the node /warp lists for it, so the constant alone would ask for a node nobody saw.
        final String warpName = ess.getWarps().canonicalName(SPAWN_WARP);
        final Trade chargeWarp = new Trade("warp-" + SPAWN_WARP, ess);
        final Trade chargeCmd = new Trade(this.getName(), ess);
        final BigDecimal fullCharge = chargeWarp.getCommandCost(user).add(chargeCmd.getCommandCost(user));
        final Trade charge = new Trade(fullCharge, ess);
        charge.isAffordableFor(owner);
        if (ess.getSettings().getPerWarpPermission() && !owner.isAuthorized("essence.warps." + warpName)) {
            throw new TranslatableException("warpUsePermission");
        }
        final CompletableFuture<Boolean> future = getNewTeleportFuture(user, owner.getSource(), commandLabel);
        future.thenAccept(success -> {
            if (!success && !owner.equals(user)) {
                // The traveller reads teleportRefused from the future; the operator who typed /spawn <player> has no
                // other signal that the player stayed where they were.
                this.sendOnPrimaryThread(() -> owner.sendTl("teleportRefused"));
            }
        });
        owner.getAsyncTeleport().warp(user, warpName, charge, TeleportCause.COMMAND, future);
        MetricsAccess.increment(ess, MetricsCatalog.TELEPORT_PREFIX + "spawn");
    }
}
