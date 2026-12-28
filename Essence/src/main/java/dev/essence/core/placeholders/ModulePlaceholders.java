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
package dev.essence.core.placeholders;

import dev.essence.core.Essence;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.stats.Stats;
import dev.essence.core.timedranks.TimedRanks;
import org.bukkit.OfflinePlayer;
import java.util.Locale;

/**
 * The {@code %essence_*%} placeholders owned by the individual feature modules, answered on behalf of
 * {@link PlaceholderSupport#resolve}. An identifier that belongs to a module which is switched off is left
 * unanswered so a server that disabled the feature does not print stale zeroes for it.
 */
final class ModulePlaceholders {

    private ModulePlaceholders() {
    }

    /**
     * Resolves a module placeholder.
     *
     * @param plugin the plugin
     * @param player the player the placeholder is about
     * @param identifier the lower-cased identifier after {@code %essence_}
     * @return the value, or null when the identifier names no module placeholder
     */
    static String resolve(final Essence plugin, final OfflinePlayer player, final String identifier) {
        return stats(plugin, player, identifier);
    }

    private static String stats(final Essence plugin, final OfflinePlayer player, final String identifier) {
        if (!plugin.getModules().isEnabled(CoreModule.STATS) || plugin.getStats() == null) {
            return null;
        }
        final Stats.Entry entry = plugin.getStats().get(player.getUniqueId());
        switch (identifier) {
            case "stats_kills":
                return String.valueOf(entry.getKills());
            case "stats_deaths":
                return String.valueOf(entry.getDeaths());
            case "stats_kd_ratio":
                return entry.getDeaths() == 0L
                        ? String.format(Locale.ROOT, "%.2f", (double) entry.getKills())
                        : String.format(Locale.ROOT, "%.2f", (double) entry.getKills() / (double) entry.getDeaths());
            case "stats_playtime":
                return TimedRanks.formatDuration(entry.getPlaytimeSeconds() * 1000L);
            case "stats_playtime_seconds":
                return String.valueOf(entry.getPlaytimeSeconds());
            case "stats_blocks_mined":
                return String.valueOf(entry.getBlocksMined());
            default:
                return null;
        }
    }
}
