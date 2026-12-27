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
package dev.essence.core.enchants;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The enchantment store: definitions from {@code enchants.yml} published as one immutable snapshot.
 *
 * <p>{@link #setChance} is the one write path: it writes the new chance before the snapshot changes and restores the
 * enchantments section on a refused write, so a changed chance is never served without reaching the file.</p>
 */
public final class Enchants implements IConf {

    public static final String FILE_NAME = "enchants.yml";
    public static final int DEFAULT_MAX_LEVEL_CAP = 10;
    public static final double DEFAULT_CHANCE = 10.0D;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The definitions being served. A reload builds a whole new map and publishes it with one assignment. */
    private volatile Map<String, CustomEnchantment> snapshot = Collections.emptyMap();
    /** Serialises the copy-on-write updates so two chance edits made at once cannot lose one another. */
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code enchants.yml} in the plugin data folder, creating the shipped template on first
     * run.
     *
     * @param ess the plugin
     */
    public Enchants(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/enchants.yml");
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code enchants.yml} into a candidate without touching the definitions the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the definitions the plugin serves, with one assignment.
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

    private static Map<String, CustomEnchantment> build(final CommentedConfigurationNode root) {
        final Map<String, CustomEnchantment> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("enchants");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = section.node(key);
            final String configuredName = node.node("display-name").getString("");
            final String displayName = configuredName == null || configuredName.isEmpty() ? id : configuredName;
            final EnchantTrigger trigger = EnchantTrigger.parse(node.node("trigger").getString(""));
            if (trigger == null) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": enchantment '" + id + "' names an unknown trigger '"
                        + node.node("trigger").getString("") + "' (use hit, block-break or bow-shot); it is ignored");
                continue;
            }
            final double rawChance = node.node("chance").getDouble(DEFAULT_CHANCE);
            final double chance = Math.max(0D, Math.min(100D, rawChance));
            final int maxLevel = Math.max(1, node.node("max-level").getInt(1));
            final int minLevel = Math.max(1, Math.min(maxLevel, node.node("min-level").getInt(1)));
            final List<EnchantEffect> effects = new ArrayList<>();
            for (final CommentedConfigurationNode effectNode : node.node("effects").childrenList()) {
                final EnchantEffect.Type type = EnchantEffect.Type.parse(effectNode.node("type").getString(""));
                if (type == null) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": enchantment '" + id + "' has an effect with an"
                            + " unknown type '" + effectNode.node("type").getString("") + "'; that effect is skipped");
                    continue;
                }
                final double amount = effectNode.node("amount").getDouble(1D);
                if (amount <= 0D) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": enchantment '" + id + "' has a " + type
                            + " effect with an amount of " + amount + "; that effect is skipped");
                    continue;
                }
                effects.add(new EnchantEffect(type, amount));
            }
            if (effects.isEmpty()) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": enchantment '" + id + "' has no usable effects and"
                        + " is ignored");
                continue;
            }
            parsed.put(id, new CustomEnchantment(id, displayName, trigger, chance, minLevel, maxLevel, effects));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * Every enchantment definition, keyed by id, in file order.
     *
     * @return the enchantments
     */
    public Map<String, CustomEnchantment> all() {
        return this.snapshot;
    }

    /**
     * The enchantment under an id, or null when there is none.
     *
     * @param id the enchantment id, in any case
     * @return the definition, or null
     */
    public CustomEnchantment get(final String id) {
        if (id == null) {
            return null;
        }
        return this.snapshot.get(id.toLowerCase(Locale.ENGLISH));
    }

    /**
     * Changes one enchantment's trigger chance and writes it to {@code enchants.yml}.
     *
     * @param id      the enchantment id
     * @param percent the new chance, clamped to 0..100
     * @return the updated definition, or null when the enchantment does not exist
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public CustomEnchantment setChance(final String id, final double percent) {
        final String key = id == null ? null : id.toLowerCase(Locale.ENGLISH);
        final CustomEnchantment existing = key == null ? null : this.snapshot.get(key);
        if (existing == null) {
            return null;
        }
        final double clamped = Math.max(0D, Math.min(100D, percent));
        synchronized (this.writeLock) {
            final CommentedConfigurationNode section = this.config.getSection("enchants");
            final CommentedConfigurationNode stored = section == null ? null : section.copy();
            this.config.setProperty("enchants." + key + ".chance", clamped);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                final CommentedConfigurationNode changed = this.config.getSection("enchants");
                if (changed != null && stored != null) {
                    changed.from(stored);
                }
                throw new IllegalStateException(FILE_NAME + " refused the write of " + key + "'s chance: "
                        + refused.getMessage(), refused);
            }
            final CustomEnchantment updated = existing.withChance(clamped);
            final Map<String, CustomEnchantment> next = new LinkedHashMap<>(this.snapshot);
            next.put(key, updated);
            this.snapshot = Collections.unmodifiableMap(next);
            return updated;
        }
    }

    /**
     * The highest level the commands may stamp on an item, on top of an enchantment's own maximum.
     *
     * @return the {@code enchants.max-level-cap} setting, at least one
     */
    public int maxLevelCap() {
        return Math.max(1, ((Settings) this.ess.getSettings()).getConfig()
                .getInt("enchants.max-level-cap", DEFAULT_MAX_LEVEL_CAP));
    }

    /** A parsed {@code enchants.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Map<String, CustomEnchantment> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, CustomEnchantment> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
