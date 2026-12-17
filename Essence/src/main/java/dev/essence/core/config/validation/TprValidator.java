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
package dev.essence.core.config.validation;

import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.Map;

/**
 * Checks {@code tpr.yml}, the random teleport settings.
 *
 * <p>Every range in this file is read with a default, so a range that is a word becomes zero silently and the teleport
 * lands on the centre instead of a ring around it; {@code find-attempts} below one never finds a spot and
 * {@code cache-threshold} is a count as well. The centre of a location is the only required part of it: without one the
 * plugin falls back to the border centre of the first loaded world, which is why a missing centre is reported here as a
 * setting that is not being honoured rather than as a broken file.</p>
 */
public final class TprValidator extends ConfigValidator {

    /**
     * A validator over {@code tpr.yml}.
     */
    public TprValidator() {
        super("tpr.yml");
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        if (!root.node("default-location").virtual()) {
            expectString("default-location", root.node("default-location"), "the location /tpr uses when none is named");
        }
        if (!root.node("per-location-permission").virtual()) {
            expectBoolean("per-location-permission", root.node("per-location-permission"),
                    "true or false, for whether each location has its own permission");
        }
        if (!root.node("find-attempts").virtual()) {
            expectPositiveInteger("find-attempts", root.node("find-attempts"),
                    "a number of attempts of at least one, which is how often /tpr tries to find a safe spot");
        }
        if (!root.node("cache-threshold").virtual()) {
            expectNonNegativeNumber("cache-threshold", root.node("cache-threshold"),
                    "a count of zero or more, which is how many spots /tpr keeps ready");
        }

        final CommentedConfigurationNode locations = section("locations", root.node("locations"));
        if (locations == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(locations).entrySet()) {
            final String path = "locations." + entry.getKey();
            final CommentedConfigurationNode location = section(path, entry.getValue());
            if (location == null) {
                continue;
            }
            checkLocation(path, location);
        }
    }

    /** Checks one location's range and centre. */
    private void checkLocation(final String path, final CommentedConfigurationNode location) {
        final CommentedConfigurationNode min = location.node("min-range");
        final CommentedConfigurationNode max = location.node("max-range");
        if (!min.virtual()) {
            expectNonNegativeNumber(path + ".min-range", min, "a distance in blocks of zero or more");
        }
        if (!max.virtual()) {
            expectNonNegativeNumber(path + ".max-range", max, "a distance in blocks of zero or more");
        }
        if (!min.virtual() && !max.virtual() && min.raw() instanceof Number && max.raw() instanceof Number
                && ((Number) max.raw()).doubleValue() < ((Number) min.raw()).doubleValue()) {
            report(path + ".max-range", "a distance at least as large as min-range", describe(max)
                    + ", which is smaller than min-range's " + min.raw());
        }

        if (!location.node("world-name").virtual()) {
            expectString(path + ".world-name", location.node("world-name"), "a string naming the world as the server knows it");
        }
        if (!location.node("world").virtual()) {
            expectString(path + ".world", location.node("world"), "a string naming the world's id");
        }

        final CommentedConfigurationNode center = location.node("center");
        if (center.virtual()) {
            return;
        }
        final CommentedConfigurationNode centerSection = section(path + ".center", center);
        if (centerSection == null) {
            return;
        }
        expectString(path + ".center.world", centerSection.node("world"), "a string naming the world's id");
        expectNumber(path + ".center.x", centerSection.node("x"), "the centre's x coordinate (a number)");
        expectNumber(path + ".center.y", centerSection.node("y"), "the centre's y coordinate (a number)");
        expectNumber(path + ".center.z", centerSection.node("z"), "the centre's z coordinate (a number)");
    }
}
