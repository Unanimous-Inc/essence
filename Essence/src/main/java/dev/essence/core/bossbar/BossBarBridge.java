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
package dev.essence.core.bossbar;

import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The only class that touches the boss bar API. It is loaded on first use, which only
 * happens once {@link #isAvailable()} has confirmed the server has the API (1.9+), so
 * 1.8.8 never has to resolve these types.
 */
final class BossBarBridge {

    private static final Map<String, BossBar> BARS = new HashMap<>();

    private BossBarBridge() {
    }

    static boolean isAvailable() {
        try {
            Class.forName("org.bukkit.boss.BossBar");
            return true;
        } catch (final Throwable ignored) {
            return false;
        }
    }

    static boolean isColour(final String name) {
        return name != null && barColour(name, null) != null;
    }

    static boolean isStyle(final String name) {
        return name != null && barStyle(name, null) != null;
    }

    static String colours() {
        final StringBuilder names = new StringBuilder();
        for (final BarColor colour : BarColor.values()) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(colour.name().toLowerCase(Locale.ENGLISH));
        }
        return names.toString();
    }

    static String styles() {
        final StringBuilder names = new StringBuilder();
        for (final BarStyle style : BarStyle.values()) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(style.name().toLowerCase(Locale.ENGLISH));
        }
        return names.toString();
    }

    static void show(final String id, final String title, final String colour, final String style, final Iterable<? extends Player> players) {
        BossBar bar = BARS.get(id);
        if (bar == null) {
            bar = Bukkit.createBossBar(title, barColour(colour, BarColor.PURPLE), barStyle(style, BarStyle.SOLID));
            BARS.put(id, bar);
        } else {
            bar.setTitle(title);
            bar.setColor(barColour(colour, BarColor.PURPLE));
            bar.setStyle(barStyle(style, BarStyle.SOLID));
        }
        for (final Player player : players) {
            addPlayer(id, player);
        }
    }

    static void retitle(final String id, final String title) {
        final BossBar bar = BARS.get(id);
        if (bar != null) {
            bar.setTitle(title);
        }
    }

    static void addPlayer(final String id, final Player player) {
        final BossBar bar = BARS.get(id);
        if (bar != null && !bar.getPlayers().contains(player)) {
            bar.addPlayer(player);
        }
    }

    static void hide(final String id) {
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

    private static BarColor barColour(final String name, final BarColor fallback) {
        try {
            return BarColor.valueOf(name.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException | NullPointerException e) {
            return fallback;
        }
    }

    private static BarStyle barStyle(final String name, final BarStyle fallback) {
        try {
            return BarStyle.valueOf(name.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException | NullPointerException e) {
            return fallback;
        }
    }
}
