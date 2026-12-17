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
package dev.essence.core.worlds;

import dev.essence.api.v2.services.WorldSettings;
import dev.essence.legacy.api.IEssence;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;

/**
 * Applies {@code worlds.yml} where its values take effect: world state when a world loads, player state when a player
 * enters one.
 *
 * <p>World settings are applied on every load, so a world the server brings back from disk is on the difficulty, the
 * pvp flag, the view distance and the spawn point its entry names - the settings a server that restarts would otherwise
 * lose until someone typed them again. Nothing is written back: the file is the operator's, and {@code apply} reads
 * it.</p>
 *
 * <p>The gamemode is deliberately not part of that. It is player state, so it is given to a player on the way into the
 * world - joining into it, or changing into it - and only while the entry's {@code enforce-gamemode} switch is on.
 * With the switch off, which is the default, Essence never touches anyone's gamemode, because a server that silently
 * changes how people play is a surprise rather than a feature.</p>
 */
public final class WorldSettingsListener implements Listener {

    private final transient IEssence ess;

    /**
     * Listens for the loads and the entries that apply a world's settings.
     *
     * @param ess the plugin, for the world record and the logger
     */
    public WorldSettingsListener(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * Applies a world's settings the moment the server has loaded it.
     *
     * @param event the load
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onWorldLoad(final WorldLoadEvent event) {
        this.ess.getWorlds().apply(event.getWorld());
    }

    /**
     * Gives a joining player the gamemode of the world they join into, when that world enforces one.
     *
     * @param event the join
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        this.enforceGamemode(event.getPlayer());
    }

    /**
     * Gives a player the gamemode of the world they moved into, when that world enforces one.
     *
     * @param event the world change
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerChangedWorld(final PlayerChangedWorldEvent event) {
        this.enforceGamemode(event.getPlayer());
    }

    /**
     * Sets the player's gamemode to the one their current world enforces, if it enforces one at all.
     *
     * @param player the player who just entered the world
     */
    private void enforceGamemode(final Player player) {
        final WorldSettings settings = this.ess.getWorlds().getSettings(player.getWorld().getName());
        if (!settings.gamemodeEnforced() || settings.gamemode() == null) {
            return;
        }
        if (player.getGameMode() != settings.gamemode()) {
            player.setGameMode(settings.gamemode());
        }
    }
}
