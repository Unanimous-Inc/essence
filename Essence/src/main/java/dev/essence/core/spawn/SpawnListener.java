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
import dev.essence.legacy.api.TranslatableException;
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
        if (tryRandomTeleport(user, ess.getSettings().getRandomRespawnLocation())) {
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
                        future.exceptionally(e -> {
                            ess.showError(user.getSource(), e, "spawn-on-join");
                            return false;
                        });
                        user.getAsyncTeleport().nowUnsafe(spawn, TeleportCause.PLUGIN, future);
                    });
                }
            }

            return;
        }

        final User user = ess.getUser(player);

        final boolean spawnRandomly = tryRandomTeleport(user, ess.getSettings().getRandomSpawnLocation());

        if (!spawnRandomly && !"none".equalsIgnoreCase(ess.getSettings().getNewbieSpawn())) {
            ess.scheduleSyncDelayedTask(new NewPlayerTeleport(user), 1L);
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
            future.exceptionally(e -> {
                ess.getLogger().log(Level.WARNING, tlLiteral("teleportNewPlayerError"), e);
                return false;
            });
            user.getAsyncTeleport().now(spawn, false, TeleportCause.PLUGIN, future);
        }
    }

    private boolean tryRandomTeleport(final User user, final String name) {
        if (!ess.getRandomTeleport().hasLocation(name)) {
            return false;
        }
        ess.getRandomTeleport().getRandomLocation(name).thenAccept(location -> {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            // The teleport is the last step of a join nobody is waiting on, so its failure has to be
            // reported here: the async teleport hands it to this future and to nothing else.
            future.exceptionally(e -> {
                ess.showError(user.getSource(), e, "\\ spawn");
                return false;
            });
            user.getAsyncTeleport().now(location, false, PlayerTeleportEvent.TeleportCause.PLUGIN, future);
        }).exceptionally(e -> {
            // The lookup is asynchronous, so the callers above have already handed the spawn to this method;
            // the failure is reported here instead of returning false after the spawn decision is made.
            ess.getLogger().log(Level.WARNING, tlLiteral("randomSpawnFailed"), e);
            ess.showError(user.getSource(), new TranslatableException(e, "randomSpawnFailed"), "\\ spawn");
            return null;
        });
        return true;
    }
}
