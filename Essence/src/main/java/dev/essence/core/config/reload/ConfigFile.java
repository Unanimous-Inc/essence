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

import dev.essence.core.IConf;
import dev.essence.core.config.EssenceConfiguration;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * One configuration the reload command knows by name: the files it reads, the store that owns them, how to check them
 * before they are applied, and how to say what changed.
 * <p>
 * A descriptor is built in one place ({@link EssenceConfigFiles}) so that every file an operator can name is described
 * the same way, and so a reload can be validated as a whole before any store is touched.
 */
public final class ConfigFile {

    private final String id;
    private final String label;
    private final IConf owner;
    private final boolean writtenByPlugin;
    private final boolean yaml;
    private final Supplier<List<File>> sources;
    private final Supplier<EssenceConfiguration> primaryConfiguration;
    private final Supplier<Map<String, String>> snapshot;
    private final Validator validator;

    private ConfigFile(final Builder builder) {
        this.id = builder.id;
        this.label = builder.label;
        this.owner = builder.owner;
        this.writtenByPlugin = builder.writtenByPlugin;
        this.yaml = builder.yaml;
        this.sources = builder.sources;
        this.primaryConfiguration = builder.primaryConfiguration;
        this.snapshot = builder.snapshot;
        this.validator = builder.validator;
    }

    public static Builder builder(final String id, final String label, final IConf owner) {
        return new Builder(id, label, owner);
    }

    /** The name the command matches, without an extension: {@code kits}, {@code warps}, {@code config}. */
    public String getId() {
        return this.id;
    }

    /** The name the reply uses: {@code kits.yml}, {@code warps/*.yml}. */
    public String getLabel() {
        return this.label;
    }

    public IConf getOwner() {
        return this.owner;
    }

    /** Whether the plugin itself writes this file, which a reload could overwrite. Reported, never refused. */
    public boolean isWrittenByPlugin() {
        return this.writtenByPlugin;
    }

    /** Whether the sources are YAML this module can parse and judge before applying them. */
    public boolean isYaml() {
        return this.yaml;
    }

    /**
     * The files to parse, read when the reload runs rather than when the descriptor was built, because a folder can
     * have gained or lost files since then. Only files that exist are returned: a missing file is not a failure, it is
     * an empty one.
     *
     * @return the files this descriptor covers that are on disk right now
     */
    public List<File> sourceFiles() {
        final List<File> present = new ArrayList<>();
        for (final File file : this.sources.get()) {
            if (file.isFile()) {
                present.add(file);
            }
        }
        return present;
    }

    /**
     * The single configuration a parsed node can be installed into before {@link IConf#reloadConfig()} runs, or null
     * for a store that keeps one configuration per file and reloads each through its own instance.
     *
     * @return the configuration the owner reloads, or null
     */
    public EssenceConfiguration getPrimaryConfiguration() {
        return this.primaryConfiguration == null ? null : this.primaryConfiguration.get();
    }

    /**
     * @param file the parsed file
     * @param node the parsed node, or null when the file is not YAML
     * @return the reason this file must not be applied, or null when it may be
     */
    public EssenceConfiguration.ParseFailure validate(final File file, final CommentedConfigurationNode node) {
        return this.validator.validate(file, node);
    }

    /**
     * The named entries this file defines right now, as name to a comparable form of the entry's content.
     *
     * @return the entries, empty when the file has nothing this module can count
     */
    public Map<String, String> snapshot() {
        return this.snapshot == null ? Collections.emptyMap() : this.snapshot.get();
    }

    /**
     * Whether a reply about this file can say how many entries were added, removed or changed.
     * <p>
     * A store that has not read its file yet has nothing to compare against, so the first reload of one reports only
     * that it was applied: counting from an empty store said every entry had been added.
     *
     * @return true when this file has a snapshot and its store has a node to count from
     */
    public boolean isCountable() {
        final EssenceConfiguration primary = getPrimaryConfiguration();
        return this.snapshot != null && (primary == null || primary.getRootNode() != null);
    }

    /** Checks a file for the mistakes a YAML parse cannot see: an entry of the wrong shape, a number that is not one. */
    public interface Validator {
        /** Accepts every parsed file. */
        Validator NONE = (file, node) -> null;

        EssenceConfiguration.ParseFailure validate(File file, CommentedConfigurationNode node);
    }

    /** Builds a descriptor; every part is optional except the id, the label and the owner. */
    public static final class Builder {
        private final String id;
        private final String label;
        private final IConf owner;
        private boolean writtenByPlugin;
        private boolean yaml = true;
        private Supplier<List<File>> sources = Collections::emptyList;
        private Supplier<EssenceConfiguration> primaryConfiguration;
        private Supplier<Map<String, String>> snapshot;
        private Validator validator = Validator.NONE;

        private Builder(final String id, final String label, final IConf owner) {
            this.id = id;
            this.label = label;
            this.owner = owner;
        }

        public Builder writtenByPlugin(final boolean written) {
            this.writtenByPlugin = written;
            return this;
        }

        /** Marks the sources as a format this module must not parse as YAML, such as the item database. */
        public Builder notYaml() {
            this.yaml = false;
            return this;
        }

        public Builder files(final Supplier<List<File>> fileSources) {
            this.sources = fileSources;
            return this;
        }

        public Builder files(final File... fileSources) {
            final List<File> fixed = new ArrayList<>();
            Collections.addAll(fixed, fileSources);
            this.sources = () -> fixed;
            return this;
        }

        public Builder configuration(final Supplier<EssenceConfiguration> configuration) {
            this.primaryConfiguration = configuration;
            return this;
        }

        public Builder snapshot(final Supplier<Map<String, String>> entries) {
            this.snapshot = entries;
            return this;
        }

        public Builder validator(final Validator check) {
            this.validator = check;
            return this;
        }

        public ConfigFile build() {
            return new ConfigFile(this);
        }
    }
}
