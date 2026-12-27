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
package dev.essence.core.npcs;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The NPC store: definitions in {@code npcs.yml} and the living entities they render in the world.
 *
 * <p>Each NPC is one silent, stationary, invulnerable living entity whose custom name is the rendered name and whose
 * scoreboard tags carry the {@code essence_npc} marker, so a reload sweeps the entities a previous run left behind
 * and a module switch-off removes them all. Right-clicking an entity tagged with an NPC's id runs that NPC's command
 * as the clicking player, subject to the NPC's permission and a per-player click cooldown.</p>
 *
 * <p>The definitions are written before they are served: a refused write puts the section back and throws, so a
 * command never reports an NPC the file does not hold.</p>
 */
public final class Npcs implements IConf {

    public static final String FILE_NAME = "npcs.yml";
    /** The tag every spawned NPC carries, so a reload can find and remove the previous ones. */
    public static final String TAG = "essence_npc";
    private static final String TAG_PREFIX = TAG + ":";
    public static final String DEFAULT_TYPE = "VILLAGER";
    public static final int DEFAULT_CLICK_COOLDOWN_MS = 500;
    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9_-]{1,32}$");

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The definitions being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Map<String, Npc> snapshot = Collections.emptyMap();
    /** The entity spawned for each NPC, primary thread only. */
    private final Map<String, UUID> live = new LinkedHashMap<>();
    /** Serialises the copy-on-write updates so two edits made at once cannot lose one another. */
    private final Object writeLock = new Object();
    /** The last time each player clicked each NPC, for the cooldown. */
    private final Map<UUID, Map<String, Long>> clicks = new ConcurrentHashMap<>();
    private transient boolean active;

    /**
     * Loads the store from {@code npcs.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Npcs(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
        if (this.active) {
            respawnAll();
        }
    }

    /**
     * Parses {@code npcs.yml} into a candidate without touching the NPCs the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the NPCs the plugin serves, with one assignment so a reader that
     * took the previous set never sees a half-built one.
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

    private static Map<String, Npc> build(final CommentedConfigurationNode root) {
        final Map<String, Npc> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("npcs");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final String world = node.node("world").getString("");
            final String name = node.node("name").getString("");
            if (world == null || world.isEmpty() || name == null || name.isEmpty()) {
                continue;
            }
            final String id = key.toLowerCase(Locale.ENGLISH);
            parsed.put(id, new Npc(id, world, node.node("x").getDouble(0D), node.node("y").getDouble(0D),
                    node.node("z").getDouble(0D), name, node.node("type").getString(""),
                    node.node("command").getString(""), node.node("permission").getString(""),
                    node.node("cooldown-ms").getInt(-1)));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * Whether an id can be stored as an NPC's key.
     *
     * @param id the candidate id
     * @return true when the id is lower-case letters, digits, {@code _} or {@code -}, at most 32 characters
     */
    public static boolean isValidId(final String id) {
        return id != null && ID_PATTERN.matcher(id).matches();
    }

    /** Every NPC definition, keyed by id, in file order. */
    public Map<String, Npc> all() {
        return this.snapshot;
    }

    /** The NPC under an id, or null when there is none. */
    public Npc get(final String id) {
        if (id == null) {
            return null;
        }
        return this.snapshot.get(id.toLowerCase(Locale.ENGLISH));
    }

    /** Whether an NPC exists under that id. */
    public boolean exists(final String id) {
        return get(id) != null;
    }

    /**
     * Creates an NPC at a location.
     *
     * @param id       the new id, lowercased
     * @param location where it stands
     * @param name     the display name, colour codes untranslated
     * @return the stored definition
     * @throws IllegalStateException when the file refused the write
     */
    public Npc create(final String id, final Location location, final String name) {
        final String key = id.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final String base = "npcs." + key;
            this.config.setProperty(base + ".world", location.getWorld().getName());
            this.config.setProperty(base + ".x", location.getX());
            this.config.setProperty(base + ".y", location.getY());
            this.config.setProperty(base + ".z", location.getZ());
            this.config.setProperty(base + ".name", name);
            writeOrRestore(stored);
            publish();
            return this.snapshot.get(key);
        }
    }

    /**
     * Removes an NPC.
     *
     * @param id the NPC id
     * @return true when there was one to remove
     * @throws IllegalStateException when the file refused the write
     */
    public boolean delete(final String id) {
        final Npc existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            removeNode("npcs", existing.getId());
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    /**
     * Moves an NPC to a location.
     *
     * @param id       the NPC id
     * @param location the new anchor
     * @return true when there was an NPC to move
     * @throws IllegalStateException when the file refused the write
     */
    public boolean move(final String id, final Location location) {
        final Npc existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final String base = "npcs." + existing.getId();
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
     * Replaces the display name of an NPC.
     *
     * @param id   the NPC id
     * @param name the new display name, colour codes untranslated
     * @return true when the NPC exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean rename(final String id, final String name) {
        return writeField(id, "name", name);
    }

    /**
     * Sets or clears the command an NPC runs when clicked.
     *
     * @param id      the NPC id
     * @param command the command, or an empty string to clear it
     * @return true when the NPC exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean setCommand(final String id, final String command) {
        if (command == null || command.isEmpty()) {
            return writeField(id, "command", null);
        }
        return writeField(id, "command", command);
    }

    /**
     * Sets or clears the permission a viewer needs to see and click an NPC.
     *
     * @param id         the NPC id
     * @param permission the node, or an empty string to make it visible to everyone
     * @return true when the NPC exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean setPermission(final String id, final String permission) {
        if (permission == null || permission.isEmpty()) {
            return writeField(id, "permission", null);
        }
        return writeField(id, "permission", permission);
    }

    /**
     * Sets or clears the entity type an NPC spawns as.
     *
     * @param id   the NPC id
     * @param type the Bukkit entity type, or an empty string or {@code default} for the configured default
     * @return true when the NPC exists and the type is spawnable
     * @throws IllegalStateException when the file refused the write
     */
    public boolean setType(final String id, final String type) {
        final String value = type == null ? "" : type.trim();
        if (value.isEmpty() || "default".equalsIgnoreCase(value)) {
            return writeField(id, "type", (Object) null);
        }
        final EntityType parsed = parseType(value);
        if (parsed == null) {
            return false;
        }
        return writeField(id, "type", parsed.name());
    }

    /**
     * Sets or clears the minimum time between two clicks on an NPC by one player.
     *
     * @param id      the NPC id
     * @param millis  the cooldown in milliseconds, or a negative number to inherit the server default
     * @return true when the NPC exists
     * @throws IllegalStateException when the file refused the write
     */
    public boolean setCooldown(final String id, final int millis) {
        if (millis < 0) {
            return writeField(id, "cooldown-ms", (Object) null);
        }
        return writeField(id, "cooldown-ms", Long.valueOf(millis));
    }

    /**
     * The cooldown in force for an NPC: its own when it names one, the server default otherwise.
     *
     * @param npc the NPC
     * @return the cooldown in milliseconds
     */
    public int cooldownMs(final Npc npc) {
        return npc.getCooldownMs() >= 0 ? npc.getCooldownMs() : clickCooldownMs();
    }

    private boolean writeField(final String id, final String field, final String value) {
        return writeField(id, field, (Object) value);
    }

    private boolean writeField(final String id, final String field, final Object value) {
        final Npc existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            if (value == null) {
                removeNode("npcs", existing.getId(), field);
            } else if (value instanceof Number) {
                this.config.setProperty("npcs." + existing.getId() + "." + field,
                        ((Number) value).longValue());
            } else {
                this.config.setProperty("npcs." + existing.getId() + "." + field, String.valueOf(value));
            }
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    private CommentedConfigurationNode storedSection() {
        final CommentedConfigurationNode section = this.config.getSection("npcs");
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
            final CommentedConfigurationNode section = this.config.getSection("npcs");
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

    /** The entity type spawned when a definition does not name a usable one. */
    public EntityType defaultType() {
        final String configured = settings().getConfig().getString("npcs.default-type", DEFAULT_TYPE);
        final EntityType type = parseType(configured);
        return type == null ? EntityType.VILLAGER : type;
    }

    private int clickCooldownMs() {
        return Math.max(0, settings().getConfig().getInt("npcs.click-cooldown-ms", DEFAULT_CLICK_COOLDOWN_MS));
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }

    /**
     * Whether a name is an entity type an NPC can spawn as.
     *
     * @param name the entity type name
     * @return true when it is a living, spawnable entity type
     */
    public static boolean isValidType(final String name) {
        return parseType(name) != null;
    }

    private static EntityType parseType(final String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        try {
            final EntityType type = EntityType.valueOf(name.trim().toUpperCase(Locale.ENGLISH));
            return type.isAlive() && type.isSpawnable() ? type : null;
        } catch (final IllegalArgumentException unknown) {
            return null;
        }
    }

    /**
     * Renders the display name of an NPC: the configured name with its colour codes translated.
     *
     * @param name the configured name
     * @return the rendered name
     */
    public String render(final String name) {
        return FormatUtil.replaceFormat(name);
    }

    /**
     * Switches the module on or off: spawning every NPC, or removing every NPC.
     *
     * @param enabled whether the npcs module is enabled
     */
    public void setActive(final boolean enabled) {
        if (this.active == enabled) {
            return;
        }
        this.active = enabled;
        if (enabled) {
            respawnAll();
        } else {
            removeAll();
        }
    }

    /** Removes every spawned NPC and drops the click history, for plugin shutdown. */
    public void shutdown() {
        this.active = false;
        removeAll();
        this.clicks.clear();
    }

    /** Removes every spawned NPC and sweeps any tagged NPC left behind in a loaded world. */
    public void removeAll() {
        for (final UUID uuid : this.live.values()) {
            final Entity entity = this.ess.getServer().getEntity(uuid);
            if (entity != null && entity.isValid()) {
                entity.remove();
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

    /** Removes every spawned NPC and spawns the enabled definitions again. */
    public void respawnAll() {
        removeAll();
        for (final Npc npc : this.snapshot.values()) {
            spawn(npc);
        }
        for (final Player player : this.ess.getServer().getOnlinePlayers()) {
            applyVisibility(player);
        }
    }

    private void spawn(final Npc npc) {
        final World world = this.ess.getServer().getWorld(npc.getWorld());
        if (world == null) {
            return;
        }
        for (final Entity entity : world.getEntities()) {
            if (entity.getScoreboardTags().contains(TAG_PREFIX + npc.getId())) {
                entity.remove();
            }
        }
        final EntityType type = npc.getType().isEmpty() ? defaultType() : parseType(npc.getType());
        final EntityType spawnType = type == null ? defaultType() : type;
        final Location at = new Location(world, npc.getX(), npc.getY(), npc.getZ());
        final Entity entity = world.spawnEntity(at, spawnType);
        if (!(entity instanceof LivingEntity)) {
            entity.remove();
            return;
        }
        final LivingEntity living = (LivingEntity) entity;
        if (living instanceof Mob) {
            ((Mob) living).setAI(false);
        }
        living.setGravity(false);
        living.setInvulnerable(true);
        living.setSilent(true);
        living.setPersistent(true);
        living.setCustomName(render(npc.getName()));
        living.setCustomNameVisible(true);
        living.getScoreboardTags().add(TAG);
        living.getScoreboardTags().add(TAG_PREFIX + npc.getId());
        this.live.put(npc.getId(), living.getUniqueId());
    }

    /**
     * Whether an entity carries the NPC marker tag.
     *
     * @param entity the entity to inspect
     * @return true when the entity is one of the spawned NPCs
     */
    public static boolean isNpc(final Entity entity) {
        return entity != null && entity.getScoreboardTags().contains(TAG);
    }

    /**
     * Runs the command of the NPC a player right-clicked, as that player.
     *
     * @param player the clicking player
     * @param entity the clicked entity
     * @return true when the entity is an NPC, so the caller cancels the vanilla interaction
     */
    public boolean handleInteract(final Player player, final Entity entity) {
        final String id = npcId(entity);
        if (id == null) {
            return false;
        }
        final Npc npc = get(id);
        if (npc == null) {
            entity.remove();
            return true;
        }
        if (!npc.isVisibleTo(player)) {
            return true;
        }
        if (!takeClick(player, npc)) {
            return true;
        }
        final String command = npc.getCommand();
        if (!command.isEmpty()) {
            this.ess.getServer().dispatchCommand(player, command.replace("%player%", player.getName()));
        }
        return true;
    }

    private static String npcId(final Entity entity) {
        if (entity == null) {
            return null;
        }
        for (final String tag : entity.getScoreboardTags()) {
            if (tag.startsWith(TAG_PREFIX)) {
                return tag.substring(TAG_PREFIX.length());
            }
        }
        return null;
    }

    private boolean takeClick(final Player player, final Npc npc) {
        final int cooldown = cooldownMs(npc);
        if (cooldown <= 0) {
            return true;
        }
        final String npcId = npc.getId();
        final long now = System.currentTimeMillis();
        final Map<String, Long> perPlayer = this.clicks.computeIfAbsent(player.getUniqueId(),
                key -> new ConcurrentHashMap<String, Long>());
        final Long last = perPlayer.get(npcId);
        if (last != null && now - last < cooldown) {
            return false;
        }
        perPlayer.put(npcId, now);
        return true;
    }

    /**
     * Applies every NPC's permission to one player: the entities a player may not see are hidden, and shown again
     * when the player holds the NPC's permission.
     *
     * @param player the viewer
     */
    public void applyVisibility(final Player player) {
        for (final Npc npc : this.snapshot.values()) {
            final UUID uuid = this.live.get(npc.getId());
            if (uuid == null) {
                continue;
            }
            final Entity entity = this.ess.getServer().getEntity(uuid);
            if (entity == null) {
                continue;
            }
            if (npc.isVisibleTo(player)) {
                player.showEntity(this.ess, entity);
            } else {
                player.hideEntity(this.ess, entity);
            }
        }
    }

    /**
     * Spawns the NPCs standing in a world that has just loaded and applies their visibility to its players.
     *
     * @param world the world that loaded
     */
    public void worldLoaded(final World world) {
        if (!this.active) {
            return;
        }
        for (final Npc npc : this.snapshot.values()) {
            if (npc.getWorld().equals(world.getName())) {
                spawn(npc);
            }
        }
        for (final Player player : world.getPlayers()) {
            applyVisibility(player);
        }
    }

    /** One parsed candidate set of NPCs, waiting to be applied. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Map<String, Npc> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, Npc> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
