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

import dev.essence.core.RandomTeleport;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.api.IJails;
import dev.essence.core.api.IWarps;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.legacy.api.IEssence;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * Finds what still points at a world, so a command that would break it can refuse and name the references instead.
 *
 * <p>Everything Essence stores that names a world is checked: a warp, a jail cell, a random-teleport group, a home in
 * the userdata folder, and the plugin's own {@code default-world}. The answer is a short phrase per kind -
 * a count with up to three examples - because the operator's next move is to go and change those, and a full listing
 * of every home on a large server would bury that.</p>
 *
 * <p>The home scan reads every userdata file rather than the cached users: the homes that matter are exactly the ones
 * belonging to players who are offline, and loading every account into the cache to answer an admin's question would
 * cost more than reading the files. That scan is why {@link #to(String)} belongs on a command's path and nowhere else -
 * it is one file read per account on the server, which is the right price for an operator retiring a world and the
 * wrong one for anything that runs per tick, per join or per teleport.</p>
 */
public final class WorldReferences {
    /** How many names of one kind a phrase lists before summarising the rest. */
    private static final int EXAMPLES = 3;

    private final transient IEssence ess;

    public WorldReferences(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * Collects every reference to a world.
     *
     * @param worldName the world about to be unloaded or deleted
     * @return one phrase per kind of reference, empty when nothing points at the world
     */
    public List<String> to(final String worldName) {
        final List<String> references = new ArrayList<>();
        if (worldName.equals(this.ess.getWorlds().getDefaultWorldName())) {
            references.add("the default-world in worlds.yml");
        }
        final List<String> warps = this.warps(worldName);
        if (!warps.isEmpty()) {
            references.add(count(warps, "warp", "warps"));
        }
        final List<String> jails = this.jails(worldName);
        if (!jails.isEmpty()) {
            references.add(count(jails, "jail cell", "jail cells"));
        }
        final List<String> groups = this.randomTeleportGroups(worldName);
        if (!groups.isEmpty()) {
            references.add(count(groups, "random-teleport group", "random-teleport groups"));
        }
        final List<String> homes = this.homesIn(worldName);
        if (!homes.isEmpty()) {
            references.add(count(homes, "home", "homes"));
        }
        return references;
    }

    private List<String> warps(final String worldName) {
        final List<String> names = new ArrayList<>();
        final IWarps warps = this.ess.getWarps();
        for (final String warp : warps.getList()) {
            if (worldName.equals(warps.getWarpWorld(warp))) {
                names.add(warp);
            }
        }
        return names;
    }

    private List<String> jails(final String worldName) {
        final List<String> names = new ArrayList<>();
        final IJails jails = this.ess.getJails();
        final List<String> stored;
        try {
            stored = new ArrayList<>(jails.getList());
        } catch (final Exception unreadable) {
            // The store cannot list its cells, so this check cannot see them. Saying so is better than reporting "no
            // references" and letting an unload break a cell nobody was told about.
            this.ess.getLogger().log(Level.WARNING, "Could not read the jail cells while checking which worlds are "
                    + "still referenced: " + unreadable.getMessage());
            return names;
        }
        for (final String jail : stored) {
            if (worldName.equals(jails.getJailWorld(jail))) {
                names.add(jail);
            }
        }
        return names;
    }

    private List<String> randomTeleportGroups(final String worldName) {
        final List<String> groups = new ArrayList<>();
        final RandomTeleport randomTeleport = this.ess.getRandomTeleport();
        if (randomTeleport == null) {
            return groups;
        }
        for (final String group : randomTeleport.listLocations()) {
            final LazyLocation center = randomTeleport.getConfig().getLocation("locations." + group + ".center");
            if (center != null && worldName.equals(worldOf(center))) {
                groups.add(group);
            }
        }
        return groups;
    }

    private List<String> homesIn(final String worldName) {
        final List<String> homes = new ArrayList<>();
        final File[] files = new File(this.ess.getDataFolder(), "userdata").listFiles();
        if (files == null) {
            return homes;
        }
        for (final File file : files) {
            if (!file.isFile() || !file.getName().toLowerCase(Locale.ENGLISH).endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration userdata = new EssenceConfiguration(file);
            try {
                userdata.load();
            } catch (final RuntimeException unreadable) {
                continue;
            }
            final Map<String, LazyLocation> recorded = userdata.getLocationSectionMap("homes");
            if (recorded == null || recorded.isEmpty()) {
                continue;
            }
            final String owner = userdata.getString("lastAccountName", file.getName());
            for (final Map.Entry<String, LazyLocation> home : recorded.entrySet()) {
                if (home.getValue() != null && worldName.equals(worldOf(home.getValue()))) {
                    homes.add(owner + "'s '" + home.getKey() + "'");
                }
            }
        }
        return homes;
    }

    /**
     * @param recorded a location the plugin holds
     * @return the world it is recorded in, preferring the name over the identifier so a message says "world_nether"
     */
    private static String worldOf(final LazyLocation recorded) {
        final String name = recorded.worldName();
        return name == null || name.isEmpty() ? recorded.world() : name;
    }

    /**
     * Renders one kind of reference as a count with a few examples.
     *
     * @param names the names found
     * @param single the noun for one
     * @param plural the noun for several
     * @return the phrase
     */
    private static String count(final List<String> names, final String single, final String plural) {
        final String noun = names.size() == 1 ? single : plural;
        final StringBuilder examples = new StringBuilder();
        for (int index = 0; index < names.size() && index < EXAMPLES; index++) {
            if (examples.length() > 0) {
                examples.append(", ");
            }
            examples.append('\'').append(names.get(index)).append('\'');
        }
        if (names.size() > EXAMPLES) {
            examples.append(", and ").append(names.size() - EXAMPLES).append(" more");
        }
        return names.size() + ' ' + noun + " (" + examples + ')';
    }
}
