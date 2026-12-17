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
package dev.essence.core.config.reload;

import dev.essence.core.Bounties;
import dev.essence.core.Jails;
import dev.essence.core.Kits;
import dev.essence.core.RandomTeleport;
import dev.essence.core.Warnings;
import dev.essence.core.Warps;
import dev.essence.core.bossbar.BossBars;
import dev.essence.core.items.CustomItemResolver;
import org.bukkit.Location;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reads what a store currently holds, keyed by the name each entry has in its file, so a reload can say how many
 * entries it added, removed or changed instead of only that it read the file.
 * <p>
 * Everything here is read-only and never throws: a store that cannot list an entry leaves it out of the snapshot
 * rather than failing the reload that is being reported on.
 */
final class ConfigSnapshots {

    private ConfigSnapshots() {
    }

    /**
     * @param kits the kit store
     * @return kit name to the kit's definition as it is held in memory
     */
    static Map<String, String> ofKits(final Kits kits) {
        final Map<String, String> entries = new TreeMap<>();
        for (final String name : kits.getKitKeys()) {
            entries.put(name, String.valueOf(kits.getKit(name)));
        }
        return entries;
    }

    /**
     * @param warps the warp store
     * @return warp name to its location
     */
    static Map<String, String> ofWarps(final Warps warps) {
        final Map<String, String> entries = new TreeMap<>();
        for (final String name : warps.getList()) {
            try {
                entries.put(name, describe(warps.getWarp(name)));
            } catch (final Exception unreadable) {
                entries.put(name, "unreadable");
            }
        }
        return entries;
    }

    /**
     * @param jails the jail store
     * @return jail name to its location
     */
    static Map<String, String> ofJails(final Jails jails) {
        final Map<String, String> entries = new TreeMap<>();
        try {
            for (final String name : jails.getList()) {
                try {
                    entries.put(name, describe(jails.getJail(name)));
                } catch (final Exception unreadable) {
                    entries.put(name, "unreadable");
                }
            }
        } catch (final Exception unlistable) {
            return entries;
        }
        return entries;
    }

    /**
     * @param warnings the warning store
     * @return player to the warnings held for them
     */
    static Map<String, String> ofWarnings(final Warnings warnings) {
        final Map<String, String> entries = new TreeMap<>();
        for (final String player : warnings.getPlayers()) {
            final StringBuilder described = new StringBuilder();
            final List<Warnings.Warning> held = warnings.get(player);
            if (held == null) {
                continue;
            }
            for (final Warnings.Warning warning : held) {
                if (described.length() > 0) {
                    described.append(" | ");
                }
                described.append(warning.getTime()).append(' ').append(warning.getIssuer()).append(' ')
                        .append(warning.getReason());
            }
            entries.put(player, described.toString());
        }
        return entries;
    }

    /**
     * @param bounties the bounty store
     * @return player to the total on their head
     */
    static Map<String, String> ofBounties(final Bounties bounties) {
        final Map<String, String> entries = new TreeMap<>();
        for (final Bounties.Entry entry : bounties.top()) {
            entries.put(entry.getTarget(), String.valueOf(entry.getTotal()));
        }
        return entries;
    }

    /**
     * @param bars the boss bar store
     * @return bar id to its text and styling
     */
    static Map<String, String> ofBossBars(final BossBars bars) {
        final Map<String, String> entries = new TreeMap<>();
        for (final BossBars.Bar bar : bars.list()) {
            entries.put(bar.getId(), bar.getText() + ' ' + bar.getGradient() + ' ' + bar.getColour() + ' '
                    + bar.getStyle());
        }
        return entries;
    }

    /**
     * @param randomTeleport the random teleport store
     * @return configured location name to its centre and range
     */
    static Map<String, String> ofRandomTeleport(final RandomTeleport randomTeleport) {
        final Map<String, String> entries = new TreeMap<>();
        try {
            for (final String name : randomTeleport.listLocations()) {
                try {
                    entries.put(name, describe(randomTeleport.getCenter(name)) + ' '
                            + randomTeleport.getMinRange(name) + "-" + randomTeleport.getMaxRange(name));
                } catch (final RuntimeException unreadable) {
                    entries.put(name, "unreadable");
                }
            }
        } catch (final RuntimeException unlistable) {
            return entries;
        }
        return entries;
    }

    /**
     * @param resolver the custom item alias resolver
     * @return alias to the item it resolves to
     */
    static Map<String, String> ofCustomItems(final CustomItemResolver resolver) {
        final Map<String, String> entries = new TreeMap<>();
        for (final String name : resolver.getNames()) {
            try {
                final List<String> aliases = resolver.getAliasesFor(name);
                entries.put(name, aliases == null ? Collections.emptyList().toString() : aliases.toString());
            } catch (final Exception unreadable) {
                entries.put(name, "unreadable");
            }
        }
        return entries;
    }

    private static String describe(final Location location) {
        if (location == null) {
            return "none";
        }
        final String world = location.getWorld() == null ? "?" : location.getWorld().getName();
        return world + ' ' + location.getBlockX() + ' ' + location.getBlockY() + ' ' + location.getBlockZ();
    }
}
