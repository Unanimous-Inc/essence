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
package dev.essence.core.perworld;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/**
 * Sends a joining player to their world's stored spawn and makes their respawn land on it, while the module is on.
 */
public final class PerWorldListener implements Listener {

    private final Essence ess;

    public PerWorldListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler
    public void onPlayerJoin(final PlayerJoinEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.PERWORLD) || !this.ess.getWorldSpawns().isSpawnOnJoin()) {
            return;
        }
        final Player player = event.getPlayer();
        final Location spawn = this.ess.getWorldSpawns().spawn(player.getWorld().getName());
        if (spawn != null) {
            player.teleport(spawn);
        }
    }

    @EventHandler
    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.PERWORLD) || !this.ess.getWorldSpawns().isSpawnOnRespawn()) {
            return;
        }
        final Location spawn = this.ess.getWorldSpawns().spawn(event.getRespawnLocation().getWorld().getName());
        if (spawn != null) {
            event.setRespawnLocation(spawn);
        }
    }
}
