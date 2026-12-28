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
package dev.essence.core.voting;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The voting store: the configured voting sites, their reward commands and every recorded vote in {@code votes.yml}.
 *
 * <p>A vote callback is checked before anything is served: the shared token first, then the site id, then whether the
 * player already voted on that site today. The vote is written to the file before the reward commands run or the
 * offline queue entry is published, and a refused write leaves the record and the queue as they were.</p>
 */
public final class Voting implements IConf {

    public static final String FILE_NAME = "votes.yml";
    public static final int HTTP_OK = 200;
    public static final int HTTP_BAD_REQUEST = 400;
    public static final int HTTP_FORBIDDEN = 403;
    public static final int HTTP_NOT_FOUND = 404;
    public static final int HTTP_ERROR = 500;

    /** Tokens that are published in examples or docs and must never guard a network-facing listener. */
    private static final Set<String> PLACEHOLDER_TOKENS = Collections.unmodifiableSet(new HashSet<>(
            Arrays.asList("change-me", "changeme", "token", "secret", "password")));

    private final Essence ess;
    private final EssenceConfiguration data;
    private final VoteHttpListener listener;
    private final Object writeLock = new Object();
    private volatile CommandRunner commandRunner = new CommandRunner() {
        @Override
        public void run(final String command) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        }
    };

    /**
     * Loads the votes file and prepares the listener; nothing is bound until the module asks for it.
     *
     * @param ess the plugin
     */
    public Voting(final Essence ess) {
        this.ess = ess;
        this.data = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME));
        this.listener = new VoteHttpListener(this);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.data.load();
    }

    /** One configured voting site: its link and the commands a vote runs. */
    public static final class Site {

        private final String id;
        private final String url;
        private final List<String> commands;

        Site(final String id, final String url, final List<String> commands) {
            this.id = id;
            this.url = url;
            this.commands = Collections.unmodifiableList(new ArrayList<>(commands));
        }

        public String getId() {
            return this.id;
        }

        public String getUrl() {
            return this.url;
        }

        public List<String> getCommands() {
            return this.commands;
        }
    }

    /** One player's recorded votes: the total, the streak and the day of the last vote per site. */
    public static final class Record {

        private final String name;
        private final long total;
        private final int streak;
        private final String lastDay;
        private final Map<String, String> siteDays;

        Record(final String name, final long total, final int streak, final String lastDay,
               final Map<String, String> siteDays) {
            this.name = name == null ? "" : name;
            this.total = Math.max(0L, total);
            this.streak = Math.max(0, streak);
            this.lastDay = lastDay == null ? "" : lastDay;
            this.siteDays = Collections.unmodifiableMap(new LinkedHashMap<>(siteDays));
        }

        public String getName() {
            return this.name;
        }

        public long getTotal() {
            return this.total;
        }

        public int getStreak() {
            return this.streak;
        }

        public String getLastDay() {
            return this.lastDay;
        }

        public boolean votedOn(final String site, final String day) {
            return day != null && day.equals(this.siteDays.get(site));
        }
    }

    /** What one callback did, with the HTTP status the listener answers and a line for the log. */
    public static final class Outcome {

        private final int status;
        private final boolean granted;
        private final String message;

        Outcome(final int status, final boolean granted, final String message) {
            this.status = status;
            this.granted = granted;
            this.message = message;
        }

        public int getStatus() {
            return this.status;
        }

        public boolean isGranted() {
            return this.granted;
        }

        public String getMessage() {
            return this.message;
        }
    }

    /** Runs one reward command; the listener and the join grant go through this so a test can record them. */
    public interface CommandRunner {
        void run(String command);
    }

    /**
     * Replaces the command runner, so a test can assert which reward commands a vote ran.
     *
     * @param runner the runner
     */
    void setCommandRunner(final CommandRunner runner) {
        this.commandRunner = runner;
    }

    private CommentedConfigurationNode votingRoot() {
        return ((Settings) this.ess.getSettings()).getConfig().getRootNode().node("voting");
    }

    /** Whether the listener should bind while the module is on. */
    public boolean isListenerEnabled() {
        return this.votingRoot().node("listener", "enabled").getBoolean(true);
    }

    public String listenerHost() {
        return this.votingRoot().node("listener", "host").getString("0.0.0.0");
    }

    public int listenerPort() {
        return this.votingRoot().node("listener", "port").getInt(8123);
    }

    public String listenerToken() {
        return this.votingRoot().node("listener", "token").getString("");
    }

    /** The lines {@code /vote} shows below the site list. */
    public List<String> rewardLines() {
        return list(this.votingRoot().node("reward-lines"));
    }

    private static List<String> list(final CommentedConfigurationNode node) {
        try {
            final List<String> values = node.getList(String.class);
            return values == null ? Collections.<String>emptyList() : values;
        } catch (final SerializationException malformed) {
            return Collections.<String>emptyList();
        }
    }

    /** The configured voting sites, in file order. */
    public Map<String, Site> sites() {
        final Map<String, Site> sites = new LinkedHashMap<>();
        final CommentedConfigurationNode section = this.votingRoot().node("sites");
        for (final String id : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(id);
            sites.put(id, new Site(id, node.node("url").getString(""), list(node.node("commands"))));
        }
        return sites;
    }

    /**
     * One player's record, or an empty one when the player has never voted.
     *
     * @param id the player id
     * @return the record
     */
    public Record get(final UUID id) {
        if (id == null) {
            return new Record("", 0L, 0, "", Collections.<String, String>emptyMap());
        }
        final CommentedConfigurationNode node = this.data.getRootNode().node("players", id.toString());
        final Map<String, String> days = new LinkedHashMap<>();
        final CommentedConfigurationNode daySection = node.node("days");
        for (final String site : ConfigurateUtil.getKeys(daySection)) {
            days.put(site, daySection.node(site).getString(""));
        }
        return new Record(node.node("name").getString(""), node.node("total").getLong(0L),
                node.node("streak").getInt(0), node.node("last-day").getString(""), days);
    }

    /**
     * The most votes first, for {@code /vote top}.
     *
     * @param limit the most entries to return
     * @return the ranked records
     */
    public List<Record> top(final int limit) {
        final List<Record> records = new ArrayList<>();
        final CommentedConfigurationNode players = this.data.getRootNode().node("players");
        for (final String key : ConfigurateUtil.getKeys(players)) {
            try {
                records.add(this.get(UUID.fromString(key)));
            } catch (final IllegalArgumentException notAUuid) {
                continue;
            }
        }
        Collections.sort(records, new Comparator<Record>() {
            @Override
            public int compare(final Record left, final Record right) {
                return Long.compare(right.getTotal(), left.getTotal());
            }
        });
        return records.size() <= limit ? records : new ArrayList<>(records.subList(0, Math.max(0, limit)));
    }

    /**
     * The HTTP callback: checks the token and site, records one vote per site per day, then rewards an online player
     * at once or queues the reward for their next join.
     *
     * @param player the player name the site sent
     * @param siteId the site id from {@code voting.sites:}
     * @param token the shared token from the query
     * @return what happened, with the HTTP status to answer
     */
    public Outcome handleVote(final String player, final String siteId, final String token) {
        final String expected = this.listenerToken();
        if (expected.isEmpty() || token == null || !expected.equals(token)) {
            return new Outcome(HTTP_FORBIDDEN, false, "forbidden: token");
        }
        final Site site = this.sites().get(siteId);
        if (site == null) {
            return new Outcome(HTTP_NOT_FOUND, false, "unknown site: " + siteId);
        }
        final String name = player == null ? "" : player.trim();
        if (name.isEmpty()) {
            return new Outcome(HTTP_BAD_REQUEST, false, "missing player");
        }
        final Player online = Bukkit.getPlayerExact(name);
        final UUID id = online != null ? online.getUniqueId() : Bukkit.getOfflinePlayer(name).getUniqueId();
        final String today = LocalDate.now(ZoneOffset.UTC).toString();
        final Record before = this.get(id);
        if (before.votedOn(siteId, today)) {
            Essence.getWrappedLogger().info("vote callback for " + name + " on site " + siteId
                    + " ignored: already voted today");
            return new Outcome(HTTP_OK, false, "already voted today");
        }
        final Record next = nextRecord(before, name, siteId, today);
        synchronized (this.writeLock) {
            try {
                this.writeRecord(id, next);
                if (online == null) {
                    this.data.setProperty("pending." + id + ".name", name);
                    this.data.setProperty("pending." + id + ".sites." + siteId, Boolean.TRUE);
                    this.data.writeNow();
                }
            } catch (final ConfigurateException refused) {
                this.restore(id, before, online == null ? siteId : null);
                Essence.getWrappedLogger().log(Level.WARNING, "votes.yml refused the vote for " + name
                        + " on site " + siteId + ", so nothing was granted: " + refused.getMessage(), refused);
                return new Outcome(HTTP_ERROR, false, "votes.yml refused the write");
            }
        }
        if (online != null) {
            this.rewardNow(site, name);
        } else {
            Essence.getWrappedLogger().info("vote for offline player " + name + " on site " + siteId
                    + " queued for their next join");
        }
        return new Outcome(HTTP_OK, true, "vote granted for " + name + " on " + siteId);
    }

    private static Record nextRecord(final Record before, final String name, final String siteId,
                                     final String today) {
        final String yesterday = LocalDate.parse(today).minusDays(1L).toString();
        final int streak;
        if (today.equals(before.getLastDay())) {
            streak = before.getStreak();
        } else if (yesterday.equals(before.getLastDay())) {
            streak = before.getStreak() + 1;
        } else {
            streak = 1;
        }
        final Map<String, String> days = new LinkedHashMap<>();
        for (final String site : before.siteDays.keySet()) {
            days.put(site, before.siteDays.get(site));
        }
        days.put(siteId, today);
        return new Record(name, before.getTotal() + 1L, streak, today, days);
    }

    private void writeRecord(final UUID id, final Record record) throws ConfigurateException {
        this.data.setProperty("players." + id + ".name", record.getName());
        this.data.setProperty("players." + id + ".total", record.getTotal());
        this.data.setProperty("players." + id + ".streak", record.getStreak());
        this.data.setProperty("players." + id + ".last-day", record.getLastDay());
        final CommentedConfigurationNode days = this.data.getRootNode().node("players", id.toString(), "days");
        for (final String site : ConfigurateUtil.getKeys(days)) {
            days.node(site).set(null);
        }
        for (final Map.Entry<String, String> entry : record.siteDays.entrySet()) {
            this.data.setProperty("players." + id + ".days." + entry.getKey(), entry.getValue());
        }
        this.data.writeNow();
    }

    private void restore(final UUID id, final Record before, final String pendingSite) {
        try {
            this.data.getRootNode().node("players", id.toString()).set(null);
            if (before.getTotal() > 0L || !before.getLastDay().isEmpty()) {
                this.writeRecord(id, before);
            }
            if (pendingSite != null) {
                this.data.getRootNode().node("pending", id.toString(), "sites", pendingSite).set(null);
                this.data.writeNow();
            }
        } catch (final ConfigurateException | IllegalStateException ignored) {
            Essence.getWrappedLogger().warning("votes.yml could not be restored after a refused write");
        }
    }

    private void rewardNow(final Site site, final String player) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(this.ess, new Runnable() {
                @Override
                public void run() {
                    rewardNow(site, player);
                }
            });
            return;
        }
        for (final String template : site.getCommands()) {
            this.commandRunner.run(template.replace("{player}", player).replace("{site}", site.getId()));
        }
    }

    /**
     * Grants every vote queued for a player: each entry is removed from the queue and written first, and its reward
     * commands run only after that write landed. A refused write puts the entry back and skips the reward.
     *
     * @param player the player who joined
     * @return the site ids whose rewards were run
     */
    public List<String> grantPending(final Player player) {
        final UUID id = player.getUniqueId();
        final List<String> queued = this.pendingSites(id);
        final List<String> granted = new ArrayList<>();
        for (final String siteId : queued) {
            synchronized (this.writeLock) {
                try {
                    this.data.getRootNode().node("pending", id.toString(), "sites", siteId).set(null);
                    this.data.writeNow();
                } catch (final ConfigurateException refused) {
                    try {
                        this.data.setProperty("pending." + id + ".sites." + siteId, Boolean.TRUE);
                        this.data.writeNow();
                    } catch (final ConfigurateException | IllegalStateException ignored) {
                        Essence.getWrappedLogger().warning("votes.yml could not restore the queued vote for "
                                + player.getName() + " on site " + siteId);
                    }
                    Essence.getWrappedLogger().log(Level.WARNING, "votes.yml refused to clear the queued vote for "
                            + player.getName() + " on site " + siteId + ", so it stays queued: "
                            + refused.getMessage(), refused);
                    break;
                }
            }
            final Site site = this.sites().get(siteId);
            if (site == null) {
                continue;
            }
            this.rewardNow(site, player.getName());
            granted.add(siteId);
        }
        return granted;
    }

    private List<String> pendingSites(final UUID id) {
        final CommentedConfigurationNode pending = this.data.getRootNode().node("pending", id.toString(), "sites");
        return new ArrayList<>(ConfigurateUtil.getKeys(pending));
    }

    /** Whether a player has votes waiting for their next join. */
    public List<String> pendingFor(final UUID id) {
        return id == null ? Collections.<String>emptyList() : this.pendingSites(id);
    }

    /**
     * Clears one player's vote record and queued votes, writing the file before the cleared record is served.
     *
     * @param id the player id
     * @throws IllegalStateException when {@code votes.yml} refuses the write
     */
    public void reset(final UUID id) {
        synchronized (this.writeLock) {
            try {
                this.data.getRootNode().node("players", id.toString()).set(null);
                this.data.getRootNode().node("pending", id.toString()).set(null);
                this.data.writeNow();
            } catch (final ConfigurateException refused) {
                throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
            }
        }
    }

    /**
     * Starts or stops the HTTP listener for the module state: it binds only when the module is on and the listener
     * is enabled in the config.
     *
     * @param moduleOn whether the voting module is enabled
     */
    public void setListenerActive(final boolean moduleOn) {
        if (!moduleOn || !this.isListenerEnabled()) {
            this.listener.stop();
            return;
        }
        final String host = this.listenerHost();
        final String token = this.listenerToken();
        if (!isLoopback(host) && !isUsableToken(token)) {
            Essence.getWrappedLogger().info("the vote listener stays down: host " + host
                    + " is not loopback and voting.listener.token is "
                    + (token == null || token.trim().isEmpty() ? "empty" : "a placeholder")
                    + "; set a real token or bind 127.0.0.1");
            this.listener.stop();
            return;
        }
        this.listener.start();
    }

    private static boolean isLoopback(final String host) {
        final String value = host == null ? "" : host.trim().toLowerCase(Locale.ENGLISH);
        return "127.0.0.1".equals(value) || "localhost".equals(value) || "::1".equals(value)
                || "[::1]".equals(value) || value.startsWith("127.");
    }

    private static boolean isUsableToken(final String token) {
        final String value = token == null ? "" : token.trim().toLowerCase(Locale.ENGLISH);
        return !value.isEmpty() && !PLACEHOLDER_TOKENS.contains(value);
    }

    /** Whether the HTTP listener is bound right now. */
    public boolean isListenerRunning() {
        return this.listener.isRunning();
    }

    /** The port the listener bound, or -1 when it is not bound. */
    public int listenerBoundPort() {
        return this.listener.port();
    }

    /** Frees the listener on shutdown. */
    public void shutdown() {
        this.listener.stop();
    }

    /** The site id matching a name in any case, or the input itself when none does. */
    public static String siteId(final String raw) {
        return raw == null ? "" : raw.toLowerCase(Locale.ENGLISH);
    }
}
