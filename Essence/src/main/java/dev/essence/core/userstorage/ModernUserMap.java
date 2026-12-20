package dev.essence.core.userstorage;

import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.User;
import dev.essence.core.utils.NumberUtil;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.util.concurrent.ExecutionError;
import com.google.common.util.concurrent.UncheckedExecutionException;
import dev.essence.legacy.api.IEssence;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.logging.Level;

public class ModernUserMap extends CacheLoader<UUID, User> implements IUserMap {
    private final transient IEssence ess;
    private final transient ModernUUIDCache uuidCache;
    private final transient LoadingCache<UUID, User> userCache;
    /** The construction of a UUID no cache entry holds yet, so two concurrent misses share one {@code User} rather than
     * building one each. */
    private final transient ConcurrentMap<UUID, FutureTask<User>> building = new ConcurrentHashMap<>();
    private final transient ConcurrentMap<UUID, User> onlineUserCache;

    private final boolean debugPrintStackWithWarn;
    private final long debugMaxWarnsPerType;
    private final boolean debugLogCache;
    private final ConcurrentMap<String, AtomicLong> debugNonPlayerWarnCounts;

    public ModernUserMap(final IEssence ess) {
        this.ess = ess;
        this.uuidCache = new ModernUUIDCache(ess);
        this.userCache = CacheBuilder.newBuilder()
                .maximumSize(ess.getSettings().getMaxUserCacheCount())
                .expireAfterAccess(ess.getSettings().getMaxUserCacheValueExpiry(), TimeUnit.SECONDS)
                .softValues()
                .build(this);

        // -Ddev.essence.usermap.print-stack=true
        final String printStackProperty = System.getProperty("dev.essence.usermap.print-stack", "false");
        // -Ddev.essence.usermap.max-warns=20
        final String maxWarnProperty = System.getProperty("dev.essence.usermap.max-warns", "10");
        // -Ddev.essence.usermap.log-cache=true
        final String logCacheProperty = System.getProperty("dev.essence.usermap.log-cache", "false");

        this.debugMaxWarnsPerType = NumberUtil.isLong(maxWarnProperty) ? Long.parseLong(maxWarnProperty) : -1;
        this.debugPrintStackWithWarn = Boolean.parseBoolean(printStackProperty);
        this.debugLogCache = Boolean.parseBoolean(logCacheProperty);
        this.debugNonPlayerWarnCounts = new ConcurrentHashMap<>();
        this.onlineUserCache = new ConcurrentHashMap<>();
    }

    @Override
    public Set<UUID> getAllUserUUIDs() {
        return uuidCache.getCachedUUIDs();
    }

    @Override
    public long getCachedCount() {
        return userCache.size();
    }

    @Override
    public boolean isCached(final UUID uuid) {
        if (uuid == null) {
            return false;
        }
        try {
            return userCache.getIfPresent(uuid) != null;
        } catch (Exception e) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.WARNING, "Exception while checking if user is cached for " + uuid, e);
            }
            return false;
        }
    }

    @Override
    public int getUserCount() {
        return uuidCache.getCacheSize();
    }

    @Override
    public User getUser(final UUID uuid) {
        if (uuid == null) {
            return null;
        }

        try {
            return userCache.get(uuid);
        } catch (ExecutionException e) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.WARNING, "Exception while getting user for " + uuid, e);
            }
            return null;
        } catch (final UncheckedExecutionException | ExecutionError failed) {
            // The loader threw something it did not have to declare, so Guava leaves it wrapped rather than as the
            // checked ExecutionException above. This method's contract is null when there is no such user, and a caller
            // that is handed a runtime exception instead is a caller that meant to act on an absent player: say which
            // record it was and answer null, rather than let one file's bad load become the caller's failure.
            final Throwable cause = failed.getCause() == null ? failed : failed.getCause();
            ess.getLogger().log(Level.WARNING, "the record for " + uuid + " could not be built, so the caller is told "
                    + "there is no such user: " + cause, failed);
            return null;
        }
    }

    @Override
    public User getUser(final Player base) {
        final UUID uuid = base.getUniqueId();
        final User cachedUser = userCache.getIfPresent(uuid);
        if (cachedUser != null && cachedUser.getBase() == base) {
            uuidCache.updateCache(uuid, base.getName());
            return cachedUser;
        }

        final User user = loadUncachedUser(base);
        userCache.put(user.getUUID(), user);
        debugLogCache(user);
        return user;
    }

    public ConcurrentMap<UUID, User> getOnlineUserCache() {
        return onlineUserCache;
    }

    @Override
    public User getUser(final String name) {
        if (name == null) {
            return null;
        }

        final User user = getUser(uuidCache.getCachedUUID(name));
        if (user != null && user.getBase() instanceof OfflinePlayerStub) {
            if (user.getLastAccountName() != null) {
                ((OfflinePlayerStub) user.getBase()).setName(user.getLastAccountName());
            } else {
                ((OfflinePlayerStub) user.getBase()).setName(name);
            }
        }
        return user;
    }

    public void addCachedNpcName(final UUID uuid, final String name) {
        if (uuid == null || name == null) {
            return;
        }

        uuidCache.updateCache(uuid, name);
    }

    @SuppressWarnings("NullableProblems")
    @Override
    public User load(final UUID uuid) throws Exception {
        // The same per-UUID guard the by-UUID door uses. Guava's per-key lock already stops two cache loads building at
        // once, but it does not stop a cache load beside a loadUncachedUser build: each had its own dedupe, so the two
        // doors could build a user each for one file and each put its own into the cache. Going through the guard makes
        // the map's construction single whatever door asked, which is the promise the class javadoc makes.
        final User user = this.oneUserPerUuid(uuid, () -> this.build(uuid));
        if (user != null) {
            debugLogCache(user);
            return user;
        }

        throw new Exception("User not found!");
    }

    /**
     * {@inheritDoc}
     *
     * <p>The record a live player is handed is built from that player and from nothing else, whether this call built it
     * or waited for a plain-UUID construction already in flight, because a user built from a file or a stub answers
     * {@code isOnline()} false and carries no live metadata. The answer is null only when nothing exists for the UUID -
     * no live player and no file - which is the same contract the UUID overload carries.</p>
     *
     * @param base the player asking for their record
     * @return the one user this map holds for the player's UUID, or null when nothing exists for it
     */
    @Override
    public User loadUncachedUser(final Player base) {
        if (base == null) {
            return null;
        }

        User user = getUser(base.getUniqueId());
        if (user == null) {
            debugLogUncachedNonPlayer(base);
            // Built from the player this call was handed and published as the one user for the UUID, so a caller that
            // asks by UUID while this construction is in flight waits for it instead of building a second object from
            // the file. A user built from a file or a stub answers isOnline() false and carries no live metadata, so it
            // is never what a session that is happening right now gets handed.
            user = this.oneUserPerUuid(base.getUniqueId(), () -> new User(base, ess));
        }
        // Whether this call built the user or waited for someone else's construction, the record a live player holds is
        // built from that player and from nothing else: a plain-UUID caller that won the race built it from the file or
        // from a stub, and a stub answers isOnline() false and carries no live metadata.
        if (user != null && user.getBase() != base) {
            // Same UUID, different base: a user built from the file, or from a stub whose equals() matches by UUID,
            // is not the live player's record - a stub answers isOnline() false, so anything reading the base during
            // a session would see a player who is not there.
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.INFO, "Essence updated the underlying Player object for " + user.getUUID());
            }
            user.update(base);
            userCache.put(user.getUUID(), user);
        }
        // Null here means nothing exists for this UUID - no live player and no file - which is the same honest answer
        // the UUID overload gives. A lookup on a join path that throws instead is a worse failure than the absence.
        if (user == null) {
            return null;
        }
        uuidCache.updateCache(user.getUUID(), user.getName());

        return user;
    }

    /**
     * {@inheritDoc}
     *
     * <p>This map promises <strong>one {@code User} instance per UUID</strong> per file, and this method is where that
     * promise is kept: a UUID the cache does not hold is built under a per-UUID in-flight future and the result is
     * cached, so two callers that ask at the same moment share one construction instead of building one {@code User}
     * each. Both calls used to return a fresh instance, which is why a mass delete walking the user map while a player
     * logged in lost the login that session recorded: the two writes were serialised, but each was marshalled from its
     * own holder, so the later one wrote the field the other had already changed back to what it had read. A cache
     * check alone does not close that window - it is a check-then-act race - which is why the construction is shared
     * rather than only the lookup. The same window is what every other walker over this door needs
     * ({@code /baltop}, {@code /seen}, {@code /mail}, {@code /essence cleanup}, the loop command): anything that holds
     * a {@code User} for a UUID now holds the one instance for it.</p>
     *
     * @param uuid the UUID of the user to get
     * @return the one user this map holds for the UUID, or null when no player and no file exist for it
     */
    @Override
    public User loadUncachedUser(final UUID uuid) {
        final User cached = userCache.getIfPresent(uuid);
        if (cached != null) {
            return cached;
        }

        return this.oneUserPerUuid(uuid);
    }

    /**
     * Builds the one user for a UUID, sharing a construction already in flight for it and caching the result.
     *
     * @param uuid the UUID to build for
     * @return the user, or null only when no file and no player exist for the UUID
     */
    private User oneUserPerUuid(final UUID uuid) {
        return this.oneUserPerUuid(uuid, () -> this.build(uuid));
    }

    /**
     * Runs one construction for a UUID, sharing it with any caller already building the same UUID.
     *
     * <p>A waiting caller is never told the player is absent: an interruption or a failed construction answers with the
     * record the file holds, because a caller that is handed null acts on it as "this player does not exist". Null is
     * reserved for a UUID with no file and no player, which is the only absence this method can honestly report.</p>
     *
     * <p>The construction re-reads the cache before it builds, because the guard alone does not answer "does a user for
     * this UUID exist": a caller can read a miss, another door can finish a construction and publish it, and this
     * caller can then register in a guard that door has already left. Re-reading inside the single-runner section is
     * the one place where nobody else can be constructing the UUID, so the answer it finds is the one the map already
     * holds - and it is what the loader door, which never reads the cache before it gets here, relies on.</p>
     *
     * @param uuid the UUID being built
     * @param construction how to build it when this caller is the one that runs the construction
     * @return the user, or null only when nothing exists for the UUID
     */
    private User oneUserPerUuid(final UUID uuid, final Supplier<User> construction) {
        final FutureTask<User> mine = new FutureTask<>(() -> {
            final User published = userCache.getIfPresent(uuid);
            return published != null ? published : construction.get();
        });
        final FutureTask<User> running = this.building.putIfAbsent(uuid, mine);
        try {
            final User built;
            if (running == null) {
                mine.run();
                built = mine.get();
            } else {
                built = running.get();
            }
            if (built != null) {
                userCache.put(uuid, built);
                return built;
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (final ExecutionException failed) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.WARNING, "Exception while building the user for " + uuid, failed);
            }
        } finally {
            if (running == null) {
                this.building.remove(uuid, mine);
            }
        }

        return this.withoutTheSharedConstruction(uuid);
    }

    /**
     * Answers a caller whose shared construction did not finish: the cached user if one has appeared, otherwise a
     * record built straight from the file.
     *
     * @param uuid the UUID the caller wanted
     * @return the user, or null only when no file exists for the UUID
     */
    private User withoutTheSharedConstruction(final UUID uuid) {
        final User cached = userCache.getIfPresent(uuid);
        if (cached != null) {
            return cached;
        }
        final User fromFile = this.build(uuid);
        if (fromFile != null) {
            userCache.put(uuid, fromFile);
        }
        return fromFile;
    }

    /**
     * Constructs a user for a UUID from the online player or from the file, without deciding whether to cache it.
     *
     * @param uuid the UUID to build for
     * @return the user, or null when no player and no file exist for the UUID
     */
    private User build(final UUID uuid) {
        User user;
        Player player = ess.getServer().getPlayer(uuid);
        if (player != null) {
            // This is a real player, cache their UUID.
            user = new User(player, ess);
            uuidCache.updateCache(uuid, player.getName());
            return user;
        }

        final File userFile = getUserFile(uuid);
        if (userFile.exists()) {
            player = new OfflinePlayerStub(uuid, ess.getServer());
            user = new User(player, ess);
            final String accName = user.getLastAccountName();
            ((OfflinePlayerStub) player).setName(accName);
            // Check to see if there is already a UUID mapping for the name in the name cache before updating it.
            // Since this code is ran for offline players, there's a chance we could be overriding the mapping
            // for a player who changed their name to an older player's name, let that be handled during join.
            //
            // Here is a senerio which could take place if didn't do the containsKey check;
            // "JRoyLULW" joins the server - "JRoyLULW" is mapped to 86f39a70-eda7-44a2-88f8-0ade4e1ec8c0
            // "JRoyLULW" changes their name to "mbax" - Nothing happens, they are yet to join the server
            // "mdcfe" changes their name to "JRoyLULW" - Nothing happens, they are yet to join the server
            // "JRoyLULW" (formally "mdcfe") joins the server -  "JRoyLULW" is mapped to 62a6a4bb-a2b8-4796-bfe6-63067250990a
            // The /baltop command is ran, iterating over all players.
            //
            // During the baltop iteration, two uuids have the `last-account-name` of "JRoyLULW" creating the
            // potential that "JRoyLULW" is mapped back to 86f39a70-eda7-44a2-88f8-0ade4e1ec8c0 when the true
            // bearer of that name is now 62a6a4bb-a2b8-4796-bfe6-63067250990a.
            uuidCache.updateCache(uuid, (accName == null || uuidCache.getNameCache().containsKey(accName)) ? null : accName);
            return user;
        }

        return null;
    }

    @Override
    public Map<String, UUID> getNameCache() {
        return uuidCache.getNameCache();
    }

    public String getSanitizedName(final String name) {
        return uuidCache.getSanitizedName(name);
    }

    public void blockingSave() {
        uuidCache.blockingSave();
    }

    public void invalidate(final UUID uuid) {
        userCache.invalidate(uuid);
        uuidCache.removeCache(uuid);
    }

    public void removeCache(final UUID uuid) {
        onlineUserCache.remove(uuid);
    }

    private File getUserFile(final UUID uuid) {
        return new File(new File(ess.getDataFolder(), "userdata"), uuid.toString() + ".yml");
    }

    public void shutdown() {
        uuidCache.shutdown();
        onlineUserCache.clear();
    }

    private void debugLogCache(final User user) {
        if (!debugLogCache) {
            return;
        }
        final Throwable throwable = new Throwable();
        ess.getLogger().log(Level.INFO, String.format("Caching user %s (%s)", user.getName(), user.getUUID()), throwable);
    }

    private void debugLogUncachedNonPlayer(final Player base) {
        final String typeName = base.getClass().getName();
        final long count = debugNonPlayerWarnCounts.computeIfAbsent(typeName, name -> new AtomicLong(0)).getAndIncrement();
        if (debugMaxWarnsPerType < 0 || count <= debugMaxWarnsPerType) {
            final Throwable throwable = debugPrintStackWithWarn ? new Throwable() : null;
            ess.getLogger().log(Level.INFO, "Created a User for " + base.getName() + " (" + base.getUniqueId() + ") for non Bukkit type: " + typeName, throwable);
            if (count == debugMaxWarnsPerType) {
                ess.getLogger().log(Level.WARNING, "Essence will not log any more warnings for " + typeName + ". Please report this to the Essence team.");
            }
        }
    }
}
