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
 * Checks the jails in {@code jail.yml}.
 *
 * <p>{@code Jails.reloadConfig} skips a jail whose {@code world} is missing or empty - the jail stops existing, and a
 * player released by {@code /unjail} is released from nowhere - and reads the coordinates through
 * {@link dev.essence.core.config.entities.LazyLocation}, whose {@code getDouble()} default turns a missing or unreadable
 * coordinate into zero. A jail at the origin of a world is not a jail, so both are reported.</p>
 */
public final class JailsValidator extends ConfigValidator {

    /**
     * A validator over {@code jail.yml}.
     */
    public JailsValidator() {
        super("jail.yml");
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode jails = section("jails", root.node("jails"));
        if (jails == null) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(jails).entrySet()) {
            final String path = "jails." + entry.getKey();
            final CommentedConfigurationNode jail = section(path, entry.getValue());
            if (jail == null) {
                continue;
            }
            expectString(path + ".world", jail.node("world"), "a string naming the world the jail is in");
            if (!jail.node("world-name").virtual()) {
                expectString(path + ".world-name", jail.node("world-name"), "a string naming the world as the server knows it");
            }
            expectNumber(path + ".x", jail.node("x"), "the jail's x coordinate (a number)");
            expectNumber(path + ".y", jail.node("y"), "the jail's y coordinate (a number)");
            expectNumber(path + ".z", jail.node("z"), "the jail's z coordinate (a number)");
            if (!jail.node("yaw").virtual()) {
                expectNumber(path + ".yaw", jail.node("yaw"), "the direction the prisoner faces (a number of degrees)");
            }
            if (!jail.node("pitch").virtual()) {
                expectNumber(path + ".pitch", jail.node("pitch"), "the angle the prisoner looks up or down (a number of degrees)");
            }
        }
    }
}
