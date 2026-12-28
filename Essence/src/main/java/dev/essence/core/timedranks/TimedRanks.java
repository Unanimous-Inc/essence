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
package dev.essence.core.timedranks;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The timed ranks store: rank definitions and per-player grants in {@code timedranks.yml}.
 *
 * <p>A grant is written to the file before its permission attachment is handed out, and a refused write restores the
 * grants section and throws, so nothing is applied that the file does not hold. Expiry removes the file entry first
 * and the attachment after it: a player never loses a rank the store still records.</p>
 */
public final class TimedRanks implements IConf {

    public static final String FILE_NAME = "timedranks.yml";
    public static final long DEFAULT_DURATION_HOURS = 24L;
    private static final long MILLIS_PER_HOUR = TimeUnit.HOURS.toMillis(1L);

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, Rank> ranks = Collections.emptyMap();
    private volatile Map<UUID, Map<String, Long>> grants = Collections.emptyMap();
    private final Map<String, PermissionAttachment> attached = new HashMap<>();
    private final Object writeLock = new Object();

    public TimedRanks(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.ranks = buildRanks(this.config.getRootNode());
        this.grants = buildGrants(this.config.getRootNode());
    }

    /**
     * Parses {@code timedranks.yml} into a candidate without touching the ranks the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, buildRanks(root), buildGrants(root));
    }

    /**
     * Makes a candidate this store already parsed the ranks the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.ranks = candidate.ranks;
        this.grants = candidate.grants;
        return counts;
    }

    private Map<String, Rank> buildRanks(final CommentedConfigurationNode root) {
        final Map<String, Rank> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("ranks");
        final long fallbackHours = this.configuredDefaultHours();
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = section.node(key);
            final String permission = node.node("permission").getString("essence.rank." + id);
            final long hours = node.node("duration-hours").getLong(fallbackHours);
            final double price = node.node("price").getDouble(0D);
            parsed.put(id, new Rank(id, permission == null || permission.isEmpty() ? "essence.rank." + id : permission,
                    Math.max(0L, hours) * MILLIS_PER_HOUR, BigDecimal.valueOf(Math.max(0D, price))));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * How long a grant lasts when no duration is given, from {@code timedranks.default-duration-hours}.
     *
     * @return the default duration in hours
     */
    public long defaultDurationHours() {
        return this.configuredDefaultHours();
    }

    private long configuredDefaultHours() {
        final CommentedConfigurationNode section =
                ((Settings) this.ess.getSettings()).getConfig().getSection("timedranks");
        return section == null ? DEFAULT_DURATION_HOURS : section.node("default-duration-hours").getLong(DEFAULT_DURATION_HOURS);
    }

    private static Map<UUID, Map<String, Long>> buildGrants(final CommentedConfigurationNode root) {
        final Map<UUID, Map<String, Long>> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("grants");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final UUID id;
            try {
                id = UUID.fromString(key);
            } catch (final IllegalArgumentException notAUuid) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": '" + key + "' is not a player UUID; that entry is ignored");
                continue;
            }
            final Map<String, Long> held = new LinkedHashMap<>();
            final CommentedConfigurationNode node = section.node(key);
            for (final String rank : ConfigurateUtil.getKeys(node)) {
                held.put(rank.toLowerCase(Locale.ENGLISH), node.node(rank).getLong(0L));
            }
            parsed.put(id, Collections.unmodifiableMap(held));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /** Every rank definition, keyed by id, in file order. */
    public Map<String, Rank> ranks() {
        return this.ranks;
    }

    /** The rank under an id, or null when there is none. */
    public Rank get(final String id) {
        return id == null ? null : this.ranks.get(id.toLowerCase(Locale.ENGLISH));
    }

    /** The rank ids a player holds, with their expiry times, as of now. */
    public Map<String, Long> active(final UUID uuid, final long now) {
        final Map<String, Long> held = this.grants.get(uuid);
        if (held == null) {
            return Collections.emptyMap();
        }
        final Map<String, Long> live = new LinkedHashMap<>();
        for (final Map.Entry<String, Long> entry : held.entrySet()) {
            if (entry.getValue() > now) {
                live.put(entry.getKey(), entry.getValue());
            }
        }
        return Collections.unmodifiableMap(live);
    }

    /** Every grant the file holds for a player, expired ones included, keyed by rank id. */
    public Map<String, Long> stored(final UUID uuid) {
        final Map<String, Long> held = this.grants.get(uuid);
        return held == null ? Collections.emptyMap() : held;
    }

    /** How many milliseconds the player's longest-running rank has left, or zero when they hold none. */
    public long remainingMillis(final UUID uuid, final long now) {
        long longest = 0L;
        for (final long expiry : active(uuid, now).values()) {
            longest = Math.max(longest, expiry - now);
        }
        return longest;
    }

    /**
     * Writes a grant to the file and applies its permission to the player when they are online.
     *
     * @param uuid     the player's uuid
     * @param rankId   the rank id
     * @param duration how long the grant lasts in milliseconds
     * @param now      the current time in milliseconds
     * @return the expiry time in milliseconds
     * @throws IllegalStateException when the file refused the write, or the rank is not defined
     */
    public long grant(final UUID uuid, final String rankId, final long duration, final long now) {
        final Rank rank = get(rankId);
        if (rank == null) {
            throw new IllegalStateException("there is no rank named " + rankId);
        }
        final String id = rank.getId();
        final long expiresAt = now + Math.max(1L, duration);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedGrants();
            this.config.setProperty("grants." + uuid + "." + id, expiresAt);
            writeOrRestore(stored);
            publishGrants();
        }
        attach(uuid, id, rank.getPermission());
        return expiresAt;
    }

    /**
     * Takes a grant back off a player, writing the removal to the file before detaching the permission. Used to undo
     * a grant whose payment failed.
     *
     * @param uuid   the player's uuid
     * @param rankId the rank id
     * @return true when the grant was removed, false when the write refused and the grant stays
     */
    public boolean revoke(final UUID uuid, final String rankId) {
        final String id = rankId.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            if (!stored(uuid).containsKey(id)) {
                return false;
            }
            final CommentedConfigurationNode stored = storedGrants();
            try {
                removeNode("grants", uuid.toString(), id);
                writeOrRestore(stored);
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().warning("could not revoke timed rank " + id + " from " + uuid + ": "
                        + refused.getMessage());
                return false;
            }
            publishGrants();
        }
        detach(uuid, id);
        return true;
    }

    /**
     * Puts a grant's expiry back, for a grant that has to be rolled back to the time it had before.
     *
     * @param uuid      the player's uuid
     * @param rankId    the rank id
     * @param expiresAt the expiry to store, or null to remove the grant
     * @return true when the write landed
     */
    public boolean setExpiry(final UUID uuid, final String rankId, final Long expiresAt) {
        if (expiresAt == null) {
            return revoke(uuid, rankId);
        }
        final String id = rankId.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedGrants();
            try {
                this.config.setProperty("grants." + uuid + "." + id, expiresAt);
                writeOrRestore(stored);
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().warning("could not restore timed rank " + id + " for " + uuid + ": "
                        + refused.getMessage());
                return false;
            }
            publishGrants();
        }
        return true;
    }

    /**
     * Removes every grant of one player that has run out of time, in the file first and the attachment after.
     *
     * @param uuid the player's uuid
     * @param now  the current time in milliseconds
     * @return how many grants expired
     */
    public int expireDue(final UUID uuid, final long now) {
        final List<String> due = new ArrayList<>();
        final Map<String, Long> held = this.grants.get(uuid);
        if (held != null) {
            for (final Map.Entry<String, Long> entry : held.entrySet()) {
                if (entry.getValue() <= now) {
                    due.add(entry.getKey());
                }
            }
        }
        if (due.isEmpty()) {
            return 0;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedGrants();
            try {
                for (final String rankId : due) {
                    removeNode("grants", uuid.toString(), rankId);
                }
                writeOrRestore(stored);
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().warning("could not expire timed ranks for " + uuid + ": " + refused.getMessage());
                return 0;
            }
            publishGrants();
        }
        for (final String rankId : due) {
            detach(uuid, rankId);
        }
        return due.size();
    }

    /**
     * Hands a player an attachment for every rank they still hold, when they arrive on the server.
     *
     * @param player the joining player
     * @param now    the current time in milliseconds
     */
    public void applyOnJoin(final Player player, final long now) {
        final UUID uuid = player.getUniqueId();
        for (final String rankId : active(uuid, now).keySet()) {
            final Rank rank = get(rankId);
            if (rank != null) {
                attach(uuid, rankId, rank.getPermission());
            }
        }
    }

    private void attach(final UUID uuid, final String rankId, final String permission) {
        final Player player = this.ess.getServer().getPlayer(uuid);
        if (player == null || this.attached.containsKey(key(uuid, rankId))) {
            return;
        }
        final PermissionAttachment attachment = player.addAttachment(this.ess, permission, true);
        this.attached.put(key(uuid, rankId), attachment);
    }

    private void detach(final UUID uuid, final String rankId) {
        final PermissionAttachment attachment = this.attached.remove(key(uuid, rankId));
        final Player player = this.ess.getServer().getPlayer(uuid);
        if (attachment != null && player != null) {
            player.removeAttachment(attachment);
        }
    }

    private static String key(final UUID uuid, final String rankId) {
        return uuid + "/" + rankId;
    }

    private CommentedConfigurationNode storedGrants() {
        final CommentedConfigurationNode section = this.config.getSection("grants");
        return section == null ? null : section.copy();
    }

    private void publishGrants() {
        this.grants = buildGrants(this.config.getRootNode());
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
            final CommentedConfigurationNode section = this.config.getSection("grants");
            if (section != null && stored != null) {
                section.from(stored);
            }
            throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
        }
    }

    /**
     * A format of days, hours, minutes and seconds for a duration.
     *
     * @param millis the duration in milliseconds
     * @return the label, "0s" when the duration is zero
     */
    public static String formatDuration(final long millis) {
        long left = Math.max(0L, millis) / 1000L;
        final long days = left / 86400L;
        left %= 86400L;
        final long hours = left / 3600L;
        left %= 3600L;
        final long minutes = left / 60L;
        final long seconds = left % 60L;
        final StringBuilder label = new StringBuilder();
        if (days > 0L) {
            label.append(days).append('d').append(' ');
        }
        if (hours > 0L) {
            label.append(hours).append('h').append(' ');
        }
        if (minutes > 0L) {
            label.append(minutes).append('m').append(' ');
        }
        if (seconds > 0L || label.length() == 0) {
            label.append(seconds).append('s');
        }
        return label.toString().trim();
    }

    /**
     * What a reload candidate carries: the parsed file and the ranks and grants read from it.
     */
    public static final class Candidate {

        private final transient CommentedConfigurationNode root;
        private final transient Map<String, Rank> ranks;
        private final transient Map<UUID, Map<String, Long>> grants;

        Candidate(final CommentedConfigurationNode root, final Map<String, Rank> ranks,
                  final Map<UUID, Map<String, Long>> grants) {
            this.root = root;
            this.ranks = ranks;
            this.grants = grants;
        }
    }
}
