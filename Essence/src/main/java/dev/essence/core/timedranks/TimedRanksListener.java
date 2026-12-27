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
package dev.essence.core.timedranks;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Reapplies a player's unexpired timed ranks when they join, so a restart does not cost them a rank they still hold.
 */
public final class TimedRanksListener implements Listener {

    private final Essence ess;

    public TimedRanksListener(final Essence ess) {
        this.ess = ess;
    }

    @EventHandler
    public void onPlayerJoin(final PlayerJoinEvent event) {
        if (!this.ess.getModules().isEnabled(CoreModule.TIMEDRANKS)) {
            return;
        }
        this.ess.getTimedRanks().applyOnJoin(event.getPlayer(), System.currentTimeMillis());
    }
}
