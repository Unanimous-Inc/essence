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

import dev.essence.core.Essence;
import dev.essence.core.config.EssenceConfiguration;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * Reloads configuration files only from bytes that have already been read successfully.
 * <p>
 * The batch is judged before it is applied: every requested file is parsed and checked first, and one file that does
 * not parse refuses the whole batch, so a typo in one file cannot leave the other stores half reloaded and cannot
 * reach the destructive path that runs a store on defaults. Only when every file passes are the nodes installed and
 * the stores' own {@code reloadConfig()} run.
 */
public final class ConfigReloader {

    private final List<ConfigFile> files;

    public ConfigReloader(final List<ConfigFile> files) {
        this.files = Collections.unmodifiableList(new ArrayList<>(files));
    }

    /** The descriptors in the order a full reload applies them. */
    public List<ConfigFile> getFiles() {
        return this.files;
    }

    /**
     * Finds a descriptor by the name an operator typed: {@code kits}, {@code kits.yml}, {@code config}, or the folder
     * form {@code warps} for {@code warps/*.yml}.
     *
     * @param name the name to look for, in any case
     * @return the matching descriptor, or null when there is none
     */
    public ConfigFile find(final String name) {
        if (name == null) {
            return null;
        }
        final String wanted = name.trim().toLowerCase(Locale.ENGLISH);
        for (final ConfigFile file : this.files) {
            if (file.getId().toLowerCase(Locale.ENGLISH).equals(wanted)
                    || file.getLabel().toLowerCase(Locale.ENGLISH).equals(wanted)) {
                return file;
            }
        }
        return null;
    }

    /** The names the command accepts, for a reply that refuses an unknown one. */
    public List<String> getIds() {
        final List<String> ids = new ArrayList<>();
        for (final ConfigFile file : this.files) {
            ids.add(file.getId());
        }
        return ids;
    }

    /**
     * Reloads the named files, or every file when {@code requested} is null or empty, and applies none of them when one
     * does not pass.
     *
     * @param requested the file ids to reload, or null for all of them
     * @return what was applied, or why nothing was
     */
    public ConfigReloadReport reload(final Collection<String> requested) {
        return reload(requested, true);
    }

    /**
     * Reloads the named files, or every file when {@code requested} is null or empty.
     *
     * @param requested the file ids to reload, or null for all of them
     * @param stopAtFirstFailure whether one file that does not pass refuses the whole batch, which is what the command
     *                           promises; the boot-time reload passes false so one broken file does not leave the
     *                           stores that load in this pass - the geoip database among them - unloaded
     * @return what was applied, and why anything was left out
     */
    public ConfigReloadReport reload(final Collection<String> requested, final boolean stopAtFirstFailure) {
        final List<ConfigFile> selected = new ArrayList<>();
        if (requested == null || requested.isEmpty()) {
            selected.addAll(this.files);
        } else {
            for (final String name : requested) {
                final ConfigFile found = find(name);
                if (found == null) {
                    return ConfigReloadReport.unknown(name, getIds());
                }
                if (!selected.contains(found)) {
                    selected.add(found);
                }
            }
        }

        // A write this plugin has queued holds bytes the file does not have yet: judging the file before that write
        // lands would refuse a reload on the strength of a half-saved file, or accept a node it is about to replace.
        EssenceConfiguration.flushPendingWrites();

        final Map<String, CommentedConfigurationNode> parsed = new HashMap<>();
        final Map<ConfigFile, EssenceConfiguration.ParseFailure> refused = new HashMap<>();
        for (final ConfigFile file : selected) {
            final EssenceConfiguration.ParseFailure rejection = this.validate(file, parsed);
            if (rejection == null) {
                continue;
            }
            if (stopAtFirstFailure) {
                return ConfigReloadReport.aborted(file.getLabel(), rejection);
            }
            refused.put(file, rejection);
        }

        final boolean explicitlyRequested = requested != null && !requested.isEmpty();
        final List<ConfigReloadReport.FileReport> reports = new ArrayList<>();
        for (final ConfigFile file : selected) {
            final EssenceConfiguration.ParseFailure rejection = refused.get(file);
            if (rejection != null) {
                reports.add(ConfigReloadReport.FileReport.refused(file.getLabel(), rejection));
                continue;
            }
            final EssenceConfiguration primary = file.getPrimaryConfiguration();
            if (primary != null && !primary.getFile().isFile()) {
                // A store whose file was never written has nothing to re-read. Naming it on every full reload would be
                // noise on a fresh server, where a jail or boss bar file only appears once something is saved.
                if (explicitlyRequested) {
                    reports.add(ConfigReloadReport.FileReport.skipped(file.getLabel()));
                }
                continue;
            }
            final boolean countable = file.isCountable();
            final Map<String, String> before = countable ? file.snapshot() : Collections.emptyMap();
            try {
                if (primary != null) {
                    final CommentedConfigurationNode node = parsed.get(primary.getFile().getAbsolutePath());
                    if (node != null) {
                        primary.replaceNode(node);
                    }
                }
                file.getOwner().reloadConfig();
            } catch (final RuntimeException failure) {
                // The store is now half-applied from its own point of view, so a command's batch stops here: the reply
                // names this file and the files before it stay as the only ones reloaded. A boot-time pass keeps going,
                // because the stores after this one have not been loaded at all yet.
                Essence.getWrappedLogger().log(Level.SEVERE, "Could not apply " + file.getLabel(), failure);
                reports.add(ConfigReloadReport.FileReport.failed(file.getLabel(), failure));
                if (stopAtFirstFailure) {
                    break;
                }
                continue;
            }
            reports.add(ConfigReloadReport.FileReport.applied(file.getLabel(), before,
                    countable ? file.snapshot() : Collections.emptyMap(), countable));
        }
        return ConfigReloadReport.completed(reports);
    }

    /**
     * Parses and checks every file one descriptor covers, filling {@code parsed} with the nodes a store may install.
     *
     * @param file the descriptor to check
     * @param parsed the nodes parsed so far, keyed by absolute path
     * @return the reason this descriptor must not be applied, or null when it may be
     */
    private EssenceConfiguration.ParseFailure validate(
            final ConfigFile file, final Map<String, CommentedConfigurationNode> parsed) {
        for (final File source : file.sourceFiles()) {
            if (file.isYaml()) {
                final EssenceConfiguration.ParseResult result = EssenceConfiguration.parse(source);
                if (!result.isSuccess()) {
                    return result.getFailure();
                }
                parsed.put(source.getAbsolutePath(), result.getNode());
            }
            final EssenceConfiguration.ParseFailure rejection = file.validate(source, parsed.get(source.getAbsolutePath()));
            if (rejection != null) {
                return rejection;
            }
        }
        return null;
    }
}
