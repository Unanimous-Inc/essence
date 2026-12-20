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
package dev.essence.core.spawn;

import dev.essence.core.Kit;
import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.User;
import dev.essence.core.textreader.IText;
import dev.essence.core.textreader.KeywordReplacer;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.IEssence;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

/**
 * Respawn, spawn-on-join and first-join handling, formerly provided by the EssenceSpawn module.
 *
 * <p>Registered from {@code Essence#registerListeners} at the priorities configured by
 * {@code respawn-listener-priority} and {@code spawn-join-listener-priority}.
 */
public class SpawnListener implements Listener {
    private final transient IEssence ess;
    private final transient SpawnLocations spawns;

    public SpawnListener(final IEssence ess) {
        this.ess = ess;
        this.spawns = new SpawnLocations(ess);
    }

    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        final User user = ess.getUser(event.getPlayer());

        if (user.isJailed() && user.getJail() != null && !user.getJail().isEmpty()) {
            return;
        }

        if (ess.getSettings().getRespawnAtHome()) {
            final Location home;

            Location respawnLocation = null;
            if (ess.getSettings().isRespawnAtBed() &&
                    (!VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_16_1_R01) ||
                    (!event.isAnchorSpawn() || ess.getSettings().isRespawnAtAnchor()))) {
                // cannot nuke this sync load due to the event being sync so it would hand either way
                if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_20_4_R01)) {
                    respawnLocation = user.getBase().getRespawnLocation();
                } else { // For versions prior to 1.20.4.
                    respawnLocation = user.getBase().getBedSpawnLocation();
                }
            }

            if (respawnLocation != null) {
                home = respawnLocation;
            } else {
                home = user.getHome(user.getLocation());
            }

            if (home != null) {
                event.setRespawnLocation(home);
                return;
            }
        }
        if (tryRandomTeleport(user, ess.getSettings().getRandomRespawnLocation(), () -> this.respawnAtGroupSpawn(user))) {
            return;
        }
        final Location spawn = spawns.getSpawn(user.getGroup());
        if (spawn == null) {
            // The spawn warp is set up for a world this server does not have; SpawnLocations has already logged
            // which one. Leaving the event alone keeps the player in the server's own respawn world instead of
            // answering with a spawn point from a world nobody configured for them.
            return;
        }
        event.setRespawnLocation(spawn);
    }

    /**
     * Puts a respawning player on the spawn configured for their group after the random spawn they were
     * promised did not happen.
     *
     * <p>The respawn event is answered before the random lookup finishes, so its location cannot be set any
     * more: the player has already been placed at the server's own respawn point and has to be moved from
     * there. The one-tick delay keeps that move off the tick the server is placing the player on.</p>
     *
     * @param user the player whose random spawn failed
     */
    private void respawnAtGroupSpawn(final User user) {
        ess.scheduleSyncDelayedTask(() -> {
            if (!user.getBase().isOnline()) {
                return;
            }

            final Location spawn = spawns.getSpawn(user.getGroup());
            if (spawn == null) {
                // SpawnLocations logged the world it refused; the player keeps the server's own respawn point.
                return;
            }

            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            future.exceptionally(e -> {
                ess.getLogger().log(Level.WARNING, "The player could not be moved to the spawn their failed random respawn fell back to", e);
                return false;
            });
            user.getAsyncTeleport().now(spawn, false, TeleportCause.PLUGIN, future);
        }, 1L);
    }

    public void onUserDataLoad(final AsyncUserDataLoadEvent event) {
        // AsyncUserDataLoadEvent is already fired asynchronously, after Essence has determined whether this is a
        // first join, so we can jump straight into the join handling without racing the core join flow.
        delayedJoin(event.getUser().getBase(), event.isFirstJoin());
    }

    private void delayedJoin(final Player player, final boolean firstJoin) {
        if (!firstJoin) {
            ess.getLogger().log(Level.FINE, "Old player join");
            final List<String> spawnOnJoinGroups = ess.getSettings().getSpawnOnJoinGroups();
            if (!spawnOnJoinGroups.isEmpty()) {
                final User user = ess.getUser(player);

                if (ess.getSettings().isUserInSpawnOnJoinGroup(user) && !user.isAuthorized("essence.spawn-on-join.exempt")) {
                    ess.scheduleSyncDelayedTask(() -> {
                        final Location spawn = spawns.getSpawn(user.getGroup());
                        if (spawn == null) {
                            // SpawnLocations logged the world it refused; a join without the teleport is the
                            // server's own join location, not a spawn from a world nobody configured.
                            return;
                        }
                        final CompletableFuture<Boolean> future = new CompletableFuture<>();
                        future.whenComplete((success, failure) -> {
                            if (failure != null) {
                                ess.showError(user.getSource(), failure, "spawn-on-join");
                                return;
                            }
                            if (!Boolean.TRUE.equals(success)) {
                                // A refusal is not a failure: a cancelled PlayerTeleportEvent answers false, and the
                                // player is left where they joined. Nobody asked for this teleport, so the operator is
                                // the only one who can act on it and the log is the only place they will see it.
                                ess.getLogger().log(Level.WARNING, "The spawn-on-join teleport of " + user.getName()
                                        + " was refused, so the player stayed where they joined.");
                            }
                        });
                        user.getAsyncTeleport().nowUnsafe(spawn, TeleportCause.PLUGIN, future);
                    });
                }
            }

            return;
        }

        final User user = ess.getUser(player);

        final boolean spawnRandomly = tryRandomTeleport(user, ess.getSettings().getRandomSpawnLocation(), () -> this.teleportNewPlayer(user));

        if (!spawnRandomly) {
            this.teleportNewPlayer(user);
        }

        ess.scheduleSyncDelayedTask(() -> {
            if (!user.getBase().isOnline()) {
                return;
            }

            //This method allows for multiple line player announce messages using multiline yaml syntax #EasterEgg
            if (ess.getSettings().getAnnounceNewPlayers()) {
                final IText output = new KeywordReplacer(ess.getSettings().getAnnounceNewPlayerFormat(), user.getSource(), ess);

                for (final String line : output.getLines()) {
                    ess.broadcastMessage(user, line);
                }
            }

            final String kitName = ess.getSettings().getNewPlayerKit();
            if (!kitName.isEmpty()) {
                try {
                    final Kit kit = new Kit(kitName.toLowerCase(Locale.ENGLISH), ess);
                    kit.expandItems(user);
                } catch (final Exception ex) {
                    ess.getLogger().log(Level.WARNING, ex.getMessage());
                }
            }

            ess.getLogger().log(Level.FINE, "New player join");
        }, 2L);
    }

    /**
     * Sends a new player to the spawn configured for first joins, which is what a join would have done had no
     * random spawn been configured at all.
     *
     * @param user the player who has just joined for the first time
     */
    private void teleportNewPlayer(final User user) {
        if ("none".equalsIgnoreCase(ess.getSettings().getNewbieSpawn())) {
            return;
        }

        ess.scheduleSyncDelayedTask(new NewPlayerTeleport(user), 1L);
    }

    private class NewPlayerTeleport implements Runnable {
        private final transient User user;

        NewPlayerTeleport(final User user) {
            this.user = user;
        }

        @Override
        public void run() {
            if (user.getBase() instanceof OfflinePlayerStub || !user.getBase().isOnline()) {
                return;
            }

            final Location spawn = spawns.getSpawn(ess.getSettings().getNewbieSpawn());
            if (spawn == null) {
                // SpawnLocations logged the world it refused; the new player keeps the server's own join location.
                return;
            }
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            future.whenComplete((success, failure) -> {
                if (failure != null) {
                    // The keyline alone names no one: on a server whose joins overlap, "Failed to teleport new player!"
                    // is a line an owner cannot act on, because it does not say which player is standing in the wrong
                    // place. The name goes in, and the cause stays on the record.
                    ess.getLogger().log(Level.WARNING, "The first-join teleport of " + user.getName() + " failed",
                            failure);
                    return;
                }
                if (!Boolean.TRUE.equals(success)) {
                    // The same refusal the join path reads: a new player who never reached spawn has no way to say
                    // so, and the owner has no other line telling them the first join went somewhere unintended.
                    ess.getLogger().log(Level.WARNING, "The first-join teleport of " + user.getName() + " to the spawn"
                            + " was refused, so the player stayed where the server put them.");
                }
            });
            user.getAsyncTeleport().now(spawn, false, TeleportCause.PLUGIN, future);
        }
    }

    /**
     * Starts the random spawn configured under {@code name}, and hands the caller the spawn it would have used
     * instead when that does not happen.
     *
     * <p>The lookup is asynchronous, so the callers have answered their event by the time it resolves and cannot
     * fall back themselves: a spawn they marked as handled has to be delivered or replaced here. {@code configuredSpawn}
     * is the caller's own no-random-spawn path, run exactly once whether the lookup fails or the teleport is refused,
     * so a player is either on the random location or on the spawn the configuration names for them, never on the
     * server's own respawn point or join point with no notice.</p>
     *
     * @param user the player being spawned
     * @param name the random spawn name from the configuration
     * @param configuredSpawn what to do instead when the random spawn does not happen
     * @return true when the random spawn was started and the caller must not place the player itself
     */
    private boolean tryRandomTeleport(final User user, final String name, final Runnable configuredSpawn) {
        if (!ess.getRandomTeleport().hasLocation(name)) {
            return false;
        }
        ess.getRandomTeleport().getRandomLocation(name).thenAccept(location -> {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            // The teleport is the last step of a join nobody is waiting on, so its outcome has to be read here:
            // the async teleport hands it to this future and to nothing else, and a refusal arrives as a false
            // result rather than as a failure.
            future.whenComplete((success, failure) -> {
                if (failure != null || !Boolean.TRUE.equals(success)) {
                    this.fallBackFromRandomSpawn(user, "randomSpawnTeleportFailed", failure, configuredSpawn);
                }
            });
            user.getAsyncTeleport().now(location, false, PlayerTeleportEvent.TeleportCause.PLUGIN, future);
        }).exceptionally(e -> {
            // The lookup is asynchronous, so the callers above have already handed the spawn to this method;
            // the failure is reported here instead of returning false after the spawn decision is made.
            this.fallBackFromRandomSpawn(user, "randomSpawnFailed", e, configuredSpawn);
            return null;
        });
        return true;
    }

    /**
     * Tells the player, and the console once, that the random spawn did not happen, then puts them on the spawn
     * their caller would have used without it.
     *
     * @param user the player being spawned
     * @param messageKey the message and log wording for the failure that happened
     * @param failure what stopped the random spawn, or null when the teleport was refused
     * @param configuredSpawn what to do instead, run once
     */
    private void fallBackFromRandomSpawn(final User user, final String messageKey, final Throwable failure, final Runnable configuredSpawn) {
        ess.getLogger().log(Level.WARNING, tlLiteral(messageKey), failure);
        user.sendTl(messageKey);
        configuredSpawn.run();
    }
}
