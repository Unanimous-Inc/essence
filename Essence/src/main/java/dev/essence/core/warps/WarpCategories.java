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
package dev.essence.core.warps;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.Warps;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.IUser;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The warp categories declared under {@code warps.categories} in {@code config.yml}, and the view of them a
 * particular player may see.
 *
 * <p>A category is only as real as the warps filed under it: one whose every warp a viewer lacks the node for is
 * left out of that viewer's menu and listing, so the screen never shows a door that opens onto nothing.</p>
 */
public final class WarpCategories {

    private final Essence ess;

    public WarpCategories(final Essence ess) {
        this.ess = ess;
    }

    /** The category ids the config declares, in file order. */
    public List<String> declaredIds() {
        final List<String> ids = new ArrayList<>();
        final CommentedConfigurationNode section = config().getSection("warps.categories");
        if (section != null) {
            ids.addAll(ConfigurateUtil.getKeys(section));
        }
        return ids;
    }

    /** The title a category is shown with: its configured title, or the id itself when none is set. */
    public String titleOf(final String id) {
        final String raw = setting(id, "title");
        return raw == null || raw.isEmpty() ? id : raw;
    }

    /** The material name configured as a category's icon, or null when none is configured. */
    public String iconOf(final String id) {
        final String raw = setting(id, "icon");
        return raw == null || raw.trim().isEmpty() ? null : raw.trim();
    }

    private String setting(final String id, final String key) {
        final CommentedConfigurationNode section = config().getSection("warps.categories");
        if (section == null) {
            return null;
        }
        return section.node(id).node(key).getString(null);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /**
     * Whether a player may use a warp under its stated permission or the per-warp permission setting.
     *
     * <p>A warp whose file names its own permission is governed by that node whether or not
     * {@code per-warp-permission} is on, which is what {@code /warp <name>} has always checked. Listings and
     * screens follow the same rule so they never offer a warp the teleport would refuse.</p>
     *
     * @param ess the plugin
     * @param viewer the player, or null for the console
     * @param warp the warp name as the store spells it
     * @return true when the viewer may use the warp
     */
    public static boolean canUse(final Essence ess, final IUser viewer, final String warp) {
        if (viewer == null) {
            return true;
        }
        final String stated = ((Warps) ess.getWarps()).getWarpPermission(warp);
        if (!stated.isEmpty()) {
            return viewer.isAuthorized(stated);
        }
        if (!((Settings) ess.getSettings()).getPerWarpPermission()) {
            return true;
        }
        return viewer.isAuthorized("essence.warps." + warp);
    }

    /**
     * The categories and warps one player may see, in the order the config declares them followed by any category
     * the config does not name, sorted.
     *
     * @param viewer the player, or null for every warp
     * @return category id to the warp names in it, categories without a visible warp left out
     */
    public Map<String, List<String>> visible(final IUser viewer) {
        final Map<String, List<String>> groups = new LinkedHashMap<>();
        for (final String warp : this.ess.getWarps().getList()) {
            if (!canUse(this.ess, viewer, warp)) {
                continue;
            }
            final String category = this.ess.getWarps().getCategory(warp);
            groups.computeIfAbsent(category, key -> new ArrayList<>()).add(warp);
        }
        final Map<String, List<String>> ordered = new LinkedHashMap<>();
        for (final String id : declaredIds()) {
            final String key = id.toLowerCase(java.util.Locale.ENGLISH);
            if (groups.containsKey(key)) {
                ordered.put(key, groups.remove(key));
            }
        }
        final List<String> rest = new ArrayList<>(groups.keySet());
        Collections.sort(rest);
        for (final String id : rest) {
            ordered.put(id, groups.get(id));
        }
        return ordered;
    }

    /** The warps of one category a player may see, in name order. */
    public List<String> warpsIn(final IUser viewer, final String category) {
        final List<String> names = visible(viewer).get(category.toLowerCase(java.util.Locale.ENGLISH));
        return names == null ? Collections.<String>emptyList() : names;
    }

    /** The default category id. */
    public static String defaultCategory() {
        return Warps.DEFAULT_CATEGORY;
    }
}
