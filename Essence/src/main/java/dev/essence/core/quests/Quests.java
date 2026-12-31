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
package dev.essence.core.quests;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.modules.CoreModule;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The quests and achievements store: definitions from {@code quests.yml} and each player's progress in
 * {@code quest-data.yml}.
 *
 * <p>A recorded objective writes the new progress before the reward is paid and before anything is said about it. A
 * refused write restores the root node and throws, so a quest is never completed on paper only. When the reward
 * cannot be paid the record goes back to what it was before the completion, so a failed payout does not cost the
 * player the progress they had.</p>
 *
 * <p>The progress snapshot is published with one assignment, so a reader that took the previous one never sees a
 * half-updated entry.</p>
 */
public final class Quests implements IConf {

    public static final String FILE_NAME = "quests.yml";
    public static final String DATA_FILE_NAME = "quest-data.yml";
    public static final double DEFAULT_RADIUS = 3.0D;
    /** The permission a player needs to hear about another player's unlocked achievement. */
    public static final String NOTIFY_NODE = "essence.quests.notify";

    private final Essence ess;
    private final EssenceConfiguration definitionsConfig;
    private final EssenceConfiguration dataConfig;
    /** The definitions being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Definitions definitions = Definitions.empty();
    /** The progress being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two objectives recorded at once cannot lose one another. */
    private final Object writeLock = new Object();

    /**
     * Loads the definitions from {@code quests.yml} and the progress from {@code quest-data.yml} in the plugin data
     * folder.
     *
     * @param ess the plugin
     */
    public Quests(final Essence ess) {
        this.ess = ess;
        this.definitionsConfig = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        this.dataConfig = new EssenceConfiguration(new File(ess.getDataFolder(), DATA_FILE_NAME));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.definitionsConfig.load();
        this.dataConfig.load();
        this.definitions = buildDefinitions(this.definitionsConfig.getRootNode());
        this.snapshot = buildProgress(this.dataConfig.getRootNode());
    }

    /**
     * Parses {@code quests.yml} into a candidate without touching the definitions the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.definitionsConfig.readCandidateOrEmpty();
        return new Candidate(root, buildDefinitions(root));
    }

    /**
     * Makes a candidate this store already parsed the definitions the plugin serves, with one assignment so a reader
     * that took the previous set never sees a half-built one.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.definitionsConfig.getRootNode(), candidate.root);
        this.definitionsConfig.swap(candidate.root);
        this.definitions = candidate.definitions;
        return counts;
    }

    private static Definitions buildDefinitions(final CommentedConfigurationNode root) {
        final Map<String, Quest> byId = new LinkedHashMap<>();
        final List<Quest> ordered = new ArrayList<>();
        parseSection(root.node("quests"), Quest.Kind.QUEST, byId, ordered);
        parseSection(root.node("achievements"), Quest.Kind.ACHIEVEMENT, byId, ordered);
        return new Definitions(ordered, byId);
    }

    private static void parseSection(final CommentedConfigurationNode section, final Quest.Kind kind,
                                     final Map<String, Quest> byId, final List<Quest> ordered) {
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            if (byId.containsKey(id)) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": '" + id + "' is defined more than once; the later entry"
                        + " is ignored");
                continue;
            }
            final Quest quest = parseQuest(id, kind, section.node(key));
            if (quest == null) {
                continue;
            }
            byId.put(id, quest);
            ordered.add(quest);
        }
    }

    private static Quest parseQuest(final String id, final Quest.Kind kind, final CommentedConfigurationNode node) {
        final String name = node.node("name").getString(id);
        final String description = node.node("description").getString("");
        final String rawObjective = node.node("objective").getString("");
        final Quest.Objective objective = Quest.Objective.parse(rawObjective);
        if (objective == null) {
            Essence.getWrappedLogger().warning(FILE_NAME + ": '" + id + "' has no known objective '" + rawObjective
                    + "' (use break-block, kill-mob or reach-place); that entry is ignored");
            return null;
        }
        String target = "";
        String world = null;
        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        double radius = 0.0D;
        int amount = Math.max(1, node.node("amount").getInt(1));
        if (objective == Quest.Objective.BREAK_BLOCK) {
            final String rawMaterial = node.node("material").getString("");
            final Material material = rawMaterial == null ? null : Material.matchMaterial(rawMaterial);
            if (material == null) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": '" + id + "' names no known material '"
                        + rawMaterial + "'; that entry is ignored");
                return null;
            }
            target = material.name();
        } else if (objective == Quest.Objective.KILL_MOB) {
            final String rawMob = node.node("mob").getString("");
            EntityType type = null;
            try {
                type = rawMob == null ? null : EntityType.valueOf(rawMob.trim().toUpperCase(Locale.ENGLISH));
            } catch (final IllegalArgumentException unknownMob) {
                type = null;
            }
            if (type == null) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": '" + id + "' names no known mob '" + rawMob
                        + "'; that entry is ignored");
                return null;
            }
            target = type.name();
        } else {
            world = node.node("world").getString("");
            if (world == null || world.isEmpty()) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": '" + id + "' has a reach-place objective without a"
                        + " world; that entry is ignored");
                return null;
            }
            x = node.node("x").getDouble(0.0D);
            y = node.node("y").getDouble(0.0D);
            z = node.node("z").getDouble(0.0D);
            radius = Math.max(0.5D, node.node("radius").getDouble(DEFAULT_RADIUS));
            amount = 1;
        }
        final double reward = Math.max(0.0D, node.node("reward", "money").getDouble(0.0D));
        return new Quest(kind, id, name == null ? id : name, description == null ? "" : description, objective, target,
                amount, world, x, y, z, radius, BigDecimal.valueOf(reward));
    }

    private static Snapshot buildProgress(final CommentedConfigurationNode root) {
        final Map<UUID, ProgressEntry> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("players");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final UUID id;
            try {
                id = UUID.fromString(key);
            } catch (final IllegalArgumentException notAUuid) {
                Essence.getWrappedLogger().warning(DATA_FILE_NAME + ": '" + key + "' is not a player UUID; that entry"
                        + " is ignored");
                continue;
            }
            final CommentedConfigurationNode node = section.node(key);
            final String name = node.node("name").getString("");
            final Map<String, Integer> progress = new LinkedHashMap<>();
            for (final String questId : ConfigurateUtil.getKeys(node.node("progress"))) {
                final String normalised = questId.toLowerCase(Locale.ENGLISH);
                progress.put(normalised, Math.max(0, node.node("progress", questId).getInt(0)));
            }
            final Set<String> completed = new LinkedHashSet<>();
            for (final String questId : ConfigurateUtil.getKeys(node.node("completed"))) {
                if (node.node("completed", questId).getBoolean(false)) {
                    completed.add(questId.toLowerCase(Locale.ENGLISH));
                }
            }
            parsed.put(id, new ProgressEntry(name == null ? "" : name, progress, completed));
        }
        return new Snapshot(Collections.unmodifiableMap(parsed));
    }

    /**
     * Every quest definition, in file order without the achievements.
     *
     * @return the quests
     */
    public List<Quest> quests() {
        return this.definitions.quests();
    }

    /**
     * Every achievement definition, in file order.
     *
     * @return the achievements
     */
    public List<Quest> achievements() {
        return this.definitions.achievements();
    }

    /**
     * Every definition, quests first then achievements, in file order.
     *
     * @return all definitions
     */
    public List<Quest> all() {
        return this.definitions.all();
    }

    /**
     * One definition by id, ignoring case.
     *
     * @param id the definition id
     * @return the definition, or null when none has that id
     */
    public Quest get(final String id) {
        return this.definitions.get(id);
    }

    /**
     * How far a player has advanced on a definition, capped at its amount.
     *
     * @param id the player's UUID
     * @param quest the definition
     * @return the recorded progress
     */
    public int progress(final UUID id, final Quest quest) {
        if (quest == null) {
            return 0;
        }
        final ProgressEntry entry = this.snapshot.get(id);
        if (entry == null) {
            return 0;
        }
        if (entry.completed.contains(quest.getId())) {
            return quest.getAmount();
        }
        final Integer value = entry.progress.get(quest.getId());
        return value == null ? 0 : Math.min(value, quest.getAmount());
    }

    /**
     * Whether a player has completed a definition.
     *
     * @param id the player's UUID
     * @param questId the definition id
     * @return true when the definition is recorded as completed
     */
    public boolean isCompleted(final UUID id, final String questId) {
        final ProgressEntry entry = this.snapshot.get(id);
        return entry != null && questId != null && entry.completed.contains(questId.toLowerCase(Locale.ENGLISH));
    }

    /**
     * How many definitions of one kind a player has completed.
     *
     * @param id the player's UUID
     * @param kind the kind to count
     * @return the completed definitions of that kind
     */
    public int completedCount(final UUID id, final Quest.Kind kind) {
        final ProgressEntry entry = this.snapshot.get(id);
        if (entry == null || entry.completed.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (final Quest quest : this.definitions.all()) {
            if (quest.getKind() == kind && entry.completed.contains(quest.getId())) {
                count++;
            }
        }
        return count;
    }

    /**
     * Records a block broken by a player against every matching break-block definition, then pays what completed.
     *
     * @param player the player who broke the block
     * @param material the material of the block
     * @throws IllegalStateException if {@code quest-data.yml} refused the write, naming the refusal
     */
    public void handleBreak(final Player player, final Material material) {
        if (!this.enabled() || player == null || material == null) {
            return;
        }
        final List<Quest> matching = new ArrayList<>();
        for (final Quest quest : this.definitions.all()) {
            if (quest.matchesBreak(material)) {
                matching.add(quest);
            }
        }
        this.deliver(player, this.apply(player, matching));
    }

    /**
     * Records a mob killed by a player against every matching kill-mob definition, then pays what completed.
     *
     * @param player the player who made the kill
     * @param type the dead entity's type
     * @throws IllegalStateException if {@code quest-data.yml} refused the write, naming the refusal
     */
    public void handleKill(final Player player, final EntityType type) {
        if (!this.enabled() || player == null || type == null) {
            return;
        }
        final List<Quest> matching = new ArrayList<>();
        for (final Quest quest : this.definitions.all()) {
            if (quest.matchesKill(type)) {
                matching.add(quest);
            }
        }
        this.deliver(player, this.apply(player, matching));
    }

    /**
     * Records a player standing at a location against every reach-place definition it is inside, then pays what
     * completed.
     *
     * @param player the player who moved
     * @param location where the player now is
     * @throws IllegalStateException if {@code quest-data.yml} refused the write, naming the refusal
     */
    public void handleMove(final Player player, final Location location) {
        if (!this.enabled() || player == null || location == null) {
            return;
        }
        final List<Quest> matching = new ArrayList<>();
        for (final Quest quest : this.definitions.all()) {
            if (quest.matchesPlace(location)) {
                matching.add(quest);
            }
        }
        this.deliver(player, this.apply(player, matching));
    }

    private List<Completion> apply(final Player player, final List<Quest> matching) {
        if (matching.isEmpty()) {
            return Collections.emptyList();
        }
        synchronized (this.writeLock) {
            final UUID id = player.getUniqueId();
            final Snapshot current = this.snapshot;
            final ProgressEntry previous = current.get(id);
            final Map<String, Integer> progress = new LinkedHashMap<>();
            final Set<String> completed = new LinkedHashSet<>();
            if (previous != null) {
                progress.putAll(previous.progress);
                completed.addAll(previous.completed);
            }
            final List<Completion> completions = new ArrayList<>();
            boolean changed = false;
            for (final Quest quest : matching) {
                if (completed.contains(quest.getId())) {
                    continue;
                }
                final Integer recorded = progress.get(quest.getId());
                final int before = recorded == null ? 0 : recorded;
                final int after = Math.min(quest.getAmount(), before + 1);
                progress.put(quest.getId(), after);
                changed = true;
                if (after >= quest.getAmount()) {
                    completed.add(quest.getId());
                    completions.add(new Completion(quest, previous));
                }
            }
            if (!changed) {
                return Collections.emptyList();
            }
            final String name = player.getName() == null ? "" : player.getName();
            final ProgressEntry updated = new ProgressEntry(name, progress, completed);
            this.write(id, updated);
            this.snapshot = current.with(id, updated);
            return completions;
        }
    }

    private void deliver(final Player player, final List<Completion> completions) {
        if (completions.isEmpty()) {
            return;
        }
        final User user = this.ess.getUser(player);
        if (user == null) {
            return;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (final Completion completion : completions) {
            total = total.add(completion.quest.getReward());
        }
        if (total.signum() > 0) {
            try {
                user.giveMoney(total);
            } catch (final MaxMoneyException refused) {
                this.putBack(player, completions, user, refused);
                return;
            } catch (final RuntimeException failed) {
                this.putBack(player, completions, user, failed);
                return;
            }
        }
        for (final Completion completion : completions) {
            this.announce(player, user, completion.quest);
        }
    }

    private void putBack(final Player player, final List<Completion> completions, final User user,
                         final Throwable cause) {
        Essence.getWrappedLogger().log(Level.WARNING, "the reward for " + player.getName()
                + "'s completed quest could not be paid, so the progress was put back: " + cause.getMessage(), cause);
        this.revert(player.getUniqueId(), completions.get(0).previous);
        for (final Completion completion : completions) {
            user.sendTl("questsRewardFailed", completion.quest.getName());
        }
    }

    private void revert(final UUID id, final ProgressEntry previous) {
        synchronized (this.writeLock) {
            try {
                final Snapshot current = this.snapshot;
                this.write(id, previous);
                this.snapshot = previous == null ? current.without(id) : current.with(id, previous);
            } catch (final RuntimeException refused) {
                Essence.getWrappedLogger().log(Level.SEVERE, DATA_FILE_NAME + " refused to put back " + id
                        + "'s quest progress after an unpaid reward: " + refused.getMessage(), refused);
            }
        }
    }

    private void announce(final Player player, final User user, final Quest quest) {
        final BigDecimal reward = quest.getReward();
        final boolean paid = reward.signum() > 0;
        if (quest.getKind() == Quest.Kind.QUEST) {
            if (paid) {
                user.sendTl("questsCompleted", quest.getName(), reward.stripTrailingZeros().toPlainString());
            } else {
                user.sendTl("questsCompletedNoReward", quest.getName());
            }
            return;
        }
        if (paid) {
            user.sendTl("achievementsUnlocked", quest.getName(), reward.stripTrailingZeros().toPlainString());
        } else {
            user.sendTl("achievementsUnlockedNoReward", quest.getName());
        }
        if (!this.announceAchievements()) {
            return;
        }
        for (final Player online : Bukkit.getOnlinePlayers()) {
            if (online.getUniqueId().equals(player.getUniqueId())) {
                continue;
            }
            final User other = this.ess.getUser(online);
            if (other == null || !other.isAuthorized(NOTIFY_NODE)) {
                continue;
            }
            other.sendTl("achievementsBroadcast", quest.getName(), player.getName());
        }
    }

    private void write(final UUID id, final ProgressEntry entry) {
        final CommentedConfigurationNode stored = this.dataConfig.getRootNode().copy();
        final String path = "players." + id;
        this.dataConfig.removeProperty(path);
        if (entry != null) {
            this.dataConfig.setProperty(path + ".name", entry.name);
            for (final Map.Entry<String, Integer> item : entry.progress.entrySet()) {
                this.dataConfig.setProperty(path + ".progress." + item.getKey(), item.getValue());
            }
            for (final String done : entry.completed) {
                this.dataConfig.setProperty(path + ".completed." + done, true);
            }
        }
        try {
            this.dataConfig.writeNow();
        } catch (final ConfigurateException refused) {
            this.dataConfig.getRootNode().from(stored);
            throw new IllegalStateException(DATA_FILE_NAME + " refused the write of " + id
                    + "'s quest progress: " + refused.getMessage(), refused);
        }
    }

    /**
     * Clears a player's quest and achievement progress, writing the removal to {@code quest-data.yml} before
     * returning.
     *
     * @param id the player's UUID
     * @throws IllegalStateException if {@code quest-data.yml} refused the write, naming the refusal
     */
    public void reset(final UUID id) {
        if (id == null) {
            return;
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            this.write(id, null);
            this.snapshot = current.without(id);
        }
    }

    /**
     * Whether an unlocked achievement is announced to other players holding {@value #NOTIFY_NODE}, from
     * {@code quests.announce-achievements}.
     *
     * @return true when other holders of the node are told
     */
    public boolean announceAchievements() {
        return this.config().getBoolean("quests.announce-achievements", true);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    private boolean enabled() {
        return this.ess.getModules().isEnabled(CoreModule.QUESTS);
    }

    /**
     * Resolves the quest placeholders PlaceholderAPI asks for: {@code quests_completed}, {@code quests_total},
     * {@code quests_progress_<id>}, {@code achievements_completed}, {@code achievements_total},
     * {@code achievements_progress_<id>} and {@code achievements_<id>}.
     *
     * @param id the player's UUID
     * @param identifier the identifier after {@code %essence_}
     * @return the answer, or null when the identifier is not one of this module's placeholders
     */
    public String placeholder(final UUID id, final String identifier) {
        if (identifier == null) {
            return null;
        }
        final String key = identifier.toLowerCase(Locale.ENGLISH);
        if (!this.enabled()) {
            return null;
        }
        if ("quests_completed".equals(key)) {
            return String.valueOf(this.completedCount(id, Quest.Kind.QUEST));
        }
        if ("quests_total".equals(key)) {
            return String.valueOf(this.quests().size());
        }
        if ("achievements_completed".equals(key)) {
            return String.valueOf(this.completedCount(id, Quest.Kind.ACHIEVEMENT));
        }
        if ("achievements_total".equals(key)) {
            return String.valueOf(this.achievements().size());
        }
        if (key.startsWith("quests_progress_")) {
            final Quest quest = this.get(key.substring("quests_progress_".length()));
            return quest == null || quest.getKind() != Quest.Kind.QUEST ? "0" : String.valueOf(this.progress(id, quest));
        }
        if (key.startsWith("achievements_progress_")) {
            final Quest exact = this.get(key.substring("achievements_".length()));
            if (exact != null && exact.getKind() == Quest.Kind.ACHIEVEMENT) {
                return this.isCompleted(id, exact.getId()) ? "true" : "false";
            }
            final Quest quest = this.get(key.substring("achievements_progress_".length()));
            return quest == null || quest.getKind() != Quest.Kind.ACHIEVEMENT
                    ? "0" : String.valueOf(this.progress(id, quest));
        }
        if (key.startsWith("achievements_")) {
            final Quest quest = this.get(key.substring("achievements_".length()));
            if (quest != null && quest.getKind() == Quest.Kind.ACHIEVEMENT) {
                return this.isCompleted(id, quest.getId()) ? "true" : "false";
            }
        }
        return null;
    }

    /** One parsed set of definitions, published whole on a reload. */
    public static final class Definitions {
        private final List<Quest> all;
        private final List<Quest> quests;
        private final List<Quest> achievements;
        private final Map<String, Quest> byId;

        Definitions(final List<Quest> all, final Map<String, Quest> byId) {
            this.all = Collections.unmodifiableList(new ArrayList<>(all));
            final List<Quest> questList = new ArrayList<>();
            final List<Quest> achievementList = new ArrayList<>();
            for (final Quest quest : all) {
                if (quest.getKind() == Quest.Kind.QUEST) {
                    questList.add(quest);
                } else {
                    achievementList.add(quest);
                }
            }
            this.quests = Collections.unmodifiableList(questList);
            this.achievements = Collections.unmodifiableList(achievementList);
            this.byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
        }

        static Definitions empty() {
            return new Definitions(Collections.<Quest>emptyList(), Collections.<String, Quest>emptyMap());
        }

        /**
         * Every definition, quests first then achievements.
         *
         * @return the definitions
         */
        public List<Quest> all() {
            return this.all;
        }

        /**
         * The quest definitions.
         *
         * @return the quests
         */
        public List<Quest> quests() {
            return this.quests;
        }

        /**
         * The achievement definitions.
         *
         * @return the achievements
         */
        public List<Quest> achievements() {
            return this.achievements;
        }

        /**
         * One definition by id.
         *
         * @param id the definition id, in any case
         * @return the definition, or null
         */
        public Quest get(final String id) {
            return id == null ? null : this.byId.get(id.toLowerCase(Locale.ENGLISH));
        }
    }

    /** One player's quest progress at a single moment. */
    static final class ProgressEntry {
        private final String name;
        private final Map<String, Integer> progress;
        private final Set<String> completed;

        ProgressEntry(final String name, final Map<String, Integer> progress, final Set<String> completed) {
            this.name = name;
            this.progress = Collections.unmodifiableMap(new LinkedHashMap<>(progress));
            this.completed = Collections.unmodifiableSet(new LinkedHashSet<>(completed));
        }
    }

    /** A definition that just completed, with the progress entry to put back if its reward is refused. */
    private static final class Completion {
        private final Quest quest;
        private final ProgressEntry previous;

        private Completion(final Quest quest, final ProgressEntry previous) {
            this.quest = quest;
            this.previous = previous;
        }
    }

    private static final class Snapshot {
        private final Map<UUID, ProgressEntry> players;

        private Snapshot(final Map<UUID, ProgressEntry> players) {
            this.players = players;
        }

        static Snapshot empty() {
            return new Snapshot(Collections.<UUID, ProgressEntry>emptyMap());
        }

        ProgressEntry get(final UUID id) {
            return id == null ? null : this.players.get(id);
        }

        Snapshot with(final UUID id, final ProgressEntry entry) {
            final Map<UUID, ProgressEntry> updated = new LinkedHashMap<>(this.players);
            updated.put(id, entry);
            return new Snapshot(Collections.unmodifiableMap(updated));
        }

        Snapshot without(final UUID id) {
            if (!this.players.containsKey(id)) {
                return this;
            }
            final Map<UUID, ProgressEntry> updated = new LinkedHashMap<>(this.players);
            updated.remove(id);
            return new Snapshot(Collections.unmodifiableMap(updated));
        }
    }

    /** A parsed {@code quests.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Definitions definitions;

        Candidate(final CommentedConfigurationNode root, final Definitions definitions) {
            this.root = root;
            this.definitions = definitions;
        }
    }
}
