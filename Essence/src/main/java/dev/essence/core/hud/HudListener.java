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
package dev.essence.core.hud;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Applies the HUD to a player as they join and clears its live state when they leave. */
public final class HudListener implements Listener {

    private final Hud hud;

    /**
     * Builds the listener around the running HUD store.
     *
     * @param hud the HUD store
     */
    public HudListener(final Hud hud) {
        this.hud = hud;
    }

    /**
     * Renders the HUD for a joining player.
     *
     * @param event the join
     */
    @EventHandler
    public void onJoin(final PlayerJoinEvent event) {
        this.hud.apply(event.getPlayer());
    }

    /**
     * Forgets a leaving player's HUD state.
     *
     * @param event the quit
     */
    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        this.hud.forget(event.getPlayer());
    }
}
