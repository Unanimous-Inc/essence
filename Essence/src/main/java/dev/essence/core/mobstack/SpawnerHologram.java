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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.holograms.Hologram;
import dev.essence.core.holograms.Holograms;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Floats one hologram above a stacked spawner block, through the holograms module on main: created on the first stack,
 * rewritten when the stack moves, removed when the block's spawners are gone, the {@code stack-hologram} switch is off
 * or the holograms module is disabled.
 */
final class SpawnerHologram {

    private static final double HEIGHT = 0.8D;

    private SpawnerHologram() {
    }

    /**
     * The hologram id one block owns; stable for the block and within the holograms module's id pattern.
     *
     * @param location the spawner's block
     * @return the id
     */
    static String idOf(final Location location) {
        return "sp-" + Integer.toHexString(SpawnerEntry.keyOf(location).hashCode() & 0x7fffffff);
    }

    /**
     * Shows or rewrites the stack hologram of one spawner, or clears it when the switch or the holograms module is off
     * or the stack is one.
     *
     * @param ess the plugin
     * @param entry the spawner
     */
    static void sync(final Essence ess, final SpawnerEntry entry) {
        final Location center = entry.center();
        if (center == null) {
            return;
        }
        if (!ess.getModules().isEnabled(CoreModule.HOLOGRAMS)) {
            clear(ess, center);
            return;
        }
        final SpawnerRules rules = new SpawnerRules(ess);
        if (!rules.stackHologram() || entry.getStack() <= 1) {
            clear(ess, center);
            return;
        }
        final String line = format(rules.hologramFormat(), entry);
        final Location anchor = center.clone().add(0.0D, HEIGHT, 0.0D);
        try {
            final Hologram existing = ess.getHolograms().get(idOf(center));
            if (existing == null) {
                ess.getHolograms().create(idOf(center), anchor, line, "");
            } else if (!existing.getLines().isEmpty() && !line.equals(existing.getLines().get(0))) {
                ess.getHolograms().setLine(idOf(center), 0, line);
            }
        } catch (final RuntimeException refused) {
            ess.getLogger().warning("holograms.yml refused the spawner hologram: " + refused.getMessage());
        }
    }

    /**
     * Shows, rewrites or clears every registered spawner's stack hologram in one batch.
     *
     * @param ess the plugin
     */
    static void syncAll(final Essence ess) {
        final Holograms holograms = ess.getHolograms();
        if (holograms == null) {
            return;
        }
        final SpawnerRules rules = new SpawnerRules(ess);
        final Map<String, Holograms.Definition> definitions = new LinkedHashMap<>();
        final List<String> removals = new ArrayList<>();
        for (final SpawnerEntry entry : ess.getSpawners().all()) {
            final Location center = entry.center();
            if (center == null) {
                continue;
            }
            final String id = idOf(center);
            if (!rules.stackHologram() || entry.getStack() <= 1) {
                if (holograms.exists(id)) {
                    removals.add(id);
                }
                continue;
            }
            final String line = format(rules.hologramFormat(), entry);
            final Hologram existing = holograms.get(id);
            if (existing == null || existing.getLines().isEmpty() || !line.equals(existing.getLines().get(0))) {
                definitions.put(id, new Holograms.Definition(id, center.clone().add(0.0D, HEIGHT, 0.0D), line));
            }
        }
        try {
            holograms.applyBatch(definitions, removals);
        } catch (final RuntimeException refused) {
            ess.getLogger().warning("holograms.yml refused the spawner hologram: " + refused.getMessage());
        }
    }

    /**
     * Removes the hologram a block's stack floated, leaving any hologram an admin placed on its own alone.
     *
     * @param ess the plugin
     * @param location the spawner's block
     */
    static void clear(final Essence ess, final Location location) {
        try {
            ess.getHolograms().delete(idOf(location));
        } catch (final RuntimeException refused) {
            ess.getLogger().warning("holograms.yml refused clearing the spawner hologram: " + refused.getMessage());
        }
    }

    /**
     * Fills a format with the spawner's mob type and stack.
     *
     * @param format the configured format
     * @param entry the spawner
     * @return the text with the placeholders replaced
     */
    static String format(final String format, final SpawnerEntry entry) {
        return format.replace("{type}", entry.getType().name().toLowerCase(Locale.ENGLISH))
                .replace("{stack}", String.valueOf(entry.getStack()));
    }
}
