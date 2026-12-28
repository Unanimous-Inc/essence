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
package dev.essence.core.anticheat;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

/**
 * Keeps a frozen player in place while the anticheat module is on.
 *
 * <p>Runs at {@code LOWEST} so a frozen player's move is clamped before any other listener sees the new position; the
 * handler checks the module switch as well as the registration, so a reload that turns the module off stops the
 * clamp at once.</p>
 */
public final class AnticheatListener implements Listener {

    private final Essence ess;

    /**
     * Creates the listener.
     *
     * @param ess the plugin
     */
    public AnticheatListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerMove(final PlayerMoveEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.ANTICHEAT)) {
            return;
        }
        final User user = this.ess.getUser(event.getPlayer());
        if (user == null || !user.isFreeze()) {
            return;
        }
        final Location from = event.getFrom();
        final Location to = event.getTo();
        if (to == null) {
            return;
        }
        to.setX(from.getX());
        to.setY(from.getY());
        to.setZ(from.getZ());
        event.setTo(to);
    }
}
