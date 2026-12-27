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

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/** Sets the tab list header and footer, preferring the string overload when the server still offers it. */
final class HudTabs {

    private HudTabs() {
    }

    static void set(final Player player, final String header, final String footer) {
        try {
            final Method method = player.getClass().getMethod("setPlayerListHeaderFooter", String.class, String.class);
            method.invoke(player, header, footer);
            return;
        } catch (final ReflectiveOperationException ignored) {
            // modern servers only expose the Adventure overload
        }
        try {
            final Method method = player.getClass().getMethod("sendPlayerListHeaderAndFooter",
                    Component.class, Component.class);
            method.invoke(player, LegacyComponentSerializer.legacySection().deserialize(header),
                    LegacyComponentSerializer.legacySection().deserialize(footer));
        } catch (final ReflectiveOperationException ignored) {
            // a server without either tab list API simply shows no header or footer
        }
    }

    static void clear(final Player player) {
        set(player, "", "");
    }
}
