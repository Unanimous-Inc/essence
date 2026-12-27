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
package dev.essence.core.cmdstats;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.modules.CoreModule;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Per-command and per-player command usage counts in {@code cmdstats.yml}.
 *
 * <p>Counts are coalesced in memory while players run commands and written to the file on the flush the module's
 * {@code cmdstats.flush-seconds} schedules, and once more at shutdown. A flush writes the total the file does not hold
 * yet and clears the coalesced counts only after the write succeeded, so a refused write keeps every run counted for
 * the next flush.</p>
 */
public final class CmdStats implements IConf {

    public static final String FILE_NAME = "cmdstats.yml";
    public static final int DEFAULT_FLUSH_SECONDS = 300;

    private final Essence ess;
    private final EssenceConfiguration config;
    private final Object lock = new Object();
    private volatile Map<String, Long> writtenCommands = Collections.emptyMap();
    private volatile Map<UUID, Map<String, Long>> writtenPlayers = Collections.emptyMap();
    private final Map<String, Long> pendingCommands = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Long>> pendingPlayers = new LinkedHashMap<>();
    private BukkitTask flushTask;

    /**
     * Loads the counts from {@code cmdstats.yml}, creating the shipped file on first run.
     *
     * @param ess the plugin
     */
    public CmdStats(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/cmdstats.yml");
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        final CommentedConfigurationNode root = this.config.getRootNode();
        synchronized (this.lock) {
            this.writtenCommands = parseCommands(root);
            this.writtenPlayers = parsePlayers(root);
        }
    }

    /**
     * Parses {@code cmdstats.yml} into a candidate without touching the served counts or the pending ones.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, parseCommands(root), parsePlayers(root));
    }

    /**
     * Makes a candidate this store already parsed the served counts.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        synchronized (this.lock) {
            this.writtenCommands = candidate.commands;
            this.writtenPlayers = candidate.players;
        }
        return counts;
    }

    private static Map<String, Long> parseCommands(final CommentedConfigurationNode root) {
        final Map<String, Long> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("commands");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final long count = section.node(key).getLong(0L);
            if (count > 0L) {
                parsed.put(key.toLowerCase(Locale.ENGLISH), Long.valueOf(count));
            }
        }
        return Collections.unmodifiableMap(parsed);
    }

    private static Map<UUID, Map<String, Long>> parsePlayers(final CommentedConfigurationNode root) {
        final Map<UUID, Map<String, Long>> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("players");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final UUID player;
            try {
                player = UUID.fromString(key);
            } catch (final IllegalArgumentException refused) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": player '" + key + "' is not a UUID and is ignored");
                continue;
            }
            final Map<String, Long> perCommand = new LinkedHashMap<>();
            final CommentedConfigurationNode playerNode = section.node(key);
            for (final String command : ConfigurateUtil.getKeys(playerNode)) {
                final long count = playerNode.node(command).getLong(0L);
                if (count > 0L) {
                    perCommand.put(command.toLowerCase(Locale.ENGLISH), Long.valueOf(count));
                }
            }
            if (!perCommand.isEmpty()) {
                parsed.put(player, Collections.unmodifiableMap(perCommand));
            }
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * Counts one run of a command, coalesced in memory until the next flush.
     *
     * <p>A run is ignored while the cmdstats module is off and for the commands {@code cmdstats.excluded} names, so a
     * server that turns the module back on keeps whatever it counted before and never counts the commands it asked
     * to skip.</p>
     *
     * @param command the command name as the dispatcher resolved it
     * @param player the player who ran it, or null for the console and command blocks
     */
    public void record(final String command, final UUID player) {
        if (command == null) {
            return;
        }
        final String name = command.toLowerCase(Locale.ENGLISH);
        if (!this.ess.getModules().isEnabled(CoreModule.CMDSTATS) || excluded(name)) {
            return;
        }
        synchronized (this.lock) {
            this.pendingCommands.put(name, Long.valueOf(totalAt(this.pendingCommands, name) + 1L));
            if (player != null) {
                Map<String, Long> perCommand = this.pendingPlayers.get(player);
                if (perCommand == null) {
                    perCommand = new LinkedHashMap<>();
                    this.pendingPlayers.put(player, perCommand);
                }
                perCommand.put(name, Long.valueOf(totalAt(perCommand, name) + 1L));
            }
        }
    }

    private static long totalAt(final Map<String, Long> counts, final String name) {
        final Long count = counts.get(name);
        return count == null ? 0L : count.longValue();
    }

    private boolean excluded(final String name) {
        final EssenceConfiguration settings = ((Settings) this.ess.getSettings()).getConfig();
        final List<String> excluded = settings.getList("cmdstats.excluded", String.class);
        if (excluded == null) {
            return false;
        }
        for (final String entry : excluded) {
            if (entry != null && entry.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Flushes the coalesced counts into {@code cmdstats.yml}.
     *
     * <p>A flush with nothing pending writes nothing. The pending counts are cleared only after the file accepted the
     * write; a refused write restores the previous file contents in memory and throws, leaving every count for the
     * next flush.</p>
     *
     * @return true when the file was written, false when there was nothing to write
     * @throws IllegalStateException when the file refused the write; the pending counts are kept
     */
    public boolean flush() {
        synchronized (this.lock) {
            if (this.pendingCommands.isEmpty() && this.pendingPlayers.isEmpty()) {
                return false;
            }
            final Map<String, Long> mergedCommands = new LinkedHashMap<>(this.writtenCommands);
            for (final Map.Entry<String, Long> entry : this.pendingCommands.entrySet()) {
                mergedCommands.put(entry.getKey(), Long.valueOf(totalAt(mergedCommands, entry.getKey()) + entry.getValue().longValue()));
            }
            final Map<UUID, Map<String, Long>> mergedPlayers = new LinkedHashMap<>();
            for (final Map.Entry<UUID, Map<String, Long>> entry : this.writtenPlayers.entrySet()) {
                mergedPlayers.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
            }
            for (final Map.Entry<UUID, Map<String, Long>> entry : this.pendingPlayers.entrySet()) {
                Map<String, Long> perCommand = mergedPlayers.get(entry.getKey());
                if (perCommand == null) {
                    perCommand = new LinkedHashMap<>();
                    mergedPlayers.put(entry.getKey(), perCommand);
                }
                for (final Map.Entry<String, Long> count : entry.getValue().entrySet()) {
                    perCommand.put(count.getKey(), Long.valueOf(totalAt(perCommand, count.getKey()) + count.getValue().longValue()));
                }
            }
            final CommentedConfigurationNode root = this.config.getRootNode();
            final CommentedConfigurationNode backup = root.copy();
            writeCommands(root, mergedCommands);
            writePlayers(root, mergedPlayers);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                root.from(backup);
                throw new IllegalStateException(FILE_NAME + " refused the command-count flush: " + refused.getMessage(), refused);
            }
            this.writtenCommands = Collections.unmodifiableMap(mergedCommands);
            final Map<UUID, Map<String, Long>> written = new LinkedHashMap<>();
            for (final Map.Entry<UUID, Map<String, Long>> entry : mergedPlayers.entrySet()) {
                written.put(entry.getKey(), Collections.unmodifiableMap(entry.getValue()));
            }
            this.writtenPlayers = Collections.unmodifiableMap(written);
            this.pendingCommands.clear();
            this.pendingPlayers.clear();
            return true;
        }
    }

    private static void writeCommands(final CommentedConfigurationNode root, final Map<String, Long> counts) {
        final CommentedConfigurationNode section = root.node("commands");
        for (final String key : new ArrayList<>(ConfigurateUtil.getKeys(section))) {
            section.node(key).raw(null);
        }
        for (final Map.Entry<String, Long> entry : counts.entrySet()) {
            section.node(entry.getKey()).raw(entry.getValue());
        }
    }

    private static void writePlayers(final CommentedConfigurationNode root, final Map<UUID, Map<String, Long>> counts) {
        final CommentedConfigurationNode section = root.node("players");
        for (final String key : new ArrayList<>(ConfigurateUtil.getKeys(section))) {
            section.node(key).raw(null);
        }
        for (final Map.Entry<UUID, Map<String, Long>> entry : counts.entrySet()) {
            final CommentedConfigurationNode playerNode = section.node(entry.getKey().toString());
            for (final Map.Entry<String, Long> count : entry.getValue().entrySet()) {
                playerNode.node(count.getKey()).raw(count.getValue());
            }
        }
    }

    /**
     * The counted runs of one command, including the runs still waiting for a flush.
     *
     * @param command the command name
     * @return the run count
     */
    public long commandUses(final String command) {
        if (command == null) {
            return 0L;
        }
        final String name = command.toLowerCase(Locale.ENGLISH);
        synchronized (this.lock) {
            return totalAt(this.writtenCommands, name) + totalAt(this.pendingCommands, name);
        }
    }

    /**
     * One player's counted runs of one command, including the runs still waiting for a flush.
     *
     * @param player the player
     * @param command the command name
     * @return the run count
     */
    public long playerUses(final UUID player, final String command) {
        if (player == null || command == null) {
            return 0L;
        }
        final String name = command.toLowerCase(Locale.ENGLISH);
        synchronized (this.lock) {
            long total = 0L;
            final Map<String, Long> written = this.writtenPlayers.get(player);
            if (written != null) {
                total += totalAt(written, name);
            }
            final Map<String, Long> pending = this.pendingPlayers.get(player);
            if (pending != null) {
                total += totalAt(pending, name);
            }
            return total;
        }
    }

    /**
     * Every counted command with its run count, most used first.
     *
     * @return the commands in descending order of use
     */
    public List<Map.Entry<String, Long>> ranked() {
        final Map<String, Long> all = new LinkedHashMap<>();
        synchronized (this.lock) {
            for (final Map.Entry<String, Long> entry : this.writtenCommands.entrySet()) {
                all.put(entry.getKey(), entry.getValue());
            }
            for (final Map.Entry<String, Long> entry : this.pendingCommands.entrySet()) {
                all.put(entry.getKey(), Long.valueOf(totalAt(all, entry.getKey()) + entry.getValue().longValue()));
            }
        }
        final List<Map.Entry<String, Long>> ranked = new ArrayList<>(all.entrySet());
        ranked.sort(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey));
        return ranked;
    }

    /**
     * Starts or stops the flush task for the {@code modules.cmdstats.enabled} switch.
     *
     * @param active whether the module is on
     */
    public void setTaskActive(final boolean active) {
        stopTask();
        if (!active) {
            return;
        }
        final int seconds = ((Settings) this.ess.getSettings()).getConfig().getInt("cmdstats.flush-seconds", DEFAULT_FLUSH_SECONDS);
        if (seconds <= 0) {
            return;
        }
        final long interval = seconds * 20L;
        this.flushTask = this.ess.getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                try {
                    flush();
                } catch (final IllegalStateException refused) {
                    Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
                }
            }
        }, interval, interval);
    }

    /**
     * Stops the flush task and writes the coalesced counts, so a shutdown loses no run.
     */
    public void shutdown() {
        stopTask();
        try {
            flush();
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    private void stopTask() {
        if (this.flushTask != null) {
            this.flushTask.cancel();
            this.flushTask = null;
        }
    }

    /** A parsed {@code cmdstats.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Map<String, Long> commands;
        private final Map<UUID, Map<String, Long>> players;

        Candidate(final CommentedConfigurationNode root, final Map<String, Long> commands, final Map<UUID, Map<String, Long>> players) {
            this.root = root;
            this.commands = commands;
            this.players = players;
        }
    }
}
