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
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

/** Provides %essence_*% placeholders through PlaceholderAPI. */
public final class EssencePlaceholderExpansion extends PlaceholderExpansion {

    private final Essence plugin;

    private EssencePlaceholderExpansion(final Essence plugin) {
        this.plugin = plugin;
    }

    public static void register(final Plugin plugin) {
        new EssencePlaceholderExpansion((Essence) plugin).register();
    }

    @Override
    public String getIdentifier() {
        return "essence";
    }

    @Override
    public String getAuthor() {
        return "Essence contributors";
    }

    @Override
    public String getVersion() {
        return this.plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public boolean canRegister() {
        return true;
    }

    @Override
    public String onRequest(final OfflinePlayer player, final String identifier) {
        return PlaceholderSupport.resolve(this.plugin, player, identifier);
    }
}
