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
package dev.essence.core.pvp;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The PvP store: the default PvP state and each world's override in {@code pvp.yml}.
 *
 * <p>A world's toggle is written before it is served, and a refused write restores the file's root and throws, so the
 * PvP state a listener enforces is always the one the file holds.</p>
 */
public final class Pvp implements IConf {

    public static final String FILE_NAME = "pvp.yml";

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile boolean defaultAllowed = true;
    private volatile Map<String, Boolean> worlds = Collections.emptyMap();
    private final Object writeLock = new Object();

    public Pvp(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        apply(this.config.getRootNode());
    }

    /**
     * Parses {@code pvp.yml} into a candidate without touching the settings the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, buildDefault(root), buildWorlds(root));
    }

    /**
     * Makes a candidate this store already parsed the settings the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.defaultAllowed = candidate.defaultAllowed;
        this.worlds = candidate.worlds;
        return counts;
    }

    private void apply(final CommentedConfigurationNode root) {
        this.defaultAllowed = buildDefault(root);
        this.worlds = buildWorlds(root);
    }

    private static boolean buildDefault(final CommentedConfigurationNode root) {
        return root.node("default").getBoolean(true);
    }

    private static Map<String, Boolean> buildWorlds(final CommentedConfigurationNode root) {
        final Map<String, Boolean> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("worlds");
        for (final String worldName : ConfigurateUtil.getKeys(section)) {
            parsed.put(worldName, section.node(worldName).getBoolean(true));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /** Whether PvP is on in worlds that have no override. */
    public boolean isDefaultAllowed() {
        return this.defaultAllowed;
    }

    /**
     * The live configuration tree this store serves, for the read-only config browser.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    /**
     * Whether PvP is allowed in a world: its own setting when it has one, the default otherwise.
     *
     * @param worldName the world name
     * @return true when PvP is on
     */
    public boolean isAllowed(final String worldName) {
        final Boolean own = this.worlds.get(worldName);
        return own == null ? this.defaultAllowed : own;
    }

    /**
     * Writes one world's PvP toggle to the file before serving it.
     *
     * @param worldName the world name
     * @param allowed   whether PvP is on in that world
     * @throws IllegalStateException when the file refused the write
     */
    public void setWorld(final String worldName, final boolean allowed) {
        synchronized (this.writeLock) {
            final boolean before = isAllowed(worldName);
            try {
                this.config.setProperty("worlds." + worldName, allowed);
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                try {
                    this.config.setProperty("worlds." + worldName, before);
                } catch (final IllegalStateException ignored) {
                    Essence.getWrappedLogger().warning("could not restore pvp.yml for " + worldName);
                }
                throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
            }
            this.worlds = buildWorlds(this.config.getRootNode());
        }
    }

    /**
     * What a reload candidate carries: the parsed file and the settings read from it.
     */
    public static final class Candidate {

        private final transient CommentedConfigurationNode root;
        private final transient boolean defaultAllowed;
        private final transient Map<String, Boolean> worlds;

        Candidate(final CommentedConfigurationNode root, final boolean defaultAllowed,
                  final Map<String, Boolean> worlds) {
            this.root = root;
            this.defaultAllowed = defaultAllowed;
            this.worlds = worlds;
        }
    }
}
