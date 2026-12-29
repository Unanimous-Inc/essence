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
import org.bukkit.Location;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;

/**
 * Reads {@code plugins/Essence/worlds.yml}: the worlds an operator has recorded something about, and the world this
 * server calls its spawn world.
 *
 * <p>Worlds stay the server's. Nothing here creates, loads or unloads one, and a world the server has loaded but the
 * file does not list is a world nothing changes about. What the file adds is the one thing Essence previously could not
 * be told - which world this server calls its spawn world - plus the settings a world is held to, applied by
 * {@link #apply(World)} on load and after an edit. The gamemode is the one setting that is player state rather than
 * world state: it is enforced on the players entering the world, and only while the entry's {@code enforce-gamemode}
 * switch is on.</p>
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
    private static final String GAMEMODE = "gamemode";
    private static final String GAMEMODE_ENFORCED = "enforce-gamemode";
    private static final String SPAWN = "spawn";
    private static final int MIN_VIEW_DISTANCE = 2;
    private static final int MAX_VIEW_DISTANCE = 32;

    private final File file;
    private final YamlConfigurationLoader loader;
    private Map<String, WorldEntry> entries = Collections.emptyMap();
    /** The settings values the file holds but Essence cannot use, keyed by the world they belong to. */
    private Map<String, List<ConfigProblem>> skipped = Collections.emptyMap();
    /** The skipped values already reported, so one broken file costs one line per setting rather than one per load. */
    private final Set<String> reportedSkips = new HashSet<>();
    private String defaultWorldName;
    /** The parsed tree of the file the store last applied, served to the config browser so its keys are live. */
    private CommentedConfigurationNode liveTree;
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

    /**
     * The parsed tree of the file this store last applied, so a menu can show the keys it is serving.
     *
     * @return the root node, or null when the file is absent or was refused
     */
    public synchronized CommentedConfigurationNode getTree() {
        return this.liveTree;
    }

    @Override
    /**
     * The worlds the file lists.
     *
     * @return the entries keyed by world name
     */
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
            return new Candidate(Collections.<String, WorldEntry>emptyMap(), null, true,
                    Collections.<String, List<ConfigProblem>>emptyMap(), null);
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

        return this.parse(root);
    }

    /**
     * Reads a parsed tree into a candidate, which is the one place a value from the file is checked.
     *
     * @param root the tree to read
     * @return the entries and the default world the tree names
     * @throws ConfigCandidateException when the tree holds a value Essence cannot use
     */
    private Candidate parse(final CommentedConfigurationNode root) throws ConfigCandidateException {
        final Map<String, WorldEntry> parsed = new LinkedHashMap<>();
        final Map<String, List<ConfigProblem>> skippedValues = new LinkedHashMap<>();
        for (final Map.Entry<String, CommentedConfigurationNode> entry
                : ConfigurateUtil.getMap(root.node(WORLDS)).entrySet()) {
            final List<ConfigProblem> problems = new ArrayList<>();
            parsed.put(entry.getKey(), this.readEntry(entry.getKey(), entry.getValue(), problems));
            if (!problems.isEmpty()) {
                skippedValues.put(entry.getKey(), problems);
            }
        }
        final String fromFile = this.text(root, DEFAULT_WORLD);
        return new Candidate(parsed, fromFile == null || fromFile.isEmpty() ? null : fromFile, false, skippedValues,
                root);
    }

    /**
     * Applies the settings this file names for a world to the world that is loaded.
     *
     * <p>This is the only place a per-world setting is written to a live world, so the value a reload applies and the
     * value {@code /world settings} applies cannot drift apart. Only what the file names is touched: a world that is
     * not listed, or lists no difficulty, keeps the difficulty its operator set, which is the promise this file makes
     * to a server that never opened it.</p>
     *
     * @param world the loaded world to apply to
     * @return whether anything was changed
     */
    @SuppressWarnings("deprecation")
    public boolean apply(final World world) {
        if (world == null) {
            return false;
        }
        final WorldEntry entry = this.getEntry(world.getName());
        if (entry == null) {
            return false;
        }
        this.reportSkipped(world.getName());
        final WorldSettings settings = entry.settings();
        boolean changed = false;
        if (settings.difficulty() != null && world.getDifficulty() != settings.difficulty()) {
            try {
                world.setDifficulty(settings.difficulty());
                changed = true;
            } catch (final IllegalArgumentException | IllegalStateException refused) {
                this.reportRefused(world.getName(), "difficulty", settings.difficulty().name(), refused);
            }
        }
        if (settings.pvp() != null && world.getPVP() != settings.pvp()) {
            try {
                world.setPVP(settings.pvp());
                changed = true;
            } catch (final IllegalArgumentException | IllegalStateException refused) {
                this.reportRefused(world.getName(), "pvp", String.valueOf(settings.pvp()), refused);
            }
        }
        if (settings.viewDistance() >= 0 && world.getViewDistance() != settings.viewDistance()) {
            try {
                world.setViewDistance(settings.viewDistance());
                changed = true;
            } catch (final IllegalArgumentException | IllegalStateException refused) {
                this.reportRefused(world.getName(), "view-distance", String.valueOf(settings.viewDistance()), refused);
            }
        }
        if (settings.spawn() != null && !matches(settings.spawn(), world.getSpawnLocation())) {
            try {
                world.setSpawnLocation(settings.spawn().toLocation(world));
                changed = true;
            } catch (final IllegalArgumentException | IllegalStateException refused) {
                this.reportRefused(world.getName(), "spawn", settings.spawn().toString(), refused);
            }
        }
        final Boolean keepSpawnLoaded = entry.keepSpawnLoadedSetting();
        if (keepSpawnLoaded != null && world.getKeepSpawnInMemory() != keepSpawnLoaded) {
            try {
                world.setKeepSpawnInMemory(keepSpawnLoaded);
                changed = true;
            } catch (final IllegalArgumentException | IllegalStateException refused) {
                this.reportRefused(world.getName(), "keep-spawn-loaded", String.valueOf(keepSpawnLoaded), refused);
            }
        }
        return changed;
    }

    /**
     * Reports every value of one world's entry that the file holds but Essence could not read, once per value.
     *
     * <p>The line names the world, the setting and the value found, because the operator's next move is to open the
     * file and fix exactly that. It is emitted when the settings are applied rather than when the file is read: an
     * entry for a world that is not loaded changes nothing yet, and a line at boot about a world nobody is in would
     * be noise.</p>
     *
     * @param worldName the world whose entry is being applied
     */
    private void reportSkipped(final String worldName) {
        final List<ConfigProblem> problems = this.skipped.get(worldName);
        if (problems == null) {
            return;
        }
        for (final ConfigProblem problem : problems) {
            if (this.reportedSkips.add(problem.describe())) {
                Essence.getWrappedLogger().log(Level.WARNING, "Essence left a worlds.yml setting alone: "
                        + problem.describe());
            }
        }
    }

    /**
     * Reports one setting the server would not take.
     *
     * @param worldName the world it belongs to
     * @param setting the setting as the file spells it
     * @param value the value that was refused
     * @param refused what the server answered
     */
    private void reportRefused(final String worldName, final String setting, final String value,
                               final RuntimeException refused) {
        final String message = "Essence left the " + setting + " of the world '" + worldName + "' at "
                + value + ": the server refused it (" + refused.getMessage() + ").";
        if (this.reportedSkips.add(message)) {
            Essence.getWrappedLogger().log(Level.WARNING, message);
        }
    }

    /**
     * Writes one setting of one world into the file and applies it to the world, keeping everything else the file
     * holds - including the comments around it, which is why this reads the live tree instead of writing a fresh one.
     *
     * @param worldName the world the setting belongs to
     * @param key the setting as {@code /world settings} spells it: {@code gamemode}, {@code difficulty}, {@code pvp},
     *     {@code view-distance}, {@code keep-spawn-loaded} or {@code spawn}
     * @param value the value to write; for {@code spawn} it is ignored, because the point comes from {@code spawnFrom};
     *     for {@code gamemode} it is a gamemode name, or {@code off} to stop enforcing the one recorded
     * @param spawnFrom where a {@code spawn} setting takes its point from, or null
     * @throws ConfigCandidateException when the value, or the file after the value, is something Essence cannot use
     */
    public synchronized void setSetting(final String worldName, final String key, final String value,
                                        final Location spawnFrom) throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.loadForWrite();
        final CommentedConfigurationNode entry = root.node(WORLDS, worldName);
        if ("spawn".equals(key)) {
            if (spawnFrom == null || spawnFrom.getWorld() == null || !worldName.equals(spawnFrom.getWorld().getName())) {
                throw new ConfigCandidateException(ConfigProblem.of(this.file,
                        WORLDS + '.' + worldName + ".spawn", "a position in " + worldName, "a position somewhere else"));
            }
            final CommentedConfigurationNode spawn = entry.node(SETTINGS, SPAWN);
            this.set(spawn.node("x"), spawnFrom.getX());
            this.set(spawn.node("y"), spawnFrom.getY());
            this.set(spawn.node("z"), spawnFrom.getZ());
            this.set(spawn.node("yaw"), (double) spawnFrom.getYaw());
            this.set(spawn.node("pitch"), (double) spawnFrom.getPitch());
        } else if ("keep-spawn-loaded".equals(key)) {
            this.writeScalar(entry.node("keep-spawn-loaded"), value);
        } else if (GAMEMODE.equals(key)) {
            final String trimmed = value == null ? "" : value.trim();
            if (trimmed.isEmpty() || "off".equalsIgnoreCase(trimmed) || UNCHANGED.equalsIgnoreCase(trimmed)) {
                // The recorded mode stays, so turning enforcement back on is one command away from what it was.
                this.set(entry.node(SETTINGS, GAMEMODE_ENFORCED), false);
            } else {
                final GameMode mode = this.readEnum(trimmed, WORLDS + '.' + worldName + '.' + SETTINGS + '.'
                        + GAMEMODE, GameMode.class, false);
                this.set(entry.node(SETTINGS, GAMEMODE), mode.name());
                this.set(entry.node(SETTINGS, GAMEMODE_ENFORCED), true);
            }
        } else if ("difficulty".equals(key) || "pvp".equals(key) || "view-distance".equals(key)) {
            if ("view-distance".equals(key) && !UNCHANGED.equalsIgnoreCase(value.trim())) {
                final int distance;
                try {
                    distance = Integer.parseInt(value.trim());
                } catch (final NumberFormatException notANumber) {
                    throw new ConfigCandidateException(ConfigProblem.of(this.file,
                            WORLDS + '.' + worldName + ".settings.view-distance",
                            MIN_VIEW_DISTANCE + " to " + MAX_VIEW_DISTANCE + ", or " + UNCHANGED, value));
                }
                if (distance < MIN_VIEW_DISTANCE || distance > MAX_VIEW_DISTANCE) {
                    throw new ConfigCandidateException(ConfigProblem.of(this.file,
                            WORLDS + '.' + worldName + ".settings.view-distance",
                            MIN_VIEW_DISTANCE + " to " + MAX_VIEW_DISTANCE + ", or " + UNCHANGED, value));
                }
            }
            this.writeScalar(entry.node(SETTINGS, key), value);
        } else {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, WORLDS + '.' + worldName,
                    "one of difficulty, pvp, view-distance, keep-spawn-loaded or spawn", key));
        }

        this.write(root, worldName);
    }

    /**
     * Records a world the plugin has just created, so the type and the seed it was created with are in the file.
     *
     * @param worldName the world's name
     * @param type the kind of world it was created as
     * @param seed the seed it was created with, or null when it was not chosen
     * @throws ConfigCandidateException when the file cannot take the entry
     */
    public synchronized void recordCreated(final String worldName, final World.Environment type, final Long seed)
            throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.loadForWrite();
        final CommentedConfigurationNode entry = root.node(WORLDS, worldName);
        this.set(entry.node("type"), type.name());
        if (seed != null) {
            this.set(entry.node("seed"), seed);
        }
        this.write(root, worldName);
    }

    /**
     * Writes a tree back to the file and makes what it says the running record, refusing rather than writing a tree
     * the reader could not use.
     *
     * @param root the tree to write
     * @throws ConfigCandidateException when the tree holds a value Essence cannot use, or cannot be written
     */
    private void write(final CommentedConfigurationNode root, final String worldName)
            throws ConfigCandidateException {
        final Candidate candidate = this.parse(root);
        final List<ConfigProblem> problems = candidate.skippedValues.get(worldName);
        if (problems != null) {
            throw new ConfigCandidateException(problems);
        }
        try {
            this.loader.save(root);
        } catch (final ConfigurateException | RuntimeException failed) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, null,
                    "a worlds.yml Essence can write", String.valueOf(failed.getMessage())));
        }
        this.reportedProblem = null;
        this.applyCandidate(candidate);
    }

    /**
     * The file's tree as it is on disk, or an empty tree when there is no file yet.
     *
     * @return the tree to write into
     * @throws ConfigCandidateException when the file is there and cannot be read, which is never written over
     */
    private CommentedConfigurationNode loadForWrite() throws ConfigCandidateException {
        if (!this.file.isFile()) {
            return this.loader.createNode();
        }
        try {
            return this.loader.load();
        } catch (final ParsingException refused) {
            throw new ConfigCandidateException(ConfigProblem.parseFailure(this.file, refused));
        } catch (final ConfigurateException | RuntimeException other) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, null, "a worlds.yml that parses",
                    String.valueOf(other.getMessage())));
        }
    }

    /**
     * Writes a scalar the way YAML reads it back: a boolean as a boolean and a whole number as a number, so the file
     * an operator opens shows {@code 6} rather than {@code '6'}.
     *
     * @param node the node to write into
     * @param value the value as the command received it
     * @throws ConfigCandidateException when the value cannot be written
     */
    private void writeScalar(final CommentedConfigurationNode node, final String value)
            throws ConfigCandidateException {
        if ("true".equalsIgnoreCase(value.trim()) || "false".equalsIgnoreCase(value.trim())) {
            this.set(node, Boolean.valueOf(value.trim()));
            return;
        }
        if (value.trim().matches("-?[0-9]+")) {
            this.set(node, Long.valueOf(value.trim()));
            return;
        }
        this.set(node, value);
    }

    /**
     * Writes one scalar into the tree.
     *
     * @param node the node to write into
     * @param value the value
     * @throws ConfigCandidateException when the tree cannot hold the value
     */
    private void set(final CommentedConfigurationNode node, final Object value) throws ConfigCandidateException {
        try {
            node.set(value);
        } catch (final SerializationException cannotWrite) {
            throw new ConfigCandidateException(ConfigProblem.of(this.file, null, "a value YAML can hold",
                    String.valueOf(value)));
        }
    }

    /**
     * @param recorded the spawn point the file names
     * @param live the spawn point the world has now
     * @return whether they are the same point
     */
    private static boolean matches(final WorldSpawn recorded, final Location live) {
        if (live == null) {
            return false;
        }
        return close(recorded.x(), live.getX()) && close(recorded.y(), live.getY())
                && close(recorded.z(), live.getZ()) && close(recorded.yaw(), live.getYaw())
                && close(recorded.pitch(), live.getPitch());
    }

    private static boolean close(final double left, final double right) {
        return Math.abs(left - right) < 0.0001D;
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
        this.skipped = new LinkedHashMap<>(candidate.skippedValues);
        this.reportedSkips.clear();
        this.defaultWorldName = candidate.defaultWorldName;
        this.liveTree = candidate.tree;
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

    private WorldEntry readEntry(final String name, final CommentedConfigurationNode node,
                                 final List<ConfigProblem> skippedValues) throws ConfigCandidateException {
        final String key = WORLDS + '.' + name;
        final String typeText = this.text(node, "type");
        World.Environment type = World.Environment.NORMAL;
        if (typeText != null && !typeText.isEmpty()) {
            type = this.readEnum(typeText, key + ".type", World.Environment.class, false);
        }
        final String generator = this.text(node, "generator");
        final Long seed = this.number(node, "seed", key, Long.class, "a whole number");
        final Boolean keepSpawnLoaded = this.optional(() -> this.flag(node, "keep-spawn-loaded", key), skippedValues);
        return new WorldEntry(name, type, generator == null || generator.isEmpty() ? null : generator, seed,
                keepSpawnLoaded, this.readSettings(node.node(SETTINGS), key, skippedValues));
    }

    /**
     * Reads a world's settings, keeping the ones Essence can use and recording the ones it cannot.
     *
     * <p>A value the reader cannot use is dropped rather than the whole entry: one mistyped difficulty must not leave
     * a world without the view distance, the spawn point and the rest of what the operator did get right. The dropped
     * value is reported when the settings are applied, which is the moment the operator's mistake would otherwise
     * have taken effect silently.</p>
     *
     * @param node the {@code settings} node, virtual when the entry has none
     * @param key the path of the entry, for the refusals
     * @param skippedValues the problems found so far, which this adds to
     * @return the settings Essence can use
     */
    private WorldSettings readSettings(final CommentedConfigurationNode node, final String key,
                                       final List<ConfigProblem> skippedValues) {
        final GameMode gamemode = this.optional(
                () -> this.readEnum(this.text(node, GAMEMODE), key + '.' + GAMEMODE, GameMode.class, true),
                skippedValues);
        final Boolean gamemodeEnforced = this.optional(() -> this.flag(node, GAMEMODE_ENFORCED, key), skippedValues);
        final Difficulty difficulty = this.optional(
                () -> this.readEnum(this.text(node, "difficulty"), key + ".difficulty", Difficulty.class, true),
                skippedValues);
        final Boolean pvp = this.optional(() -> this.flag(node, "pvp", key), skippedValues);
        final Integer viewDistance = this.optional(
                () -> this.number(node, "view-distance", key, Integer.class, "a whole number"), skippedValues);
        int appliedViewDistance = viewDistance == null ? -1 : viewDistance;
        if (appliedViewDistance >= 0 && (appliedViewDistance < MIN_VIEW_DISTANCE
                || appliedViewDistance > MAX_VIEW_DISTANCE)) {
            skippedValues.add(ConfigProblem.of(this.file, key + ".view-distance",
                    MIN_VIEW_DISTANCE + " to " + MAX_VIEW_DISTANCE + ", or " + UNCHANGED,
                    String.valueOf(appliedViewDistance)));
            appliedViewDistance = -1;
        }
        return new WorldSettings(gamemode, gamemodeEnforced != null && gamemodeEnforced, difficulty, pvp,
                appliedViewDistance, this.readSpawn(node.node(SPAWN), key, skippedValues));
    }

    private WorldSpawn readSpawn(final CommentedConfigurationNode node, final String key,
                                 final List<ConfigProblem> skippedValues) {
        if (node.virtual()) {
            return null;
        }
        try {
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
        } catch (final ConfigCandidateException refused) {
            skippedValues.addAll(refused.problems());
            return null;
        }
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

    /**
     * Reads one value, recording the refusal instead of failing the whole entry.
     *
     * @param reading the strict read to attempt
     * @param skippedValues the problems found so far, which this adds to
     * @param <T> the value type
     * @return the value, or null when Essence cannot use what the file holds
     */
    private <T> T optional(final Reading<T> reading, final List<ConfigProblem> skippedValues) {
        try {
            return reading.read();
        } catch (final ConfigCandidateException refused) {
            skippedValues.addAll(refused.problems());
            return null;
        }
    }

    /**
     * One setting read that may be refused, so {@link #optional(Reading, List)} can record the reason and move on.
     *
     * @param <T> the value type
     */
    @FunctionalInterface
    private interface Reading<T> {
        /**
         * Reads the value.
         *
         * @return the value
         * @throws ConfigCandidateException when the file holds a value Essence cannot use
         */
        T read() throws ConfigCandidateException;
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
                && Objects.equals(left.keepSpawnLoadedSetting(), right.keepSpawnLoadedSetting())
                && same(left.settings(), right.settings());
    }

    private static boolean same(final WorldSettings left, final WorldSettings right) {
        if (left.gamemode() != right.gamemode() || left.gamemodeEnforced() != right.gamemodeEnforced()
                || left.difficulty() != right.difficulty() || !Objects.equals(left.pvp(), right.pvp())
                || left.viewDistance() != right.viewDistance()) {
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
        private final Map<String, List<ConfigProblem>> skippedValues;
        private final CommentedConfigurationNode tree;

        Candidate(final Map<String, WorldEntry> entries, final String defaultWorldName, final boolean absent,
                  final Map<String, List<ConfigProblem>> skippedValues, final CommentedConfigurationNode tree) {
            this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
            this.defaultWorldName = defaultWorldName;
            this.absent = absent;
            this.skippedValues = skippedValues;
            this.tree = tree;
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
            "      enforce-gamemode: false # true to give this gamemode to players entering the world; off by default",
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
            "never edits this file keeps the difficulty, view distance and pvp flag its operator set. A value",
            "Essence cannot use is skipped with one line saying which world, which setting and which value, and the",
            "rest of the entry still applies.",
            "",
            "default-world names the world Essence treats as this server's spawn world. Leave it out and spawn",
            "resolution stays exactly the server's own: the spawn warp, then the first normal world.");
}
