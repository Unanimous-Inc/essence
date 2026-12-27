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
package dev.essence.core.itemfactory;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.items.ItemStackSerializer;
import dev.essence.core.utils.MaterialUtil;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Named item templates from {@code items.yml}, published as one immutable snapshot.
 *
 * <p>Every write goes through {@link #writeTemplate} or {@link #delete}: the file is written before the snapshot
 * changes, and a refused write restores the previous templates section so nothing is served that the file does not
 * hold.</p>
 */
public final class ItemFactory implements IConf {

    public static final String FILE_NAME = "items.yml";
    public static final String PERMISSION_PREFIX = "essence.itemfactory.template.";
    public static final int DEFAULT_MAX_TEMPLATES = 100;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, ItemTemplate> snapshot = Collections.emptyMap();
    private final Object writeLock = new Object();

    /**
     * Loads templates from {@code items.yml} in the plugin data folder, creating the shipped file on first run.
     *
     * @param ess the plugin
     */
    public ItemFactory(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/items.yml");
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code items.yml} into a candidate without touching the templates the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the templates the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        return counts;
    }

    private static Map<String, ItemTemplate> build(final CommentedConfigurationNode root) {
        final Map<String, ItemTemplate> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("templates");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = section.node(key);
            final String yaml = node.node("item").getString();
            if (yaml == null || yaml.trim().isEmpty()) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": template '" + id + "' has no item and is ignored");
                continue;
            }
            try {
                final org.bukkit.inventory.ItemStack item = ItemStackSerializer.fromYaml(yaml);
                if (item == null || MaterialUtil.isAir(item.getType())) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": template '" + id + "' has no item and is ignored");
                    continue;
                }
                final String permission = node.node("permission").getString(PERMISSION_PREFIX + id);
                parsed.put(id, new ItemTemplate(id, item,
                        permission == null || permission.isEmpty() ? PERMISSION_PREFIX + id : permission));
            } catch (final IllegalArgumentException refused) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": template '" + id + "' could not be read: "
                        + refused.getMessage());
            }
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * Every template, keyed by id, in file order.
     *
     * @return the templates
     */
    public Map<String, ItemTemplate> all() {
        return this.snapshot;
    }

    /**
     * The template under an id, or null when there is none.
     *
     * @param id the template id, in any case
     * @return the template, or null
     */
    public ItemTemplate get(final String id) {
        return id == null ? null : this.snapshot.get(id.toLowerCase(Locale.ENGLISH));
    }

    /**
     * The most templates {@code items.yml} may hold.
     *
     * @return the {@code item-factory.max-templates} setting, at least one
     */
    public int maxTemplates() {
        return Math.max(1, ((Settings) this.ess.getSettings()).getConfig()
                .getInt("item-factory.max-templates", DEFAULT_MAX_TEMPLATES));
    }

    /**
     * Adds a new template and writes it before serving it.
     *
     * @param id the template id
     * @param item the item to store
     * @return the created template
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public ItemTemplate create(final String id, final org.bukkit.inventory.ItemStack item) {
        final String key = id.toLowerCase(Locale.ENGLISH);
        final String permission = PERMISSION_PREFIX + key;
        final ItemTemplate template = new ItemTemplate(key, item, permission);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode templates = this.config.getRootNode().node("templates");
            final CommentedConfigurationNode backup = templates.isVirtual() ? null : templates.copy();
            this.config.setProperty("templates." + key + ".item", ItemStackSerializer.toYaml(item));
            this.config.setProperty("templates." + key + ".permission", permission);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                restore(templates, backup);
                throw new IllegalStateException(FILE_NAME + " refused the write of " + key + ": "
                        + refused.getMessage(), refused);
            }
            final Map<String, ItemTemplate> next = new LinkedHashMap<>(this.snapshot);
            next.put(key, template);
            this.snapshot = Collections.unmodifiableMap(next);
            return template;
        }
    }

    /**
     * Replaces an existing template's item and writes it before serving it.
     *
     * @param id the template id
     * @param item the new item
     * @return the updated template, or null when the template does not exist
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public ItemTemplate replace(final String id, final org.bukkit.inventory.ItemStack item) {
        final String key = id.toLowerCase(Locale.ENGLISH);
        final ItemTemplate existing = this.snapshot.get(key);
        if (existing == null) {
            return null;
        }
        final ItemTemplate updated = new ItemTemplate(key, item, existing.permission());
        synchronized (this.writeLock) {
            final CommentedConfigurationNode templates = this.config.getRootNode().node("templates");
            final CommentedConfigurationNode backup = templates.isVirtual() ? null : templates.copy();
            this.config.setProperty("templates." + key + ".item", ItemStackSerializer.toYaml(item));
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                restore(templates, backup);
                throw new IllegalStateException(FILE_NAME + " refused the write of " + key + ": "
                        + refused.getMessage(), refused);
            }
            final Map<String, ItemTemplate> next = new LinkedHashMap<>(this.snapshot);
            next.put(key, updated);
            this.snapshot = Collections.unmodifiableMap(next);
            return updated;
        }
    }

    /**
     * Removes a template and writes the removal before serving it.
     *
     * @param id the template id
     * @return true when a template was removed
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public boolean delete(final String id) {
        final String key = id.toLowerCase(Locale.ENGLISH);
        if (!this.snapshot.containsKey(key)) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode templates = this.config.getRootNode().node("templates");
            final CommentedConfigurationNode backup = templates.copy();
            templates.node(key).raw(null);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                restore(templates, backup);
                throw new IllegalStateException(FILE_NAME + " refused the write of " + key + ": "
                        + refused.getMessage(), refused);
            }
            final Map<String, ItemTemplate> next = new LinkedHashMap<>(this.snapshot);
            next.remove(key);
            this.snapshot = Collections.unmodifiableMap(next);
            return true;
        }
    }

    private static void restore(final CommentedConfigurationNode templates, final CommentedConfigurationNode backup) {
        if (backup == null) {
            templates.raw(null);
        } else {
            templates.from(backup);
        }
    }

    /** A parsed {@code items.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Map<String, ItemTemplate> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, ItemTemplate> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
