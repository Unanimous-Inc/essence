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
package dev.essence.core.config;

import org.spongepowered.configurate.ConfigurationNode;

/**
 * Names what a configuration node holds, in the words a refusal uses.
 *
 * <p>A refusal that says "expected a list, found a single value" tells the admin what to write. The same words are
 * used by the reload's validators and by the editor that offers the value for editing, so the two cannot disagree
 * about what the file holds.</p>
 */
public final class ConfigNodes {

    private ConfigNodes() {
    }

    /**
     * Describes the value at a node for a refusal message.
     *
     * @param node the node, or null for a path the file does not have
     * @return "a list", "a section", "a single value", or "nothing"
     */
    public static String describe(final ConfigurationNode node) {
        if (node == null || node.raw() == null) {
            return "nothing";
        }
        if (node.isList()) {
            return "a list";
        }
        if (node.isMap()) {
            return "a section";
        }
        return "a single value";
    }
}
