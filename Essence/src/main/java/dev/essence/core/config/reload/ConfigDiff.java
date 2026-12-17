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

import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurationNode;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Counts what a candidate changed against the running configuration by walking both trees to their leaves.
 *
 * <p>A leaf is a scalar, a list, or an empty section: those are the values a reader sees, so a kit whose item list
 * gained one entry counts as one changed leaf rather than as one change per line of the list.</p>
 */
public final class ConfigDiff {

    private ConfigDiff() {
    }

    /**
     * Counts the entries that differ between two trees.
     *
     * @param before the running configuration
     * @param after the validated candidate
     * @return the counts
     */
    public static ChangeCounts between(final CommentedConfigurationNode before, final CommentedConfigurationNode after) {
        final Map<String, Object> oldLeaves = leaves(before);
        final Map<String, Object> newLeaves = leaves(after);
        int added = 0;
        int changed = 0;
        int removed = 0;
        for (final Map.Entry<String, Object> entry : newLeaves.entrySet()) {
            if (!oldLeaves.containsKey(entry.getKey())) {
                added++;
            } else if (!Objects.equals(oldLeaves.get(entry.getKey()), entry.getValue())) {
                changed++;
            }
        }
        for (final String path : oldLeaves.keySet()) {
            if (!newLeaves.containsKey(path)) {
                removed++;
            }
        }
        return ChangeCounts.of(added, changed, removed);
    }

    private static Map<String, Object> leaves(final ConfigurationNode root) {
        final Map<String, Object> leaves = new HashMap<>();
        collect(root, "", leaves);
        return leaves;
    }

    private static void collect(final ConfigurationNode node, final String path, final Map<String, Object> leaves) {
        final Map<Object, ? extends ConfigurationNode> children = node.childrenMap();
        if (children.isEmpty()) {
            leaves.put(path, node.raw());
            return;
        }
        for (final Map.Entry<Object, ? extends ConfigurationNode> entry : children.entrySet()) {
            final String childPath = path.isEmpty() ? String.valueOf(entry.getKey()) : path + '.' + entry.getKey();
            collect(entry.getValue(), childPath, leaves);
        }
    }
}
