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

import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The only HUD class that touches the boss bar API, loaded after {@link #isSupported()} confirms the server has it
 * (1.9+) so a 1.8.8 server never resolves those types.
 */
final class HudBars {

    private static final Map<UUID, BossBar> BARS = new HashMap<>();

    private HudBars() {
    }

    static boolean isSupported() {
        try {
            Class.forName("org.bukkit.boss.BossBar");
            return true;
        } catch (final Throwable ignored) {
            return false;
        }
    }

    static boolean isShown(final UUID id) {
        return BARS.containsKey(id);
    }

    static void show(final UUID id, final Player player, final String title, final double progress,
            final String colour) {
        if (!isSupported()) {
            return;
        }
        BossBar bar = BARS.get(id);
        if (bar == null) {
            bar = Bukkit.createBossBar(title, barColour(colour), BarStyle.SOLID);
            BARS.put(id, bar);
        } else {
            bar.setTitle(title);
            bar.setColor(barColour(colour));
            bar.setStyle(BarStyle.SOLID);
        }
        bar.setProgress(Math.max(0D, Math.min(1D, progress)));
        if (!bar.getPlayers().contains(player)) {
            bar.addPlayer(player);
        }
    }

    static void hide(final UUID id) {
        final BossBar bar = BARS.remove(id);
        if (bar != null) {
            bar.removeAll();
        }
    }

    static void clear() {
        for (final BossBar bar : BARS.values()) {
            bar.removeAll();
        }
        BARS.clear();
    }

    private static BarColor barColour(final String name) {
        try {
            return BarColor.valueOf(name.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException | NullPointerException fallback) {
            return BarColor.PURPLE;
        }
    }
}
