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
package dev.essence.core.punishments;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import dev.essence.legacy.api.IUser;

import java.util.UUID;

/**
 * The one place the moderation commands call to put a punishment into the history.
 *
 * <p>The history line is a record of what the command already did, so a refused write is logged as a warning and
 * never undoes the ban, kick, mute, warning or jail itself; and a server with the {@code punishments} module off
 * records nothing at all.</p>
 */
public final class PunishmentRecorder {

    private PunishmentRecorder() {
    }

    /**
     * Records one issued punishment against its target.
     *
     * @param ess the plugin
     * @param sender who issued it, or null for the console
     * @param type the punishment kind
     * @param target the punished player
     * @param reason the reason given
     * @param until when it ends in milliseconds, or 0 for a permanent one
     */
    public static void record(final Essence ess, final CommandSource sender, final PunishmentType type,
                              final IUser target, final String reason, final long until) {
        if (ess == null || target == null || ess.getPunishments() == null
                || !ess.getModules().isEnabled(CoreModule.PUNISHMENTS)) {
            return;
        }
        final UUID staff = sender != null && sender.isPlayer() ? sender.getPlayer().getUniqueId() : null;
        final String staffName = sender != null && sender.isPlayer() ? sender.getPlayer().getDisplayName()
                : Console.NAME;
        ess.getPunishments().recordQuietly(type, staff, staffName, target.getBase().getUniqueId(), target.getName(),
                reason, until);
    }
}
