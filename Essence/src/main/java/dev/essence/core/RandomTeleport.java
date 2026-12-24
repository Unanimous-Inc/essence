package dev.essence.core;

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigNodes;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.utils.LocationUtil;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.TranslatableException;
import io.papermc.lib.PaperLib;
import dev.essence.legacy.provider.BiomeKeyProvider;
import dev.essence.legacy.provider.BiomeNameProvider;
import dev.essence.legacy.provider.WorldInfoProvider;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;

public class RandomTeleport implements IConf {
    private static final Random RANDOM = new Random();
    private static final int HIGHEST_BLOCK_Y_OFFSET = VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_15_R01) ? 1 : 0;
    private final IEssence ess;
    private final EssenceConfiguration config;
    /** The settings being served, parsed whole by a swap and published with one assignment. */
    private volatile Settings settings = Settings.EMPTY;
    /** The locations cached for this run, dropped wholesale so a reload never hands out a half-cleared cache. */
    private volatile Caches caches = new Caches();
    private WorldInfoProvider worldInfoProvider;

    public RandomTeleport(final IEssence essence) {
        this.ess = essence;
        config = new EssenceConfiguration(new File(essence.getDataFolder(), "tpr.yml"), "/tpr.yml",
                "Configuration for the random teleport command.\nUse the /settpr command in-game to set random teleport locations.");
    }

    public EssenceConfiguration getConfig() {
        return config;
    }

    @Override
    public void reloadConfig() {
        this.worldInfoProvider = this.ess.provider(WorldInfoProvider.class);
        this.config.load();
        this.settings = parse(this.config.getRootNode());
        this.caches = new Caches();
    }

    /** Parses a node into the settings one swap publishes, copying it so a later edit cannot change a published set. */
    private static Settings parse(final CommentedConfigurationNode root) {
        final Set<String> excluded = new HashSet<>();
        for (final String key : strings(root.node("excluded-biomes"))) {
            excluded.add(key.toLowerCase());
        }
        final CommentedConfigurationNode snapshot = root.copy();
        return new Settings(snapshot,
                snapshot.node("find-attempts").getInt(10),
                snapshot.node("cache-threshold").getInt(10),
                string(snapshot.node("default-location"), "{world}"),
                snapshot.node("per-location-permission").getBoolean(false),
                Collections.unmodifiableSet(excluded));
    }

    private static List<String> strings(final CommentedConfigurationNode node) {
        try {
            final List<String> list = node.getList(String.class);
            return list == null ? Collections.<String>emptyList() : list;
        } catch (final SerializationException notText) {
            return Collections.emptyList();
        }
    }

    private static String string(final CommentedConfigurationNode node, final String def) {
        if (node.virtual()) {
            return def;
        }
        final String value = node.getString();
        return value == null ? def : value;
    }

    private static CommentedConfigurationNode node(final Settings settings, final String path) {
        return settings.root == null ? null : settings.root.node(path.split("\\."));
    }

    private static double number(final CommentedConfigurationNode node, final double def) {
        return node == null || node.virtual() ? def : node.getDouble(def);
    }

    private static LazyLocation location(final Settings settings, final String path) {
        final CommentedConfigurationNode node = node(settings, path);
        if (node == null || node.virtual()) {
            return null;
        }
        try {
            return node.get(LazyLocation.class);
        } catch (final SerializationException unreadable) {
            Essence.getWrappedLogger().log(Level.SEVERE, unreadable.getMessage(), unreadable);
            return null;
        }
    }

    private static boolean present(final Settings settings, final String path) {
        final CommentedConfigurationNode node = node(settings, path);
        return node != null && !node.isNull();
    }

    /**
     * Parses and validates {@code tpr.yml} into a candidate, leaving the locations the plugin is serving untouched.
     *
     * <p>The rules are the ones the readers apply: {@code locations} has to be a section, each {@code center} has to be
     * a location the serializer accepts (the reader reports a centre it cannot parse as an unloaded world and picks
     * another one), and the ranges and attempts have to be numbers.</p>
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse or an entry cannot be read as written
     */
    public CommentedConfigurationNode readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode candidate = this.config.readCandidateOrEmpty();
        final List<ConfigProblem> problems = new ArrayList<>();
        final CommentedConfigurationNode locations = candidate.node("locations");
        if (!locations.virtual() && locations.raw() != null && !locations.isMap()) {
            problems.add(ConfigProblem.of(this.config.getFile(), "locations", "a section of locations",
                    ConfigNodes.describe(locations)));
        }
        if (locations.isMap()) {
            for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : locations.childrenMap().entrySet()) {
                final String path = "locations." + entry.getKey();
                final CommentedConfigurationNode location = entry.getValue();
                if (!location.isMap()) {
                    problems.add(ConfigProblem.of(this.config.getFile(), path, "a section of location settings",
                            ConfigNodes.describe(location)));
                    continue;
                }
                final CommentedConfigurationNode center = location.node("center");
                if (!center.virtual() && center.raw() != null) {
                    try {
                        if (center.get(LazyLocation.class) == null) {
                            problems.add(ConfigProblem.of(this.config.getFile(), path + ".center",
                                    "a location: world, x, y and z", ConfigNodes.describe(center)));
                        }
                    } catch (final SerializationException unreadable) {
                        problems.add(ConfigProblem.of(this.config.getFile(), path + ".center",
                                "a location: world, x, y and z", unreadable.getMessage()));
                    }
                }
                this.checkNumber(this.config.getFile(), path + ".min-range", location.node("min-range"), problems);
                this.checkNumber(this.config.getFile(), path + ".max-range", location.node("max-range"), problems);
            }
        }
        this.checkNumber(this.config.getFile(), "find-attempts", candidate.node("find-attempts"), problems);
        this.checkNumber(this.config.getFile(), "cache-threshold", candidate.node("cache-threshold"), problems);
        if (!problems.isEmpty()) {
            throw new ConfigCandidateException(problems);
        }
        return candidate;
    }

    /**
     * Makes a candidate this store already validated the locations the plugin is serving.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final CommentedConfigurationNode candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate);
        this.config.swap(candidate);
        this.settings = parse(candidate);
        this.caches = new Caches();
        return counts;
    }

    private void checkNumber(final File file, final String path, final CommentedConfigurationNode node,
                             final List<ConfigProblem> problems) {
        final Object raw = node.virtual() ? null : node.raw();
        if (raw == null) {
            return;
        }
        if (raw instanceof Number) {
            return;
        }
        if (raw instanceof String) {
            try {
                Double.parseDouble(((String) raw).trim());
                return;
            } catch (final NumberFormatException notANumber) {
                problems.add(ConfigProblem.of(file, path, "a number", "'" + raw + "'"));
                return;
            }
        }
        problems.add(ConfigProblem.of(file, path, "a number", ConfigNodes.describe(node)));
    }

    public boolean hasLocation(final String name) {
        return present(this.settings, "locations." + name);
    }

    /**
     * Returns the centre of a random teleport location in the world it is configured for, or {@code null} when that
     * world is not loaded.
     *
     * <p>A location with no centre configured falls back to the border centre of the first loaded world. That default
     * is cached for this run and never written back to {@code tpr.yml}: it is what a missing setting resolves to, not
     * a setting an admin made. Writing it back turned one unloaded world into a permanently retargeted entry, because
     * the world the admin configured was replaced on disk and the next load believed the wrong world was intended.</p>
     *
     * @param name the random teleport location
     * @return the centre, or {@code null} when the configured centre names a world this server does not have
     */
    public Location getCenter(final String name) {
        return this.getCenter(this.settings, name);
    }

    private Location getCenter(final Settings current, final String name) {
        final LazyLocation configured = location(current, locationKey(name, "center"));
        if (configured != null) {
            final Location center = configured.location();
            if (center != null) {
                return center;
            }
            this.reportUnloadedWorld(current, name);
            return null;
        }
        if (present(current, locationKey(name, "center"))) {
            // An entry that will not parse names no usable world either.
            this.reportUnloadedWorld(current, name);
            return null;
        }
        return this.getDefaultCenter(name);
    }

    private Location getDefaultCenter(final String name) {
        final Caches current = this.caches;
        Location center = current.defaultCenters.get(name);
        if (center != null) {
            return center;
        }
        center = this.ess.getServer().getWorlds().get(0).getWorldBorder().getCenter();
        center.setY(center.getWorld().getHighestBlockYAt(center) + HIGHEST_BLOCK_Y_OFFSET);
        current.defaultCenters.put(name, center);
        return center;
    }

    /** Names the broken entry in the log once per load, so an admin can see which location and world disagree. */
    private void reportUnloadedWorld(final Settings current, final String name) {
        if (!this.caches.reportedUnloadedWorlds.add(name)) {
            return;
        }
        this.ess.getLogger().log(Level.WARNING, "Random teleport location '" + name + "' is set up for world '"
                + this.getConfiguredCenterWorld(current, name) + "', which is not loaded: /tpr " + name
                + " will refuse until that world is available.");
    }

    /** The world a location's centre is configured for, as it is written in {@code tpr.yml}. */
    private String getConfiguredCenterWorld(final Settings current, final String name) {
        final CommentedConfigurationNode worldNameNode = node(current, locationKey(name, "world-name"));
        final String worldName = worldNameNode == null ? "" : string(worldNameNode, "");
        if (!worldName.isEmpty()) {
            return worldName;
        }
        final CommentedConfigurationNode worldNode = node(current, locationKey(name, "world"));
        final String world = worldNode == null ? "" : string(worldNode, "");
        return world.isEmpty() ? "unknown" : world;
    }

    public void setCenter(final String name, final Location center) {
        final CommentedConfigurationNode held = this.config.getRootNode().copy();
        this.config.setProperty(locationKey(name, "center"), center);
        this.writeOrRestore(held, name, "center");
        this.settings = parse(this.config.getRootNode());
        this.caches.defaultCenters.remove(name);
        this.caches.reportedUnloadedWorlds.remove(name);
        // Clear cached locations since center changed
        this.getCachedLocations(name).clear();
    }

    /**
     * Writes a setting to {@code tpr.yml} on this thread and puts the node back if the disk refuses it.
     *
     * <p>{@code EssenceConfiguration#save()} queues the write and only logs a refusal, and each setter here re-parsed
     * the live node and cleared the location cache afterwards: so {@code /settpr} answered that the value was set,
     * {@code /tpr} drew from the area the admin believed they had configured, and the next start read the old value
     * back. A refused write restores the node and throws, so the caller can say the value was not set.</p>
     *
     * @param held the root node as it was before {@code setProperty}
     * @param name the location group the value belongs to
     * @param key the setting that could not be written, named in the refusal
     */
    private void writeOrRestore(final CommentedConfigurationNode held, final String name, final String key) {
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.swap(held);
            throw new IllegalStateException("tpr.yml refused the " + key + " of " + name + ": "
                    + refused.getMessage(), refused);
        }
    }

    public double getMinRange(final String name) {
        return this.getMinRange(this.settings, name);
    }

    private double getMinRange(final Settings current, final String name) {
        return number(node(current, locationKey(name, "min-range")), 0d);
    }

    public void setMinRange(final String name, final double minRange) {
        final CommentedConfigurationNode held = this.config.getRootNode().copy();
        this.config.setProperty(locationKey(name, "min-range"), minRange);
        this.writeOrRestore(held, name, "min-range");
        this.settings = parse(this.config.getRootNode());
        // Clear cached locations since min range changed
        this.getCachedLocations(name).clear();
    }

    public double getMaxRange(final String name) {
        return this.getMaxRange(this.settings, name);
    }

    private double getMaxRange(final Settings current, final String name) {
        final Location center = this.getCenter(current, name);
        if (center == null) {
            return number(node(current, locationKey(name, "max-range")), 0d);
        }
        return number(node(current, locationKey(name, "max-range")),
                center.getWorld().getWorldBorder().getSize() / 2);
    }

    public void setMaxRange(final String name, final double maxRange) {
        final CommentedConfigurationNode held = this.config.getRootNode().copy();
        this.config.setProperty(locationKey(name, "max-range"), maxRange);
        this.writeOrRestore(held, name, "max-range");
        this.settings = parse(this.config.getRootNode());
        // Clear cached locations since max range changed
        this.getCachedLocations(name).clear();
    }

    public String getDefaultLocation() {
        return this.settings.defaultLocation;
    }

    public boolean isPerLocationPermission() {
        return this.settings.perLocationPermission;
    }

    public Set<String> getExcludedBiomes() {
        return new HashSet<>(this.settings.excludedBiomes);
    }

    public int getFindAttempts() {
        return this.settings.findAttempts;
    }

    public int getCacheThreshold() {
        return this.settings.cacheThreshold;
    }

    public List<String> listLocations() {
        final CommentedConfigurationNode locations = node(this.settings, "locations");
        return new ArrayList<>(ConfigurateUtil.getKeys(locations));
    }

    public Queue<Location> getCachedLocations(final String name) {
        final Caches current = this.caches;
        current.cachedLocations.computeIfAbsent(name, x -> new ConcurrentLinkedQueue<>());
        return current.cachedLocations.get(name);
    }

    // Get a named random teleport location; cached if possible, otherwise on demand.
    public CompletableFuture<Location> getRandomLocation(final String name) {
        // One snapshot for the whole request: a reload that lands while this is being served cannot mix a centre from
        // the file before the swap with a range from the file after it.
        final Settings current = this.settings;
        final Location center = this.getCenter(current, name);
        if (center == null) {
            final CompletableFuture<Location> failed = new CompletableFuture<>();
            failed.completeExceptionally(new TranslatableException("tprWorldNotLoaded", name));
            return failed;
        }
        final Queue<Location> cached = this.getCachedLocations(name);
        // Try to build up the cache if it is below the threshold
        if (cached.size() < current.cacheThreshold) {
            cacheRandomLocations(name);
        }
        final CompletableFuture<Location> future = new CompletableFuture<>();
        // Return a random location immediately if one is available, otherwise try to find one now
        if (cached.isEmpty()) {
            final int findAttempts = current.findAttempts;
            final double minRange = this.getMinRange(current, name);
            final double maxRange = this.getMaxRange(current, name);
            attemptRandomLocation(findAttempts, center, minRange, maxRange).whenComplete((location, failure) -> {
                // A calculation that failed used to be dropped here, leaving the named lookup - /tpr <location> and
                // the other-player form - unresolved so no caller could ever be told the teleport did not happen.
                if (failure != null) {
                    future.completeExceptionally(failure);
                } else {
                    future.complete(location);
                }
            });
        } else {
            future.complete(cached.poll());
        }
        return future;
    }

    // Get a random location with specific parameters (note: not cached).
    public CompletableFuture<Location> getRandomLocation(final Location center, final double minRange, final double maxRange) {
        return attemptRandomLocation(this.settings.findAttempts, center, minRange, maxRange);
    }

    // Prompts caching random valid locations, up to a maximum number of attempts.
    public void cacheRandomLocations(final String name) {
        this.ess.getServer().getScheduler().scheduleSyncDelayedTask(this.ess, () -> {
            final Settings current = this.settings;
            final Location center = this.getCenter(current, name);
            if (center == null) {
                return;
            }
            final double minRange = this.getMinRange(current, name);
            final double maxRange = this.getMaxRange(current, name);
            for (int i = 0; i < current.findAttempts; ++i) {
                calculateRandomLocation(center, minRange, maxRange).thenAccept(location -> {
                    if (isValidRandomLocation(location)) {
                        this.getCachedLocations(name).add(location);
                    }
                });
            }
        });
    }

    // Recursively attempt to find a random location. After a maximum number of attempts, the center is returned.
    private CompletableFuture<Location> attemptRandomLocation(final int attempts, final Location center, final double minRange, final double maxRange) {
        final CompletableFuture<Location> future = new CompletableFuture<>();
        if (attempts > 0) {
            calculateRandomLocation(center, minRange, maxRange).thenAccept(location -> {
                if (isValidRandomLocation(location)) {
                    future.complete(location);
                } else {
                    attemptRandomLocation(attempts - 1, center, minRange, maxRange)
                            .thenAccept(future::complete)
                            .exceptionally(failure -> {
                                future.completeExceptionally(failure);
                                return null;
                            });
                }
            }).exceptionally(failure -> {
                // A calculation that failed used to leave this future unresolved, so the lookup never answered.
                future.completeExceptionally(failure);
                return null;
            });
        } else {
            future.complete(center);
        }
        return future;
    }

    /**
     * One offset from a random teleport centre, as {@code {x, z}}.
     *
     * <p>The offset is a point drawn from the square ring between {@code minRange} and {@code maxRange}, rotated by a
     * quarter turn so the four draws spread evenly around the centre. Both components therefore land between
     * {@code minRange} and {@code maxRange} in magnitude, which is the distance the setting promises: the Z draw used
     * to span {@code [-minRange, maxRange]} rather than {@code [minRange, maxRange]}, so half of every Z offset landed
     * inside the ring a server owner configured the minimum to keep players out of.</p>
     *
     * @param minRange the closest a teleport may land on either axis
     * @param maxRange the furthest a teleport may land on either axis
     * @return the offset from the centre, as X and Z
     */
    static double[] randomOffset(final double minRange, final double maxRange) {
        final double rectX = RANDOM.nextDouble() * (maxRange - minRange) + minRange;
        final double rectZ = RANDOM.nextDouble() * (maxRange - minRange) + minRange;
        final int transform = RANDOM.nextInt(4);
        if (transform == 0) {
            return new double[]{rectX, rectZ};
        } else if (transform == 1) {
            return new double[]{-rectZ, rectX};
        } else if (transform == 2) {
            return new double[]{-rectX, -rectZ};
        }
        return new double[]{rectZ, -rectX};
    }

    // Calculates a random location asynchronously.
    private CompletableFuture<Location> calculateRandomLocation(final Location center, final double minRange, final double maxRange) {
        final CompletableFuture<Location> future = new CompletableFuture<>();
        final double[] offset = randomOffset(minRange, maxRange);
        final Location location = new Location(
            center.getWorld(),
            center.getX() + offset[0],
            worldInfoProvider.getMaxHeight(center.getWorld()),
            center.getZ() + offset[1],
            360 * RANDOM.nextFloat() - 180,
            0
        );
        PaperLib.getChunkAtAsync(location).thenAccept(chunk -> {
            if (World.Environment.NETHER.equals(center.getWorld().getEnvironment())) {
                location.setY(getNetherYAt(location));
            } else {
                location.setY(center.getWorld().getHighestBlockYAt(location) + HIGHEST_BLOCK_Y_OFFSET);
            }
            future.complete(location);
        }).exceptionally(failure -> {
            // A chunk load that failed used to leave this future unresolved, so no caller could tell the teleport
            // did not happen.
            future.completeExceptionally(failure);
            return null;
        });
        return future;
    }

    // Returns an appropriate elevation for a given location in the nether, or MIN_VALUE if none is found
    private double getNetherYAt(final Location location) {
        final World world = location.getWorld();
        for (int y = 32; y < worldInfoProvider.getMaxHeight(world); ++y) {
            if (Material.BEDROCK.equals(world.getBlockAt(location.getBlockX(), y, location.getBlockZ()).getType())) {
                break;
            }
            if (!LocationUtil.isBlockUnsafe(ess, world, location.getBlockX(), y, location.getBlockZ())) {
                return y;
            }
        }
        return Double.MIN_VALUE;
    }

    private boolean isValidRandomLocation(final Location location) {
        return location.getBlockY() > worldInfoProvider.getMinHeight(location.getWorld()) && !isExcludedBiome(location);
    }

    // Exclude biome if enum or namespaced key matches
    private boolean isExcludedBiome(final Location location) {
        final BiomeNameProvider biomeNameProvider = ess.provider(BiomeNameProvider.class);
        final Set<String> excluded = getExcludedBiomes();
        final String enumKey = biomeNameProvider.getBiomeName(location.getBlock());
        // Try with good old bukkit enum
        if (excluded.contains(enumKey)) {
            return true;
        }
        if (VersionUtil.getServerBukkitVersion().isLowerThan(VersionUtil.v1_14_4_R01)) {
            // No way to get the biome key on versions below this
            return false;
        }
        final String biomeKey;
        final BiomeKeyProvider biomeKeyProvider = ess.provider(BiomeKeyProvider.class);
        if (biomeKeyProvider != null) {
            // Works with custom biome keys
            biomeKey = biomeKeyProvider.getBiomeKey(location.getBlock()).toString();
        } else {
            // Custom biome keys resolve as "minecraft:custom" which is unfortunate
            biomeKey = location.getBlock().getBiome().getKey().toString();
        }
        return excluded.contains(biomeKey);
    }

    private String locationKey(final String name, final String key) {
        return "locations." + name + "." + key;
    }

    public File getFile() {
        return this.config.getFile();
    }

    /** The settings one swap publishes, as one immutable unit. */
    private static final class Settings {
        private static final Settings EMPTY = new Settings(null, 10, 10, "{world}", false,
                Collections.<String>emptySet());
        private final CommentedConfigurationNode root;
        private final int findAttempts;
        private final int cacheThreshold;
        private final String defaultLocation;
        private final boolean perLocationPermission;
        private final Set<String> excludedBiomes;

        private Settings(final CommentedConfigurationNode root, final int findAttempts, final int cacheThreshold,
                         final String defaultLocation, final boolean perLocationPermission,
                         final Set<String> excludedBiomes) {
            this.root = root;
            this.findAttempts = findAttempts;
            this.cacheThreshold = cacheThreshold;
            this.defaultLocation = defaultLocation;
            this.perLocationPermission = perLocationPermission;
            this.excludedBiomes = excludedBiomes;
        }
    }

    /** The locations cached for this run, replaced wholesale by a reload. */
    private static final class Caches {
        private final Map<String, ConcurrentLinkedQueue<Location>> cachedLocations = new HashMap<>();
        /** The default centre of a group that has none configured, kept for this run only and never written to tpr.yml. */
        private final Map<String, Location> defaultCenters = new ConcurrentHashMap<>();
        /** Groups already reported as pointing at an unloaded world, so one broken entry logs once per load. */
        private final Set<String> reportedUnloadedWorlds = ConcurrentHashMap.newKeySet();
    }
}
