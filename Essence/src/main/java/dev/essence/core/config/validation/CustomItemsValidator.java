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

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Checks the aliases in {@code custom_items.yml}.
 *
 * <p>{@code CustomItemResolver.reloadConfig} keeps an alias only when its value is a string and that string is an item
 * the item database has; the rest are skipped with no line in the log, which is how an alias an operator added and a
 * player cannot use look exactly alike. The file's own header states the rule this validator enforces as well: an alias
 * may not point at another entry in the same file, because resolution is a single lookup and a chain would stop halfway
 * and answer nothing.</p>
 */
public final class CustomItemsValidator extends ConfigValidator {

    /**
     * A validator over {@code custom_items.yml}.
     */
    public CustomItemsValidator() {
        super("custom_items.yml");
    }

    @Override
    protected void check(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode aliases = section("aliases", root.node("aliases"));
        if (aliases == null) {
            return;
        }

        final Set<String> names = new TreeSet<>();
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(aliases).entrySet()) {
            final String alias = String.valueOf(entry.getKey()).toLowerCase(Locale.ENGLISH);
            names.add(alias);
            expectString("aliases." + entry.getKey(), entry.getValue(), "the item name this alias stands for");
        }

        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : entries(aliases).entrySet()) {
            final String path = "aliases." + entry.getKey();
            final String alias = String.valueOf(entry.getKey()).toLowerCase(Locale.ENGLISH);
            final Object raw = entry.getValue().raw();
            if (!(raw instanceof String)) {
                continue;
            }
            final String target = ((String) raw).toLowerCase(Locale.ENGLISH);
            if (target.equals(alias)) {
                report(path, "the item name this alias stands for, not the alias itself", "the alias's own name (\"" + raw + "\")");
            } else if (names.contains(target)) {
                report(path, "an item name, never another alias in this file", "another alias in this file (\"" + raw + "\")");
            }
        }
    }
}
