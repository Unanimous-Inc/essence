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
import dev.essence.core.config.ConfigNodes;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ModuleSettingChecks;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.loader.ParsingException;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * A YAML file held as a draft, editable one scalar or one list entry at a time.
 *
 * <p>The draft is parsed from the file's bytes and kept in memory; nothing is written until the document is saved, and
 * a save that the store refuses puts the original bytes back. Values keep the type the admin typed when it is a number,
 * a boolean or plain text, so changing {@code delay} writes {@code 10} rather than {@code "10"}.</p>
 */
public final class YamlDocument extends ConfigDocument {
    private final YamlConfigurationLoader loader;
    private final CommentedConfigurationNode draft;

    private YamlDocument(final String id, final String targetId, final File file, final byte[] original,
                         final YamlConfigurationLoader loader, final CommentedConfigurationNode draft) {
        super(id, targetId, file, original);
        this.loader = loader;
        this.draft = draft;
    }

    /**
     * Parses one YAML file into a draft.
     *
     * @param id the name the menu shows
     * @param targetId the reload target that validates and reloads this file
     * @param file the file to edit
     * @return the draft
     * @throws ConfigCandidateException when the file does not parse, naming the file, line and expectation
     */
    public static YamlDocument read(final String id, final String targetId, final File file)
            throws ConfigCandidateException {
        final byte[] original;
        try {
            original = Files.readAllBytes(file.toPath());
        } catch (final IOException unreadable) {
            throw new ConfigCandidateException(ConfigProblem.of(file, null, "a readable file", unreadable.getMessage()));
        }
        final YamlConfigurationLoader loader = YamlConfigurationLoader.builder().file(file).build();
        try {
            return new YamlDocument(id, targetId, file, original, loader, loader.load());
        } catch (final ParsingException refused) {
            throw new ConfigCandidateException(ConfigProblem.parseFailure(file, refused));
        } catch (final ConfigurateException unreadable) {
            throw new ConfigCandidateException(ConfigProblem.of(file, null, "a readable YAML document", unreadable.getMessage()));
        }
    }

    @Override
    public List<String> paths() {
        final List<String> paths = new ArrayList<>();
        this.collect(this.draft, "", paths);
        Collections.sort(paths);
        return paths;
    }

    private void collect(final CommentedConfigurationNode node, final String path, final List<String> paths) {
        final Map<Object, CommentedConfigurationNode> children = node.childrenMap();
        if (children.isEmpty() || node.isList()) {
            if (!path.isEmpty()) {
                paths.add(path);
            }
            return;
        }
        for (final Map.Entry<Object, CommentedConfigurationNode> entry : children.entrySet()) {
            final String childPath = path.isEmpty() ? String.valueOf(entry.getKey()) : path + '.' + entry.getKey();
            if (ModuleSettingChecks.hidden(this.id(), childPath)) {
                continue;
            }
            this.collect(entry.getValue(), childPath, paths);
        }
    }

    @Override
    public boolean isList(final String path) {
        return this.node(path).isList();
    }

    @Override
    public List<String> entries(final String path) {
        final List<String> entries = new ArrayList<>();
        for (final CommentedConfigurationNode child : this.node(path).childrenList()) {
            entries.add(child.raw() == null ? ConfigNodes.describe(child) : String.valueOf(child.raw()));
        }
        return entries;
    }

    @Override
    public String value(final String path) {
        final Object raw = this.node(path).raw();
        return raw == null ? "" : String.valueOf(raw);
    }

    @Override
    public void setValue(final String path, final String text) {
        this.node(path).raw(typed(text));
        this.touched();
    }

    @Override
    public void addEntry(final String path, final String text) {
        final List<Object> raws = this.raws(path);
        raws.add(typed(text));
        this.node(path).raw(raws);
        this.touched();
    }

    @Override
    public void setEntry(final String path, final int index, final String text) {
        final List<Object> raws = this.raws(path);
        if (index < 0 || index >= raws.size()) {
            return;
        }
        raws.set(index, typed(text));
        this.node(path).raw(raws);
        this.touched();
    }

    @Override
    public void removeEntry(final String path, final int index) {
        final List<Object> raws = this.raws(path);
        if (index < 0 || index >= raws.size()) {
            return;
        }
        raws.remove(index);
        this.node(path).raw(raws);
        this.touched();
    }

    @Override
    public CommentedConfigurationNode candidate() {
        return this.draft;
    }

    @Override
    protected void write() throws IOException {
        try {
            this.loader.save(this.draft);
        } catch (final ConfigurateException unwritable) {
            throw new IOException(unwritable.getMessage(), unwritable);
        }
    }

    private List<Object> raws(final String path) {
        final List<Object> raws = new ArrayList<>();
        for (final CommentedConfigurationNode child : this.node(path).childrenList()) {
            raws.add(child.raw());
        }
        return raws;
    }

    private CommentedConfigurationNode node(final String path) {
        return this.draft.node((Object[]) path.split("\\."));
    }

    /**
     * Reads what the admin typed as the value it looks like, so a number stays a number in the file.
     *
     * @param text what was typed
     * @return the typed value
     */
    private static Object typed(final String text) {
        if (text == null) {
            return null;
        }
        final String trimmed = text.trim();
        if ("true".equalsIgnoreCase(trimmed) || "false".equalsIgnoreCase(trimmed)) {
            return Boolean.valueOf(trimmed);
        }
        try {
            return Integer.valueOf(trimmed);
        } catch (final NumberFormatException notAnInt) {
            try {
                return Double.valueOf(trimmed);
            } catch (final NumberFormatException notANumber) {
                return text;
            }
        }
    }
}
