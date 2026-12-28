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
package dev.essence.core.gui;

import dev.essence.api.v2.services.WorldEntry;
import dev.essence.core.Essence;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.reload.ReloadResult;
import dev.essence.core.commands.WarpNotFoundException;
import org.bukkit.Location;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The read-only view of the files {@code /essence reload} knows: what state each file is in, and the keys the plugin is
 * <em>serving</em> with their types.
 *
 * <p>A file is read through the store that is serving it, never through the bytes on disk, so a file that was edited
 * and not reloaded shows the values the plugin still runs on. That is the whole point of the screen: where the file
 * and the running configuration differ, an operator sees the difference instead of a second copy of the file.</p>
 *
 * <p>No value is written anywhere here, and nothing is reloaded: a snapshot is taken for one file and thrown away when
 * the file's bytes or its last reload move on.</p>
 */
final class ConfigBrowser {

    /** How deep a tree's leaves are listed, so one deeply nested file cannot fill the screen with its own noise. */
    private static final int MAX_DEPTH = 6;

    private final Essence ess;
    private final Map<String, Snapshot> snapshots = new HashMap<>();

    ConfigBrowser(final Essence ess) {
        this.ess = ess;
    }

    /** The files the reload service knows, in its own order. */
    List<String> files() {
        return this.ess.getConfigReload().ids();
    }

    /**
     * The message key for one file's state, read from the last reload's outcome and then from the file's own bytes:
     * a file whose bytes moved after the last applied reload is one the plugin is not serving as it sits on disk.
     *
     * @param id the file's id
     * @return the message key
     */
    String stateKey(final String id) {
        final ReloadResult last = this.ess.getConfigReload().lastResult(id);
        if (last != null && last.status() == ReloadResult.Status.REFUSED) {
            return "config-state-refused";
        }
        if (last != null && last.status() == ReloadResult.Status.FAILED) {
            return "config-state-failed";
        }
        if (this.modifiedAt(id) > this.ess.getConfigReload().lastAppliedAt(id)) {
            return "config-state-changed";
        }
        return "config-state-clean";
    }

    /**
     * What the last refusal said, in the store's own words: the file, the line and what the parser expected.
     *
     * @param id the file's id
     * @return the problem's description, or the failure, or an empty string
     */
    String stateDetail(final String id) {
        final ReloadResult last = this.ess.getConfigReload().lastResult(id);
        if (last == null) {
            return "";
        }
        if (!last.problems().isEmpty()) {
            final ConfigProblem problem = last.problems().get(0);
            return problem.describe();
        }
        return last.failure() == null ? "" : last.failure();
    }

    /**
     * The keys one file holds, sorted, as the plugin is serving them.
     *
     * @param id the file's id
     * @return the key paths
     */
    List<String> keys(final String id) {
        final List<String> keys = new ArrayList<>(this.snapshot(id).values.keySet());
        Collections.sort(keys, String.CASE_INSENSITIVE_ORDER);
        return keys;
    }

    /**
     * The live value of one key.
     *
     * @param id the file's id
     * @param key the key path
     * @return the value as the screen shows it, or an empty string
     */
    String value(final String id, final String key) {
        final String value = this.snapshot(id).values.get(key);
        return value == null ? "" : value;
    }

    /**
     * The type of one key's value.
     *
     * @param id the file's id
     * @param key the key path
     * @return the type name, or an empty string
     */
    String type(final String id, final String key) {
        final String type = this.snapshot(id).types.get(key);
        return type == null ? "" : type;
    }

    /**
     * One file's live keys and their values, built once and reused until the file or its last reload moves.
     *
     * @param id the file's id
     * @return the snapshot
     */
    private Snapshot snapshot(final String id) {
        final long stamp = this.ess.getConfigReload().lastAppliedAt(id) + this.modifiedAt(id);
        Snapshot snapshot = this.snapshots.get(id);
        if (snapshot != null && snapshot.stamp == stamp) {
            return snapshot;
        }
        snapshot = new Snapshot(stamp);
        final CommentedConfigurationNode tree = this.treeOf(id);
        if (tree != null) {
            this.walk("", tree, snapshot, 0);
        } else {
            this.summarize(id, snapshot);
        }
        this.snapshots.put(id, snapshot);
        return snapshot;
    }

    /** The live configuration node a file is served from, or null for a file whose live state is typed records. */
    private CommentedConfigurationNode treeOf(final String id) {
        if ("config.yml".equals(id)) {
            return this.ess.getSettings() instanceof dev.essence.core.Settings
                    ? ((dev.essence.core.Settings) this.ess.getSettings()).getConfig().getRootNode() : null;
        }
        if ("kits.yml".equals(id)) {
            return this.ess.getKits().getConfig().getRootNode();
        }
        if ("tpr.yml".equals(id)) {
            return this.ess.getRandomTeleport().getConfig().getRootNode();
        }
        if ("events.yml".equals(id)) {
            return this.ess.getEvents().getConfig().getRootNode();
        }
        if ("perworld.yml".equals(id)) {
            return this.ess.getWorldSpawns().getConfig().getRootNode();
        }
        if ("pvp.yml".equals(id)) {
            return this.ess.getPvp().getConfig().getRootNode();
        }
        if ("hud.yml".equals(id)) {
            return this.ess.getHud().getConfig().getRootNode();
        }
        if ("worlds.yml".equals(id)) {
            return this.ess.getWorlds().getTree();
        }
        if ("worth.yml".equals(id)) {
            return this.ess.getWorth().getConfig();
        }
        if ("bounties.yml".equals(id)) {
            return this.ess.getBounties().getConfig();
        }
        return null;
    }

    /** The leaves of one live tree, as {@code path -> value} with the type each value has. */
    private void walk(final String path, final CommentedConfigurationNode node, final Snapshot snapshot, final int depth) {
        if (node.isMap()) {
            if (depth >= MAX_DEPTH) {
                snapshot.put(path, "<nested section>", "SECTION");
                return;
            }
            for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : node.childrenMap().entrySet()) {
                final String child = path.isEmpty() ? String.valueOf(entry.getKey())
                        : path + "." + entry.getKey();
                this.walk(child, entry.getValue(), snapshot, depth + 1);
            }
            return;
        }
        if (node.isList()) {
            snapshot.put(path, node.childrenList().size() + " entries", "LIST");
            return;
        }
        final Object raw = node.raw();
        snapshot.put(path, node.getString(""), raw == null ? "NULL" : raw.getClass().getSimpleName().toUpperCase(Locale.ROOT));
    }

    /** A file whose live state is typed records rather than a tree: a few rows that name what the plugin serves. */
    private void summarize(final String id, final Snapshot snapshot) {
        if ("worlds.yml".equals(id)) {
            for (final Map.Entry<String, WorldEntry> entry : this.ess.getWorlds().getEntries().entrySet()) {
                snapshot.put(entry.getKey(), this.worldValue(entry.getValue()), "WORLD");
            }
            return;
        }
        if ("warps".equals(id)) {
            for (final String warp : this.ess.getWarps().getList()) {
                snapshot.put(warp, this.warpValue(warp), "WARP");
            }
            return;
        }
        if ("messages".equals(id)) {
            snapshot.put("locale", String.valueOf(this.ess.getI18n().getCurrentLocale()), "LOCALE");
            snapshot.put("bundle", "messages", "BUNDLE");
            return;
        }
        snapshot.put("storage", "one file per player", "HOMES");
    }

    private String worldValue(final WorldEntry entry) {
        if (entry == null) {
            return "";
        }
        final StringBuilder value = new StringBuilder();
        value.append(entry.type() == null ? "NORMAL" : entry.type().name());
        if (entry.settings() != null && entry.settings().difficulty() != null) {
            value.append(", difficulty ").append(entry.settings().difficulty().name());
        }
        return value.toString();
    }

    private String warpValue(final String warp) {
        try {
            final Location location = this.ess.getWarps().getWarp(warp);
            if (location == null) {
                return "unset";
            }
            return String.format(Locale.ROOT, "%s %d %d %d", String.valueOf(location.getWorld() == null ? "?"
                    : location.getWorld().getName()), Long.valueOf(Math.round(location.getX())),
                    Long.valueOf(Math.round(location.getY())), Long.valueOf(Math.round(location.getZ())));
        } catch (final WarpNotFoundException absent) {
            return "missing";
        }
    }

    /** When the file a reload id names was last written, or 0 when it has no single file behind it. */
    private long modifiedAt(final String id) {
        final File file = this.fileOf(id);
        return file == null || !file.isFile() ? 0L : file.lastModified();
    }

    /** The file a reload id names, for the states that compare its bytes with the last applied reload. */
    private File fileOf(final String id) {
        if ("messages".equals(id)) {
            return new File(this.ess.getDataFolder(), "messages.properties");
        }
        if ("warps".equals(id)) {
            return new File(this.ess.getDataFolder(), "warps");
        }
        if ("homes".equals(id)) {
            return null;
        }
        return new File(this.ess.getDataFolder(), id);
    }

    /** One file's live values and types, and the stamp they were read at. */
    private static final class Snapshot {
        private final long stamp;
        private final Map<String, String> values = new LinkedHashMap<>();
        private final Map<String, String> types = new LinkedHashMap<>();

        Snapshot(final long stamp) {
            this.stamp = stamp;
        }

        void put(final String key, final String value, final String type) {
            this.values.put(key, value);
            this.types.put(key, type);
        }
    }
}
