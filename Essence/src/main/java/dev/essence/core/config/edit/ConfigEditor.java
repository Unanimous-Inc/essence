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
package dev.essence.core.config.edit;

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.legacy.api.IEssence;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Opens the files the menus can edit, as drafts of their own.
 *
 * <p>The list is built from what exists on disk rather than from a constant: a warp file deleted outside the menus
 * stops being offered, and a new one appears without a restart. A document's permission node is derived from the
 * reload target it is saved through, so every warp file shares {@code essence.config.warps} instead of inventing a node
 * per warp.</p>
 */
public final class ConfigEditor {
    private static final List<String> FIXED = Arrays.asList("config.yml", "kits.yml", "tpr.yml", "quests.yml",
            "events.yml", "perworld.yml", "pvp.yml", "messages", "hud.yml", "worth.yml", "bounties.yml",
            "worlds.yml", "geoip.yml");

    private final IEssence ess;
    private final ConfigReloadService reload;

    /**
     * Ties the editor to the plugin and to the service that validates and reloads what it writes.
     *
     * @param ess the plugin
     * @param reload the reload service
     */
    public ConfigEditor(final IEssence ess, final ConfigReloadService reload) {
        this.ess = ess;
        this.reload = reload;
    }

    /**
     * The documents an admin can open, in menu order: the fixed files, then one entry per warp file.
     *
     * @return the document ids
     */
    public List<String> ids() {
        final List<String> ids = new ArrayList<>(FIXED);
        final List<String> warps = new ArrayList<>();
        final File[] files = new File(this.ess.getDataFolder(), "warps").listFiles();
        if (files != null) {
            for (final File file : files) {
                if (file.isFile() && file.getName().endsWith(".yml")) {
                    warps.add("warps/" + file.getName());
                }
            }
        }
        Collections.sort(warps);
        ids.addAll(warps);
        return ids;
    }

    /**
     * Returns whether a document of this name can be opened.
     *
     * @param id the document id
     * @return true when the file exists in a shape the menus can edit
     */
    public boolean knows(final String id) {
        return this.ids().contains(id);
    }

    /**
     * The permission node a document is edited under.
     *
     * @param id the document id
     * @return the node, {@code essence.config.<file>}
     */
    public String node(final String id) {
        return "essence.config." + this.targetOf(id);
    }

    /**
     * Opens one document as a draft, without changing the file.
     *
     * @param id the document id
     * @return the draft
     * @throws ConfigCandidateException when the file does not parse or cannot be read
     */
    public ConfigDocument open(final String id) throws ConfigCandidateException {
        if ("messages".equals(id)) {
            return PropertiesDocument.read(this.ess, id, "messages");
        }
        if (id.startsWith("warps/")) {
            final File warps = new File(this.ess.getDataFolder(), "warps");
            return YamlDocument.read(id, "warps", new File(warps, id.substring("warps/".length())));
        }
        if (FIXED.contains(id)) {
            return YamlDocument.read(id, id, new File(this.ess.getDataFolder(), id));
        }
        throw new ConfigCandidateException(ConfigProblem.of(new File(this.ess.getDataFolder(), id), null,
                "a file the menus can edit", "no editable file has that name"));
    }

    /**
     * The reload target that validates and reloads one document.
     *
     * @param id the document id
     * @return the target id
     */
    public String targetOf(final String id) {
        return id.startsWith("warps/") ? "warps" : id;
    }

    /**
     * The reload service these documents save through.
     *
     * @return the service
     */
    public ConfigReloadService reload() {
        return this.reload;
    }
}
