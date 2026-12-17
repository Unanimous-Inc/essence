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
package dev.essence.core;

import dev.essence.api.v2.services.WorldEntry;
import dev.essence.api.v2.services.WorldSettings;
import dev.essence.api.v2.services.WorldSpawn;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.reload.ChangeCounts;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.loader.HeaderMode;
import org.spongepowered.configurate.loader.ParsingException;
import org.spongepowered.configurate.serialize.SerializationException;
import org.spongepowered.configurate.yaml.NodeStyle;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;

/**
 * Reads {@code plugins/Essence/worlds.yml}: the worlds an operator has recorded something about, and the world this
 * server calls its spawn world.
 *
 * <p>Worlds stay the server's. Nothing here creates, loads or unloads one, and a world the server has loaded but the
 * file does not list is a world nothing changes about. What the file adds is the one thing Essence previously could not
 * be told - which world this server calls its spawn world - plus per-world settings that later releases apply.</p>
 *
 * <p>The file is optional and stays untouched by this class unless it is absent and {@link #seed(File, String)} writes
 * it. A missing file, a file that does not parse and a file whose values cannot be used all leave the plugin on the
 * same state a server without the file has - no default world, no per-world settings - and each says so in exactly one
 * log line naming the file and the reason. In particular a file that does not parse is never renamed, rewritten or
 * backed up: the bytes an operator has to fix are the bytes they will find.</p>
 */
public class Worlds implements IConf, dev.essence.api.v2.services.IWorlds {
    /** The file this store reads, inside the plugin's data folder. */
    public static final String FILE_NAME = "worlds.yml";

    /** What the file writes for a setting it does not change, so nothing is implied by leaving a key out. */
    private static final String UNCHANGED = "UNCHANGED";
    private static final String DEFAULT_WORLD = "default-world";
    private static final String WORLDS = "worlds";
    private static final String SETTINGS = "settings";
    private static final String SPAWN = "spawn";

    private final File file;
    private final YamlConfigurationLoader loader;
    private Map<String, WorldEntry> entries = Collections.emptyMap();
    private String defaultWorldName;
    /** The last problem reported, so a reload of the same broken state does not repeat the line on every reload. */
    private String reportedProblem;

    public Worlds(final File dataFolder) {
        this.file = new File(dataFolder, FILE_NAME);
        this.loader = YamlConfigurationLoader.builder().file(this.file).build();
        this.reloadConfig();
    }

    @Override
    public synchronized void reloadConfig() {
        final Candidate candidate;
        try {
            candidate = this.readCandidate();
        } catch (final ConfigCandidateException refused) {
            // The record stays where it was, which at boot is empty: a file that cannot be read must leave the server
            // starting exactly where it started before the file existed, rather than half-applying it.
            this.report(Level.SEVERE, "Essence left the file untouched and manages no world from it: "
                    + refused.getMessage());
            return;
        }
        this.applyCandidate(candidate);
        if (candidate.absent) {
            this.report(Level.INFO, this.file + " is not present, so essence manages no world: there is no default "
                    + "world and no per-world setting. Create the file to add them.");
            return;
        }
        this.reportedProblem = null;
    }

    @Override
    public synchronized Map<String, WorldEntry> getEntries() {
        return this.entries;
    }

    @Override
    public synchronized WorldEntry getEntry(final String worldName) {
        return worldName == null ? null : this.entries.get(worldName);
    }

    @Override
    public synchronized String getDefaultWorldName() {
        return this.defaultWorldName;
    }

    /**
     * Parses the file into a candidate without touching what the plugin is running on.
     *
     * @return the entries and the default world the file names, or an empty candidate when the file is absent
     * @throws ConfigCandidateException when the file does not parse or holds a value Essence cannot use
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        if (!this.file.isFile()) {
            return new Candidate(Collections.<String, WorldEntry>emptyMap(), null, true);
        }
        final CommentedConfigurationNode root;
        try {
            root = this.loader.load();
        } catch (final ParsingException refused) {
            throw new ConfigCandidateException(ConfigProblem.parseFailure(this.file, refused));
        } catch (final ConfigurateException | RuntimeException other) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, null, "a worlds.yml that parses",
                    String.valueOf(other.getMessage())));
        }

        final Map<String, WorldEntry> parsed = new LinkedHashMap<>();
        for (final Map.Entry<String, CommentedConfigurationNode> entry
                : ConfigurateUtil.getMap(root.node(WORLDS)).entrySet()) {
            parsed.put(entry.getKey(), this.readEntry(entry.getKey(), entry.getValue()));
        }
        final String fromFile = this.text(root, DEFAULT_WORLD);
        return new Candidate(parsed, fromFile == null || fromFile.isEmpty() ? null : fromFile, false);
    }

    /**
     * Makes a validated candidate the record this store answers with.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many entries the candidate added, changed and removed, the default world counting as one entry
     */
    public synchronized ChangeCounts applyCandidate(final Candidate candidate) {
        int added = 0;
        int changed = 0;
        for (final Map.Entry<String, WorldEntry> entry : candidate.entries.entrySet()) {
            final WorldEntry running = this.entries.get(entry.getKey());
            if (running == null) {
                added++;
            } else if (!same(running, entry.getValue())) {
                changed++;
            }
        }
        int removed = 0;
        for (final String running : this.entries.keySet()) {
            if (!candidate.entries.containsKey(running)) {
                removed++;
            }
        }
        if (!Objects.equals(this.defaultWorldName, candidate.defaultWorldName)) {
            changed++;
        }
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(candidate.entries));
        this.defaultWorldName = candidate.defaultWorldName;
        return ChangeCounts.of(added, changed, removed);
    }

    /**
     * Writes the file an upgrade starts with: the default world this server already spawns in, and no entry for any
     * world, so every world stays exactly as the server has it.
     *
     * @param file the file to write, which must not exist yet
     * @param defaultWorldName the world to record as the default, or null to record none
     * @throws IOException when the file cannot be written
     */
    public static void seed(final File file, final String defaultWorldName) throws IOException {
        final YamlConfigurationLoader writer = YamlConfigurationLoader.builder()
                .file(file)
                .indent(2)
                .nodeStyle(NodeStyle.BLOCK)
                .headerMode(HeaderMode.PRESET)
                .defaultOptions(options -> options.header(HEADER))
                .build();
        final CommentedConfigurationNode node = writer.createNode();
        if (defaultWorldName != null && !defaultWorldName.isEmpty()) {
            node.node(DEFAULT_WORLD).set(defaultWorldName);
        }
        writer.save(node);
    }

    /**
     * Reports one state of the file, at most once while it is unchanged.
     *
     * @param level the level to log at
     * @param message what to say, naming the file and the reason
     */
    private void report(final Level level, final String message) {
        if (message.equals(this.reportedProblem)) {
            return;
        }
        this.reportedProblem = message;
        Essence.getWrappedLogger().log(level, message);
    }

    private WorldEntry readEntry(final String name, final CommentedConfigurationNode node)
            throws ConfigCandidateException {
        final String key = WORLDS + '.' + name;
        final String typeText = this.text(node, "type");
        World.Environment type = World.Environment.NORMAL;
        if (typeText != null && !typeText.isEmpty()) {
            type = this.readEnum(typeText, key + ".type", World.Environment.class, false);
        }
        final String generator = this.text(node, "generator");
        final Long seed = this.number(node, "seed", key, Long.class, "a whole number");
        final Boolean keepSpawnLoaded = this.flag(node, "keep-spawn-loaded", key);
        return new WorldEntry(name, type, generator == null || generator.isEmpty() ? null : generator, seed,
                keepSpawnLoaded != null && keepSpawnLoaded, this.readSettings(node.node(SETTINGS), key));
    }

    private WorldSettings readSettings(final CommentedConfigurationNode node, final String key)
            throws ConfigCandidateException {
        final GameMode gamemode = this.readEnum(this.text(node, "gamemode"), key + ".gamemode", GameMode.class, true);
        final Difficulty difficulty = this.readEnum(this.text(node, "difficulty"), key + ".difficulty",
                Difficulty.class, true);
        final Boolean pvp = this.flag(node, "pvp", key);
        final Integer viewDistance = this.number(node, "view-distance", key, Integer.class, "a whole number");
        return new WorldSettings(gamemode, difficulty, pvp, viewDistance == null ? -1 : viewDistance,
                this.readSpawn(node.node(SPAWN), key));
    }

    private WorldSpawn readSpawn(final CommentedConfigurationNode node, final String key)
            throws ConfigCandidateException {
        if (node.virtual()) {
            return null;
        }
        final Double x = this.number(node, "x", key + ".spawn", Double.class, "a number");
        final Double y = this.number(node, "y", key + ".spawn", Double.class, "a number");
        final Double z = this.number(node, "z", key + ".spawn", Double.class, "a number");
        if (x == null || y == null || z == null) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, key + ".spawn", "x, y and z",
                    "one of x, y and z is missing"));
        }
        final Double yaw = this.number(node, "yaw", key + ".spawn", Double.class, "a number");
        final Double pitch = this.number(node, "pitch", key + ".spawn", Double.class, "a number");
        return new WorldSpawn(x, y, z, yaw == null ? 0.0D : yaw, pitch == null ? 0.0D : pitch);
    }

    /**
     * Reads a value as one of a fixed set of names.
     *
     * @param value what the file holds, or null when it holds nothing
     * @param key the key being read, for the refusal
     * @param type the set of names
     * @param allowsUnchanged whether the file may write {@code UNCHANGED} to keep the server's own value
     * @param <E> the set of names
     * @return the value, or null when the file does not name one
     * @throws ConfigCandidateException when the value is not one of the names
     */
    private <E extends Enum<E>> E readEnum(final String value, final String key, final Class<E> type,
                                           final boolean allowsUnchanged) throws ConfigCandidateException {
        if (value == null || value.isEmpty() || (allowsUnchanged && UNCHANGED.equalsIgnoreCase(value.trim()))) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException unknown) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, key, names(type, allowsUnchanged), value));
        }
    }

    private static String names(final Class<? extends Enum<?>> type, final boolean withUnchanged) {
        final StringBuilder names = new StringBuilder();
        for (final Enum<?> constant : type.getEnumConstants()) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(constant.name());
        }
        return withUnchanged ? names + " or " + UNCHANGED : names.toString();
    }

    private String text(final CommentedConfigurationNode node, final String key) {
        return node.node(key).getString();
    }

    private Boolean flag(final CommentedConfigurationNode node, final String key, final String parent)
            throws ConfigCandidateException {
        final String value = this.text(node, key);
        if (value == null || value.isEmpty() || UNCHANGED.equalsIgnoreCase(value.trim())) {
            return null;
        }
        if ("true".equalsIgnoreCase(value.trim())) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(value.trim())) {
            return Boolean.FALSE;
        }
        throw new ConfigCandidateException(ConfigProblem.of(this.file, parent + '.' + key,
                "true, false or " + UNCHANGED, value));
    }

    private <N extends Number> N number(final CommentedConfigurationNode node, final String key, final String parent,
                                        final Class<N> type, final String expected) throws ConfigCandidateException {
        final CommentedConfigurationNode value = node.node(key);
        if (value.virtual()) {
            return null;
        }
        final String written = value.getString();
        if (written != null && UNCHANGED.equalsIgnoreCase(written.trim())) {
            return null;
        }
        try {
            return value.get(type);
        } catch (final SerializationException notANumber) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, parent + '.' + key, expected,
                    String.valueOf(value.raw())));
        }
    }

    private static boolean same(final WorldEntry left, final WorldEntry right) {
        return left.name().equals(right.name()) && left.type() == right.type()
                && Objects.equals(left.generator(), right.generator()) && Objects.equals(left.seed(), right.seed())
                && left.keepSpawnLoaded() == right.keepSpawnLoaded() && same(left.settings(), right.settings());
    }

    private static boolean same(final WorldSettings left, final WorldSettings right) {
        if (left.gamemode() != right.gamemode() || left.difficulty() != right.difficulty()
                || !Objects.equals(left.pvp(), right.pvp()) || left.viewDistance() != right.viewDistance()) {
            return false;
        }
        if (left.spawn() == null || right.spawn() == null) {
            return left.spawn() == right.spawn();
        }
        return left.spawn().x() == right.spawn().x() && left.spawn().y() == right.spawn().y()
                && left.spawn().z() == right.spawn().z() && left.spawn().yaw() == right.spawn().yaw()
                && left.spawn().pitch() == right.spawn().pitch();
    }

    /**
     * One parse of {@code worlds.yml}: what it lists, and whether it was there at all.
     */
    public static final class Candidate {
        private final Map<String, WorldEntry> entries;
        private final String defaultWorldName;
        private final boolean absent;

        Candidate(final Map<String, WorldEntry> entries, final String defaultWorldName, final boolean absent) {
            this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
            this.defaultWorldName = defaultWorldName;
            this.absent = absent;
        }

        /**
         * The worlds the file lists.
         *
         * @return the entries, keyed by world name
         */
        public Map<String, WorldEntry> entries() {
            return this.entries;
        }

        /**
         * The world the file names as this server's default.
         *
         * @return the world name, or null when it names none
         */
        public String defaultWorldName() {
            return this.defaultWorldName;
        }

        /**
         * Whether the file was absent, which is not a problem: it is the state of every server that never asked for
         * anything world-specific.
         *
         * @return true when there was no file to read
         */
        public boolean absent() {
            return this.absent;
        }
    }

    private static final String HEADER = String.join("\n",
            "Worlds managed by Essence.",
            "",
            "Every entry is keyed by the world's name. A world that is not listed is a world nothing here changes,",
            "and a world the server has loaded is not required to be listed.",
            "",
            "worlds:",
            "  world_nether:",
            "    type: NETHER              # NORMAL, NETHER or THE_END",
            "    generator: \"\"             # a generator name, or empty for the server's own",
            "    seed: 0                   # only read when the world is created",
            "    keep-spawn-loaded: false",
            "    settings:",
            "      gamemode: UNCHANGED     # SURVIVAL, CREATIVE, ADVENTURE, SPECTATOR or UNCHANGED",
            "      difficulty: UNCHANGED   # PEACEFUL, EASY, NORMAL, HARD or UNCHANGED",
            "      pvp: UNCHANGED          # true, false or UNCHANGED",
            "      view-distance: UNCHANGED # 2 to 32, or UNCHANGED",
            "      spawn:                  # leave the key out to keep the world's own spawn point",
            "        x: 0.0",
            "        y: 64.0",
            "        z: 0.0",
            "        yaw: 0.0",
            "        pitch: 0.0",
            "",
            "UNCHANGED is the default for every setting: Essence applies only what is named here, so a server that",
            "never edits this file keeps the difficulty, view distance and pvp flag its operator set.",
            "",
            "default-world names the world Essence treats as this server's spawn world. Leave it out and spawn",
            "resolution stays exactly the server's own: the spawn warp, then the first normal world.");
}
