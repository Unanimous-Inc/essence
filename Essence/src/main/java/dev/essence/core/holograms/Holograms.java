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
package dev.essence.core.holograms;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.placeholders.PlaceholderSupport;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The hologram store: definitions in {@code holograms.yml} and the floating lines they render in the world.
 *
 * <p>Each line is one invisible, small, gravity-free armor stand whose custom name is the rendered line, stacked
 * downwards by the configured line spacing. Armor stands are used rather than display entities because they exist on
 * every server version Essence supports. Every stand carries the {@code essence_hologram} scoreboard tags, so a
 * respawn sweeps the ones a previous run left behind and a module switch-off removes them all.</p>
 *
 * <p>The definitions are written before they are served: a refused write puts the section back and throws, so a
 * command never reports a hologram the file does not hold. The rendered text is re-evaluated by a repeating task so
 * placeholders such as {@code %online%} or PlaceholderAPI's {@code %server_online%} stay current.</p>
 */
public final class Holograms implements IConf {

    public static final String FILE_NAME = "holograms.yml";
    /** The tag every rendered armor stand carries, so a respawn can find and remove the previous ones. */
    public static final String TAG = "essence_hologram";
    private static final String TAG_PREFIX = TAG + ":";
    public static final double DEFAULT_LINE_SPACING = 0.25D;
    public static final int DEFAULT_MAX_LINES = 10;
    public static final int DEFAULT_REFRESH_SECONDS = 5;
    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9_-]{1,32}$");
    /** The colours the GUI's colour action cycles a hologram's lines through, in order. */
    public static final List<String> COLOUR_PALETTE = Collections.unmodifiableList(
            Arrays.asList("&f", "&e", "&6", "&a", "&b", "&d", "&c"));

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The definitions being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Map<String, Hologram> snapshot = Collections.emptyMap();
    /** The entities spawned for each hologram, primary thread only. */
    private final Map<String, List<Entity>> live = new LinkedHashMap<>();
    /** Serialises the copy-on-write updates so two edits made at once cannot lose one another. */
    private final Object writeLock = new Object();
    private transient BukkitTask refreshTask;
    private transient boolean active;

    /**
     * Loads the store from {@code holograms.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Holograms(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
        this.applySettingsReload();
    }

    /**
     * Re-applies the {@code config.yml} settings that shape the holograms, restarting the refresh task if the
     * configured interval changed. The module toggle decides whether anything is rendered.
     */
    public void applySettingsReload() {
        if (!this.active || !this.ess.getModules().isEnabled(CoreModule.HOLOGRAMS)) {
            return;
        }
        respawnAll();
        stopTask();
        startTask();
    }

    /**
     * Parses {@code holograms.yml} into a candidate without touching the holograms the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the holograms the plugin serves, with one assignment so a reader
     * that took the previous set never sees a half-built one.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        if (this.active) {
            respawnAll();
        }
        return counts;
    }

    private static Map<String, Hologram> build(final CommentedConfigurationNode root) {
        final Map<String, Hologram> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("holograms");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final String world = node.node("world").getString("");
            if (world == null || world.isEmpty()) {
                continue;
            }
            final List<String> lines = strings(node.node("lines"));
            if (lines.isEmpty()) {
                continue;
            }
            final String permission = node.node("permission").getString("");
            final String id = key.toLowerCase(Locale.ENGLISH);
            parsed.put(id, new Hologram(id, world, node.node("x").getDouble(0D), node.node("y").getDouble(0D),
                    node.node("z").getDouble(0D), permission, lines));
        }
        return Collections.unmodifiableMap(parsed);
    }

    private static List<String> strings(final CommentedConfigurationNode node) {
        try {
            final List<String> list = node.getList(String.class);
            return list == null ? Collections.<String>emptyList() : list;
        } catch (final SerializationException notText) {
            Essence.getWrappedLogger().warning(notText.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Whether an id can be stored as a hologram's key.
     *
     * @param id the candidate id
     * @return true when the id is lower-case letters, digits, {@code _} or {@code -}, at most 32 characters
     */
    public static boolean isValidId(final String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    /** Every hologram definition, keyed by id, in file order. */
    public Map<String, Hologram> all() {
        return this.snapshot;
    }

    /** The hologram under an id, or null when there is none. */
    public Hologram get(final String id) {
        if (id == null) {
            return null;
        }
        return this.snapshot.get(id.toLowerCase(Locale.ENGLISH));
    }

    /** Whether a hologram exists under that id. */
    public boolean exists(final String id) {
        return get(id) != null;
    }

    /**
     * Creates a hologram at a location with one line.
     *
     * @param id         the new id, lowercased
     * @param location   where the top line floats
     * @param line       the first line's text
     * @param permission the node a viewer needs, or empty for everyone
     * @return the stored definition
     * @throws IllegalStateException when the file refused the write
     */
    public Hologram create(final String id, final Location location, final String line, final String permission) {
        final String key = id.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final String base = "holograms." + key;
            this.config.setProperty(base + ".world", location.getWorld().getName());
            this.config.setProperty(base + ".x", location.getX());
            this.config.setProperty(base + ".y", location.getY());
            this.config.setProperty(base + ".z", location.getZ());
            this.config.setProperty(base + ".lines", Collections.singletonList(line));
            if (permission != null && !permission.isEmpty()) {
                this.config.setProperty(base + ".permission", permission);
            }
            writeOrRestore(stored);
            publish();
            return this.snapshot.get(key);
        }
    }

    /**
     * Applies several definition changes together: writes the file once and renders once.
     *
     * @param definitions holograms to create or rewrite, keyed by id
     * @param removals ids of holograms to remove
     */
    public void applyBatch(final Map<String, Definition> definitions, final Collection<String> removals) {
        if ((definitions == null || definitions.isEmpty()) && (removals == null || removals.isEmpty())) {
            return;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            boolean changed = false;
            if (removals != null) {
                for (final String removal : removals) {
                    final String key = removal.toLowerCase(Locale.ENGLISH);
                    if (this.snapshot.containsKey(key)) {
                        removeNode("holograms", key);
                        changed = true;
                    }
                }
            }
            if (definitions != null) {
                for (final Definition definition : definitions.values()) {
                    final String key = definition.getId().toLowerCase(Locale.ENGLISH);
                    final String base = "holograms." + key;
                    final Location location = definition.getLocation();
                    final List<String> lines;
                    if (this.snapshot.containsKey(key)) {
                        lines = new ArrayList<>(this.snapshot.get(key).getLines());
                        if (lines.isEmpty()) {
                            lines.add(definition.getLine());
                        } else {
                            lines.set(0, definition.getLine());
                        }
                    } else {
                        this.config.setProperty(base + ".world", location.getWorld().getName());
                        this.config.setProperty(base + ".x", location.getX());
                        this.config.setProperty(base + ".y", location.getY());
                        this.config.setProperty(base + ".z", location.getZ());
                        lines = Collections.singletonList(definition.getLine());
                    }
                    this.config.setProperty(base + ".lines", lines);
                    changed = true;
                }
            }
            if (!changed) {
                return;
            }
            writeOrRestore(stored);
            publish();
        }
    }

    /**
     * Removes a hologram.
     *
     * @param id the hologram id
     * @return true when there was one to remove
     * @throws IllegalStateException when the file refused the write
     */
    public boolean delete(final String id) {
        final Hologram existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            removeNode("holograms", existing.getId());
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    /**
     * Moves a hologram to a location.
     *
     * @param id       the hologram id
     * @param location the new anchor
     * @return true when there was a hologram to move
     * @throws IllegalStateException when the file refused the write
     */
    public boolean move(final String id, final Location location) {
        final Hologram existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final String base = "holograms." + existing.getId();
            this.config.setProperty(base + ".world", location.getWorld().getName());
            this.config.setProperty(base + ".x", location.getX());
            this.config.setProperty(base + ".y", location.getY());
            this.config.setProperty(base + ".z", location.getZ());
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    /**
     * Replaces one line of a hologram.
     *
     * @param id    the hologram id
     * @param index the zero-based line index, top first
     * @param text  the new text
     * @return true when the hologram and line exist
     * @throws IllegalStateException when the file refused the write
     */
    public boolean setLine(final String id, final int index, final String text) {
        final Hologram existing = get(id);
        if (existing == null || index < 0 || index >= existing.getLines().size()) {
            return false;
        }
        final List<String> lines = new ArrayList<>(existing.getLines());
        lines.set(index, text);
        return writeLines(existing, lines);
    }

    /**
     * Appends a line to a hologram.
     *
     * @param id   the hologram id
     * @param text the new line
     * @return true when the hologram exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean addLine(final String id, final String text) {
        final Hologram existing = get(id);
        if (existing == null) {
            return false;
        }
        final List<String> lines = new ArrayList<>(existing.getLines());
        lines.add(text);
        return writeLines(existing, lines);
    }

    /**
     * Removes one line of a hologram.
     *
     * @param id    the hologram id
     * @param index the zero-based line index, top first
     * @return true when the hologram and line exist
     * @throws IllegalStateException when the file refused the write
     */
    public boolean removeLine(final String id, final int index) {
        final Hologram existing = get(id);
        if (existing == null || index < 0 || index >= existing.getLines().size()) {
            return false;
        }
        final List<String> lines = new ArrayList<>(existing.getLines());
        lines.remove(index);
        return writeLines(existing, lines);
    }

    private boolean writeLines(final Hologram existing, final List<String> lines) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            this.config.setProperty("holograms." + existing.getId() + ".lines", lines);
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    /**
     * Moves every line to the next colour in {@link #COLOUR_PALETTE}, replacing any leading colour code the line
     * already carries.
     *
     * @param id the hologram id
     * @return true when the hologram exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean recolour(final String id) {
        final Hologram existing = get(id);
        if (existing == null) {
            return false;
        }
        final List<String> lines = existing.getLines();
        final String current = lines.isEmpty() ? "" : leadingColour(lines.get(0));
        final String next = COLOUR_PALETTE.get((COLOUR_PALETTE.indexOf(current) + 1) % COLOUR_PALETTE.size());
        final List<String> updated = new ArrayList<>();
        for (final String line : lines) {
            updated.add(next + stripLeadingColour(line));
        }
        return writeLines(existing, updated);
    }

    private static String leadingColour(final String line) {
        if (line == null) {
            return "";
        }
        if (line.startsWith("&#") && line.length() >= 8) {
            return line.substring(0, 8);
        }
        if (line.length() >= 2 && line.charAt(0) == '&') {
            return line.substring(0, 2);
        }
        return "";
    }

    private static String stripLeadingColour(final String line) {
        String text = line == null ? "" : line;
        while (true) {
            final String prefix = leadingColour(text);
            if (prefix.isEmpty()) {
                return text;
            }
            text = text.substring(prefix.length());
        }
    }

    /**
     * Sets or clears the permission a viewer needs to see a hologram.
     *
     * @param id         the hologram id
     * @param permission the node, or an empty string to make it visible to everyone
     * @return true when the hologram exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean setPermission(final String id, final String permission) {
        final Hologram existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            if (permission == null || permission.isEmpty()) {
                removeNode("holograms", existing.getId(), "permission");
            } else {
                this.config.setProperty("holograms." + existing.getId() + ".permission", permission);
            }
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    private CommentedConfigurationNode storedSection() {
        final CommentedConfigurationNode section = this.config.getSection("holograms");
        return section == null ? null : section.copy();
    }

    private void removeNode(final Object... path) {
        try {
            this.config.getRootNode().node(path).set(null);
        } catch (final SerializationException impossible) {
            throw new IllegalStateException("could not clear " + FILE_NAME + " at that path", impossible);
        }
    }

    private void writeOrRestore(final CommentedConfigurationNode stored) {
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            final CommentedConfigurationNode section = this.config.getSection("holograms");
            if (section != null && stored != null) {
                section.from(stored);
            }
            throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
        }
    }

    private void publish() {
        this.snapshot = build(this.config.getRootNode());
        if (this.active) {
            respawnAll();
        }
    }

    /** The configured distance between two stacked lines. */
    public double lineSpacing() {
        final double value = settings().getConfig().getDouble("holograms.line-spacing", DEFAULT_LINE_SPACING);
        return value <= 0D ? DEFAULT_LINE_SPACING : value;
    }

    /** The configured maximum number of lines a hologram may hold. */
    public int maxLines() {
        final int value = settings().getConfig().getInt("holograms.max-lines", DEFAULT_MAX_LINES);
        return value < 1 ? DEFAULT_MAX_LINES : value;
    }

    private int refreshSeconds() {
        final int value = settings().getConfig().getInt("holograms.refresh-seconds", DEFAULT_REFRESH_SECONDS);
        return Math.max(0, value);
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }

    /**
     * Renders one configured line into the string set on its stand: built-in placeholders, then PlaceholderAPI when
     * installed, then the {@code &} and hex colour codes.
     *
     * @param line the configured line
     * @return the rendered line
     */
    public String render(final String line) {
        String text = line;
        if (text.indexOf('%') >= 0) {
            text = text.replace("%online%", String.valueOf(this.ess.getServer().getOnlinePlayers().size()))
                    .replace("%max_players%", String.valueOf(this.ess.getServer().getMaxPlayers()));
            if (PlaceholderSupport.isAvailable()) {
                text = PlaceholderSupport.setPlaceholders(null, text);
            }
        }
        return FormatUtil.replaceFormat(text);
    }

    /**
     * Switches the module on or off: spawning the holograms and starting the refresh task, or removing every stand
     * and stopping the task.
     *
     * @param enabled whether the holograms module is enabled
     */
    public void setTaskActive(final boolean enabled) {
        if (this.active == enabled) {
            return;
        }
        this.active = enabled;
        if (enabled) {
            respawnAll();
            startTask();
        } else {
            stopTask();
            removeAll();
        }
    }

    /** Removes every rendered stand and stops the refresh task, for plugin shutdown. */
    public void shutdown() {
        this.active = false;
        stopTask();
        removeAll();
    }

    private void startTask() {
        final int seconds = refreshSeconds();
        if (seconds <= 0 || this.refreshTask != null) {
            return;
        }
        final long ticks = seconds * 20L;
        this.refreshTask = this.ess.getServer().getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, ticks, ticks);
    }

    private void stopTask() {
        if (this.refreshTask != null) {
            this.refreshTask.cancel();
            this.refreshTask = null;
        }
    }

    private void refresh() {
        for (final Hologram hologram : this.snapshot.values()) {
            final List<Entity> entities = this.live.get(hologram.getId());
            if (entities == null) {
                continue;
            }
            final List<String> lines = hologram.getLines();
            for (int index = 0; index < entities.size() && index < lines.size(); index++) {
                final Entity entity = entities.get(index);
                if (entity.isValid()) {
                    entity.setCustomName(render(lines.get(index)));
                }
            }
        }
    }

    /** Removes every rendered stand and sweeps any tagged stand left behind in a loaded world. */
    public void removeAll() {
        for (final List<Entity> entities : this.live.values()) {
            for (final Entity entity : entities) {
                if (entity.isValid()) {
                    entity.remove();
                }
            }
        }
        this.live.clear();
        for (final World world : this.ess.getServer().getWorlds()) {
            for (final Entity entity : world.getEntities()) {
                if (entity.getScoreboardTags().contains(TAG)) {
                    entity.remove();
                }
            }
        }
    }

    /**
     * Whether the file on disk differs from the definitions the plugin serves, such as an edit that has not been
     * reloaded or a file that does not parse.
     *
     * @return true when a write would overwrite an unloaded change
     */
    public boolean hasUnloadedChanges() {
        try {
            final CommentedConfigurationNode disk = this.config.readCandidateOrEmpty();
            return !ConfigDiff.between(this.config.getRootNode(), disk).isEmpty();
        } catch (final ConfigCandidateException refused) {
            return true;
        }
    }

    /** Removes every rendered stand and spawns the enabled definitions again. */
    public void respawnAll() {
        removeAll();
        for (final Hologram hologram : this.snapshot.values()) {
            spawn(hologram);
        }
        for (final Player player : this.ess.getServer().getOnlinePlayers()) {
            applyVisibility(player);
        }
    }

    private void spawn(final Hologram hologram) {
        final World world = this.ess.getServer().getWorld(hologram.getWorld());
        if (world == null) {
            return;
        }
        for (final Entity entity : world.getEntities()) {
            if (entity.getScoreboardTags().contains(TAG_PREFIX + hologram.getId())) {
                entity.remove();
            }
        }
        final double spacing = lineSpacing();
        final List<Entity> spawned = new ArrayList<>();
        final List<String> lines = hologram.getLines();
        for (int index = 0; index < lines.size(); index++) {
            final Location at = new Location(world, hologram.getX(), hologram.getY() - index * spacing, hologram.getZ());
            final Entity entity = world.spawnEntity(at, EntityType.ARMOR_STAND);
            if (!(entity instanceof ArmorStand)) {
                entity.remove();
                continue;
            }
            final ArmorStand stand = (ArmorStand) entity;
            stand.setVisible(false);
            stand.setSmall(true);
            stand.setGravity(false);
            stand.setBasePlate(false);
            stand.setInvulnerable(true);
            stand.setSilent(true);
            stand.setCustomName(render(lines.get(index)));
            stand.setCustomNameVisible(true);
            stand.getScoreboardTags().add(TAG);
            stand.getScoreboardTags().add(TAG_PREFIX + hologram.getId());
            spawned.add(stand);
        }
        this.live.put(hologram.getId(), spawned);
    }

    /**
     * Applies every hologram's permission to one player: stands of a hologram the player may not see are hidden, and
     * shown again when the player holds its permission.
     *
     * @param player the viewer
     */
    public void applyVisibility(final Player player) {
        for (final Hologram hologram : this.snapshot.values()) {
            final List<Entity> entities = this.live.get(hologram.getId());
            if (entities == null) {
                continue;
            }
            final boolean permitted = hologram.isVisibleTo(player);
            for (final Entity entity : entities) {
                if (permitted) {
                    player.showEntity(this.ess, entity);
                } else {
                    player.hideEntity(this.ess, entity);
                }
            }
        }
    }

    /**
     * Spawns the holograms anchored in a world that has just loaded and applies their visibility to its players.
     *
     * @param world the world that loaded
     */
    public void worldLoaded(final World world) {
        if (!this.active) {
            return;
        }
        for (final Hologram hologram : this.snapshot.values()) {
            if (hologram.getWorld().equals(world.getName())) {
                spawn(hologram);
            }
        }
        for (final Player player : world.getPlayers()) {
            applyVisibility(player);
        }
    }

    /** One hologram a batch creates or rewrites. */
    public static final class Definition {

        private final String id;
        private final Location location;
        private final String line;

        /**
         * Builds one definition change.
         *
         * @param id the hologram id
         * @param location where the top line floats
         * @param line the line text
         */
        public Definition(final String id, final Location location, final String line) {
            this.id = id;
            this.location = location;
            this.line = line;
        }

        public String getId() {
            return this.id;
        }

        public Location getLocation() {
            return this.location;
        }

        public String getLine() {
            return this.line;
        }
    }

    /** One parsed candidate set of holograms, waiting to be applied. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Map<String, Hologram> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, Hologram> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
