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
package dev.essence.core.events;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The random events store: event definitions and settings in {@code events.yml}, the air drops and meteors it
 * places and the scheduler that rolls for one.
 *
 * <p>An announcement is sent before the chest exists, the chest is placed only after the configured fall time and it is
 * removed again after the configured despawn time. Nothing here is written back to the file, so a refused write cannot
 * leave an event half-recorded.</p>
 */
public final class Events implements IConf {

    public static final String FILE_NAME = "events.yml";
    public static final int DEFAULT_INTERVAL_SECONDS = 300;
    public static final int DEFAULT_CHANCE_PERCENT = 25;
    public static final int DEFAULT_RADIUS = 200;
    public static final int DEFAULT_DESPAWN_SECONDS = 300;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, EssenceEvent> snapshot = Collections.emptyMap();
    private volatile int intervalSeconds = DEFAULT_INTERVAL_SECONDS;
    private volatile int chancePercent = DEFAULT_CHANCE_PERCENT;
    private volatile String worldName = "";
    private transient BukkitTask schedule;
    private transient int scheduledSeconds;
    private transient boolean active;

    public Events(final Essence ess) {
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
     * Parses {@code events.yml} into a candidate without touching the definitions the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the definitions the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        applySnapshot(candidate.snapshot);
        return counts;
    }

    private void apply(final CommentedConfigurationNode root) {
        applySnapshot(build(root));
    }

    private void applySnapshot(final Snapshot snapshot) {
        this.snapshot = snapshot.events;
        this.intervalSeconds = snapshot.intervalSeconds;
        this.chancePercent = snapshot.chancePercent;
        this.worldName = snapshot.world;
        // The roll was handed its period when it started, so a reloaded interval reaches it only by restarting it.
        // The comparison is against the period the running task was given, not the field a reload just wrote, and a
        // reload that left the interval alone leaves the pending roll where it is: the task waits a full interval
        // before its first run, so restarting it on any other edit would keep pushing the next roll back.
        if (this.active && this.scheduledSeconds != this.intervalSeconds) {
            stopTask();
            startTask();
        }
    }

    private Snapshot build(final CommentedConfigurationNode root) {
        final Map<String, EssenceEvent> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("events");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = section.node(key);
            final List<RewardEntry> rewards = new ArrayList<>();
            final CommentedConfigurationNode table = node.node("rewards");
            for (final String materialName : ConfigurateUtil.getKeys(table)) {
                final Material material = Material.matchMaterial(materialName);
                if (material == null) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": " + id + " names unknown material '" + materialName + "'");
                    continue;
                }
                final CommentedConfigurationNode reward = table.node(materialName);
                final int amount = reward.node("amount").getInt(1);
                final String range = reward.node("amount").getString("");
                final int min;
                final int max;
                if (range != null && range.contains("-")) {
                    final String[] parts = range.split("-", 2);
                    min = parseInt(parts[0], 1);
                    max = parseInt(parts[1], min);
                } else {
                    min = amount;
                    max = amount;
                }
                rewards.add(new RewardEntry(material, min, max, reward.node("weight").getInt(1)));
            }
            parsed.put(id, new EssenceEvent(id,
                    EssenceEvent.parseType(node.node("type").getString("airdrop")),
                    node.node("enabled").getBoolean(true),
                    node.node("permission").getString(""),
                    node.node("weight").getInt(1),
                    node.node("radius").getInt(DEFAULT_RADIUS),
                    node.node("fall-seconds").getInt(5),
                    node.node("despawn-seconds").getInt(DEFAULT_DESPAWN_SECONDS),
                    node.node("flare-message").getString(""),
                    rewards));
        }
        final CommentedConfigurationNode settings = root.node("settings");
        return new Snapshot(Collections.unmodifiableMap(parsed),
                Math.max(1, settings.node("interval-seconds").getInt(DEFAULT_INTERVAL_SECONDS)),
                Math.max(0, Math.min(100, settings.node("chance-percent").getInt(DEFAULT_CHANCE_PERCENT))),
                settings.node("world").getString(""));
    }

    private static int parseInt(final String text, final int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (final NumberFormatException notANumber) {
            return fallback;
        }
    }

    /**
     * The live configuration tree this store serves, for the read-only config browser.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    /** Every event definition, keyed by id, in file order. */
    public Map<String, EssenceEvent> events() {
        return this.snapshot;
    }

    /** The event under an id, or null when there is none. */
    public EssenceEvent get(final String id) {
        return id == null ? null : this.snapshot.get(id.toLowerCase(Locale.ENGLISH));
    }

    public int getIntervalSeconds() {
        return this.intervalSeconds;
    }

    public int getChancePercent() {
        return this.chancePercent;
    }

    /**
     * Starts an event now: announces it to the players allowed to see the flare, picks a landing spot and schedules the
     * chest for the event's fall time and its removal for its despawn time.
     *
     * @param id     the event id
     * @param random the source for the landing spot
     * @return where the event lands, or null when the event is unknown or no world is loaded
     */
    public Location start(final String id, final Random random) {
        final EssenceEvent event = get(id);
        if (event == null) {
            return null;
        }
        final World world = this.pickWorld();
        if (world == null) {
            return null;
        }
        final Location landing = randomLocation(world, event.getRadius(), random);
        announce(event, landing);
        if (event.getType() == EssenceEvent.Type.METEOR) {
            world.strikeLightningEffect(landing);
        }
        if (event.getFallSeconds() <= 0) {
            placeChest(event, landing, random);
        } else {
            this.ess.getServer().getScheduler().runTaskLater(this.ess,
                    () -> placeChest(event, landing, random), event.getFallSeconds() * 20L);
        }
        this.ess.getServer().getScheduler().runTaskLater(this.ess,
                () -> removeChest(landing), event.getDespawnSeconds() * 20L);
        return landing;
    }

    /**
     * Rolls the configured chance and, when it hits, starts one enabled event picked by weight.
     *
     * @param random the source for the chance roll and the pick
     * @return the event id that started, or null when the roll missed or nothing is enabled
     */
    public String rollAuto(final Random random) {
        if (random.nextInt(100) >= this.chancePercent) {
            return null;
        }
        final List<EssenceEvent> eligible = new ArrayList<>();
        int total = 0;
        for (final EssenceEvent event : this.snapshot.values()) {
            if (event.isEnabled() && event.getWeight() > 0) {
                eligible.add(event);
                total += event.getWeight();
            }
        }
        if (eligible.isEmpty()) {
            return null;
        }
        int pick = random.nextInt(total);
        for (final EssenceEvent event : eligible) {
            pick -= event.getWeight();
            if (pick < 0) {
                start(event.getId(), random);
                return event.getId();
            }
        }
        return null;
    }

    /**
     * Draws one reward from an event's table by weight.
     *
     * @param event the event
     * @param roll01 a value in [0, 1) selecting the row
     * @return the chosen reward, or null when the table is empty
     */
    public static RewardEntry pickReward(final EssenceEvent event, final double roll01) {
        int total = 0;
        for (final RewardEntry entry : event.getRewards()) {
            total += entry.getWeight();
        }
        if (total <= 0) {
            return null;
        }
        double point = Math.min(0.999999D, Math.max(0D, roll01)) * total;
        for (final RewardEntry entry : event.getRewards()) {
            point -= entry.getWeight();
            if (point < 0D) {
                return entry;
            }
        }
        return event.getRewards().get(event.getRewards().size() - 1);
    }

    /**
     * Turns the scheduler on or off with the module switch. Turning it on starts the repeating roll; turning it off
     * cancels it, so a disabled module never starts an event on its own.
     *
     * @param enabled whether the module is on
     */
    public void setTaskActive(final boolean enabled) {
        if (this.active == enabled) {
            return;
        }
        this.active = enabled;
        if (enabled) {
            startTask();
        } else {
            stopTask();
        }
    }

    /** Whether the scheduler is currently running. */
    public boolean isTaskActive() {
        return this.active;
    }

    /** Cancels the scheduler for plugin shutdown. */
    public void shutdown() {
        this.active = false;
        stopTask();
    }

    private void startTask() {
        if (this.schedule != null) {
            return;
        }
        this.scheduledSeconds = this.intervalSeconds;
        this.schedule = this.ess.getServer().getScheduler().runTaskTimer(this.ess,
                () -> rollAuto(new Random()), this.intervalSeconds * 20L, this.intervalSeconds * 20L);
    }

    private void stopTask() {
        if (this.schedule != null) {
            this.schedule.cancel();
            this.schedule = null;
        }
        this.scheduledSeconds = 0;
    }

    private World pickWorld() {
        if (!this.worldName.isEmpty()) {
            return this.ess.getServer().getWorld(this.worldName);
        }
        final List<World> worlds = this.ess.getServer().getWorlds();
        if (worlds.isEmpty()) {
            return null;
        }
        return worlds.get(new Random().nextInt(worlds.size()));
    }

    private static Location randomLocation(final World world, final int radius, final Random random) {
        final Location spawn = world.getSpawnLocation();
        final int dx = radius <= 0 ? 0 : random.nextInt(radius * 2 + 1) - radius;
        final int dz = radius <= 0 ? 0 : random.nextInt(radius * 2 + 1) - radius;
        final int x = spawn.getBlockX() + dx;
        final int z = spawn.getBlockZ() + dz;
        final int y = world.getHighestBlockYAt(x, z) + 1;
        return new Location(world, x, y, z);
    }

    private void announce(final EssenceEvent event, final Location landing) {
        final String text = FormatUtil.replaceFormat(event.getFlareMessage()
                .replace("{world}", landing.getWorld().getName())
                .replace("{x}", String.valueOf(landing.getBlockX()))
                .replace("{y}", String.valueOf(landing.getBlockY()))
                .replace("{z}", String.valueOf(landing.getBlockZ())));
        for (final Player player : this.ess.getServer().getOnlinePlayers()) {
            if (event.isOpen() || player.hasPermission(event.getPermission())) {
                player.sendMessage(text);
            }
        }
    }

    private void placeChest(final EssenceEvent event, final Location landing, final Random random) {
        final World world = landing.getWorld();
        if (world == null) {
            return;
        }
        final Block block = world.getBlockAt(landing);
        block.setType(Material.CHEST);
        if (!(block.getState() instanceof Chest)) {
            return;
        }
        final Inventory inventory = ((Chest) block.getState()).getBlockInventory();
        final int draws = Math.max(1, Math.min(3, event.getRewards().size()));
        for (int i = 0; i < draws; i++) {
            final RewardEntry reward = pickReward(event, random.nextDouble());
            if (reward != null) {
                inventory.addItem(reward.toStack(random.nextDouble()));
            }
        }
    }

    private static void removeChest(final Location landing) {
        final World world = landing.getWorld();
        if (world == null) {
            return;
        }
        final Block block = world.getBlockAt(landing);
        if (block.getType() == Material.CHEST) {
            block.setType(Material.AIR);
        }
    }

    /**
     * What a reload candidate carries: the parsed file and the definitions and settings read from it.
     */
    public static final class Candidate {

        private final transient CommentedConfigurationNode root;
        private final transient Snapshot snapshot;

        Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** The parsed settings and definitions a candidate holds. */
    static final class Snapshot {

        private final transient Map<String, EssenceEvent> events;
        private final transient int intervalSeconds;
        private final transient int chancePercent;
        private final transient String world;

        Snapshot(final Map<String, EssenceEvent> events, final int intervalSeconds, final int chancePercent,
                 final String world) {
            this.events = events;
            this.intervalSeconds = intervalSeconds;
            this.chancePercent = chancePercent;
            this.world = world == null ? "" : world;
        }
    }
}
