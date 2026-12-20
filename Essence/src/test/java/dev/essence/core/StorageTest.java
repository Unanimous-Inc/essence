package dev.essence.core;

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Userdata has to survive a write and a fresh read from disk.
 *
 * <p>The plugin is loaded once for the whole class: a per-test MockBukkit load costs more
 * memory than the CI worker has. Each test uses its own players, so the shared data folder
 * never gets in the way.</p>
 *
 * <p>{@code cleanup()} performs a blocking save but the user cache still hands back the very
 * object that was just modified, and asking it to reload can silently do nothing while a write
 * is queued. {@link #reloadFromDisk} saves, drops the cached instance and lets the user map
 * build a new one, which parses the YAML file the same way a fresh login does.</p>
 *
 * <p>A reset deletes the file and closes the configuration behind the user, so a write that was
 * queued when it ran, or one from an instance a caller still holds, is dropped rather than written
 * back: the tests at the end of this class pin both orderings through the file's own monitor
 * instead of sleeping.</p>
 */
public class StorageTest {
    private static Essence ess;
    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("testWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        awaitJoinSettled(user);
        user.cleanup();
        return user;
    }

    /**
     * The join flow ends a paused save transaction on an asynchronous scheduler thread, and its save is a snapshot
     * only the primary thread can take. Mutating the record before that lands would be swallowed by the transaction.
     */
    private static void awaitJoinSettled(final User user) {
        TestTeardown.awaitSettled(server, "the join flow's save of " + user.getName() + " to land at " + userFile(user));
    }

    /**
     * A player whose record is in the user cache: the join and quit flows look the player up from their base, so a
     * user the cache has dropped would be replaced by a fresh instance and the case would assert against the wrong one.
     */
    private static User cachedUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        awaitJoinSettled(user);
        return user;
    }

    /**
     * Sets {@code reset-nick-on-name-change} on the field {@link dev.essence.core.Settings} caches it in.
     *
     * <p>The setting is parsed once when the settings load, and {@code isResetNickOnNameChange} answers from that
     * field rather than reading the configuration again, so writing the key would leave the join flow on the old
     * value and this case would pass without ever reaching the reset.</p>
     *
     * @param value whether a renamed account loses the nickname its player had set
     */
    private static void setResetNickOnNameChange(final boolean value) {
        try {
            final Field field = ess.getSettings().getClass().getDeclaredField("resetNickOnNameChange");
            field.setAccessible(true);
            field.setBoolean(ess.getSettings(), value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer caches reset-nick-on-name-change in a resetNickOnNameChange "
                    + "field, so the join flow's nickname reset cannot be exercised", ex);
        }
    }

    private static EssenceConfiguration configOf(final User user) {
        try {
            final Field userConfig = UserData.class.getDeclaredField("config");
            userConfig.setAccessible(true);
            return (EssenceConfiguration) userConfig.get(user);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("UserData no longer keeps its configuration in a config field, so the save "
                    + "transaction of a player cannot be read", ex);
        }
    }

    /**
     * Stands a directory where a player's data file goes, so no writer can put bytes at that path.
     *
     * @param file the player's data file
     */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    /**
     * Clears the directory that stood in for a data file, so the rest of the class runs on a path its writers can use.
     *
     * @param file the player's data file
     */
    /**
     * Nothing exists for this UUID, and every door has to say so rather than build a record in order to have an answer:
     * a cache that builds on a miss creates a file for a player who does not exist.
     */
    @Test
    public void anUnknownUuidAnswersNullThroughEveryDoorAndWritesNothing() {
        final UUID unknown = UUID.randomUUID();
        final File file = new File(new File(ess.getDataFolder(), "userdata"), unknown + ".yml");
        final long cachedBefore = ess.getUsers().getCachedCount();
        final Player none = null;

        assertNull(ess.getUsers().getUser(unknown),
            "a UUID with no player and no file answered a user through the cache door");
        assertNull(ess.getUsers().loadUncachedUser(unknown),
            "a UUID with no player and no file answered a user through the building door");
        assertNull(ess.getUsers().loadUncachedUser(none),
            "the player door built a record for a null base instead of answering null");
        assertEquals(cachedBefore, ess.getUsers().getCachedCount(),
            "the cache grew for a UUID that has no player and no file behind it");
        assertFalse(file.isFile(),
            "a user file was created for a UUID that has no player and no file: " + file);
    }

    /**
     * The map's promise across its doors, not only inside one: a lookup through the cache and a lookup that builds have
     * to be handed the same object when they miss at the same instant.
     *
     * <p>The two doors dedupe differently - the cache door runs Guava's per-key lock and the building door runs its own
     * per-UUID future - so before this was pinned each could build its own {@code User} for one file and each put its
     * own into the cache, leaving the caller that lost the put holding a holder the cache no longer answers with. Two
     * holders cannot be merged by a lock on the write path, which is why it belongs to the map.</p>
     */
    @Test
    public void aCacheLookupAndABuildForOneUuidAreHandedOneUser() throws Exception {
        final User fixture = newUser("oneUserPerDoor");
        final UUID id = fixture.getConfigUUID();
        EssenceConfiguration.flushPendingWrites();

        int twoHolders = 0;
        User lastCached = null;
        User lastBuilt = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            ess.getUsers().invalidate(id);

            final CountDownLatch ready = new CountDownLatch(2);
            final CountDownLatch go = new CountDownLatch(1);
            final AtomicReference<User> cached = new AtomicReference<>();
            final AtomicReference<User> built = new AtomicReference<>();
            final Thread throughCache = new Thread(() -> {
                ready.countDown();
                awaitLatch(go);
                cached.set(ess.getUsers().getUser(id));
            });
            final Thread throughBuild = new Thread(() -> {
                ready.countDown();
                awaitLatch(go);
                built.set(ess.getUsers().loadUncachedUser(id));
            });
            throughCache.start();
            throughBuild.start();
            assertTrue(ready.await(10, TimeUnit.SECONDS),
                "the two lookups never reached the starting line, so nothing below proves anything");
            go.countDown();
            throughCache.join(TimeUnit.SECONDS.toMillis(10));
            throughBuild.join(TimeUnit.SECONDS.toMillis(10));

            assertNotNull(cached.get(), "the cache door answered null for a UUID that has a file");
            assertNotNull(built.get(), "the building door answered null for a UUID that has a file");
            lastCached = cached.get();
            lastBuilt = built.get();
            if (lastCached != lastBuilt) {
                twoHolders++;
            }
        }

        System.out.println("StorageTest oneUserPerDoor: " + twoHolders + " of 20 races handed the two doors two User "
                + "objects for one UUID");
        assertEquals(0, twoHolders,
            "the two doors built a user each in " + twoHolders + " of 20 races: one file had two holders, and the "
                + "caller whose user lost the cache put keeps a record the cache will never hand out again");
        assertSame(lastCached, lastBuilt,
            "two callers for one UUID were handed two User objects, so one record has two holders and every field one "
                + "of them writes is marshalled from its own copy");
        assertSame(lastCached, ess.getUsers().getUser(id),
            "the user the cache answers with is not one of the two the race was handed");
    }


    /**
     * The loader door is the one way into the map's construction that never reads the cache first, so it is exactly the
     * door a caller that is already holding a miss walks through. Ordered rather than hoped for: the cache door puts the
     * record, then the loader door asks for the same UUID, which is the state the losing thread of
     * {@link #aCacheLookupAndABuildForOneUuidAreHandedOneUser()} is in the instant it reaches the guard.
     */
    @Test
    public void aLoadAfterACachedLookupIsHandedTheCachedUser() throws Exception {
        final User cached = newUser("loaderDoor");
        final UUID id = cached.getConfigUUID();
        EssenceConfiguration.flushPendingWrites();

        assertSame(cached, ess.getUsers().getUser(id),
            "the cache door is not answering the record the player was handed, so the loader door below would not be "
                + "compared against the map's own user");

        final User loaded = ess.getUsers().load(id);

        assertSame(cached, loaded,
            "the loader door built a second User for a UUID the cache already held: the caller that reaches it with a "
                + "miss behind it is handed its own record, so one file has two holders and each of them marshals every "
                + "field from its own copy - whichever save lands second overwrites the other");
        assertSame(cached, ess.getUsers().getUser(id),
            "the cache answers with a different record after the load than before it, so the map now has two holders "
                + "for one UUID");
    }

    /** Waits on a latch without letting the interrupt escape as a checked exception. */
    private static void awaitLatch(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed, so the rest of the class would run "
                        + "on a path no writer can use: " + file);
        EssenceConfiguration.flushPendingWrites();
    }

    /**
     * The map's promise, made executable: one {@code User} per UUID. Two lookups of a record the cache no longer holds
     * have to be handed the same object.
     *
     * <p>While the second lookup built a second user, one record had two holders: every field one wrote was marshalled
     * from its own holder, so a walk over the user map and a player's own session could each save a picture that put
     * the other's change back. Two holders cannot be merged by a lock, which is why this belongs to the map and not to
     * the write path.</p>
     */
    @Test
    public void oneUuidIsOneUserWhicheverWayItIsAskedFor() {
        final User user = newUser("oneUserPerUuid");
        final UUID id = user.getConfigUUID();
        ess.getUsers().invalidate(id);

        final User first = ess.getUsers().loadUncachedUser(id);
        final User second = ess.getUsers().loadUncachedUser(id);

        assertNotNull(first, "the fixture has no record to look up, so the two lookups below prove nothing");
        assertSame(first, second,
            "two lookups of one UUID were handed two User objects, so a walk over the user map and a player's own "
                + "session can each hold a record for one file: every field one writes is marshalled from its own "
                + "holder, and the later write puts the other's change back to what it had read");
    }

    /**
     * A session that is happening now is never handed a record built from anything but the live player.
     *
     * <p>Guard rather than a red: with a live player in the server, both the by-UUID and the by-player lookup already
     * build from that player. What it pins is the shape JoJo required - the player-built object is the one published
     * for the UUID - so a later change that lets the file-built path answer first fails here instead of in a session.
     * </p>
     */
    @Test
    public void aLivePlayerIsHandedTheRecordBuiltFromThatPlayer() {
        final PlayerMock player = server.addPlayer("liveBaseOwner");
        final User cached = ess.getUser(player);
        ess.getUsers().invalidate(cached.getConfigUUID());

        final User byUuid = ess.getUsers().loadUncachedUser(player.getUniqueId());
        final User byPlayer = ess.getUsers().loadUncachedUser(player);

        assertNotNull(byUuid, "the fixture has no record for " + player.getName() + ", so nothing below proves anything");
        assertSame(byUuid, byPlayer,
            "the same player's record was handed out as two objects, so one session can write over the other's copy");
        assertSame(player, byPlayer.getBase(),
            "a live player was handed a User whose base is not that player: a stub answers isOnline() false and carries "
                + "no live metadata, so anything reading the base during the session sees a player who is not there");
    }

    /**
     * A live player's lookup takes the object that is the per-UUID winner, and its base is that player - whichever of
     * the two constructions got there first.
     *
     * <p>The window this pins is the one a plain-UUID caller opens: it builds from the file, the player arrives, its own
     * call waits for that construction instead of making a second one, and the record returned has to be the player's.
     * In this fixture both callers reach the live player through {@code server.getPlayer}, so the case pins the shape
     * rather than reproducing the join window, which needs a player the server does not yet answer for.</p>
     */
    @Test
    public void aUuidLookupRacingAPlayerLookupLeavesThePlayerAsTheBase() throws Exception {
        final PlayerMock player = server.addPlayer("racingBaseOwner");
        final User cached = ess.getUser(player);
        ess.getUsers().invalidate(cached.getConfigUUID());
        final CountDownLatch together = new CountDownLatch(1);
        final ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            final Future<User> byUuid = callers.submit(() -> {
                together.await();
                return ess.getUsers().loadUncachedUser(player.getUniqueId());
            });
            final Future<User> byPlayer = callers.submit(() -> {
                together.await();
                return ess.getUsers().loadUncachedUser(player);
            });
            together.countDown();
            final User fromUuid = byUuid.get(30, TimeUnit.SECONDS);
            final User fromPlayer = byPlayer.get(30, TimeUnit.SECONDS);

            assertNotNull(fromUuid, "the UUID lookup found no record for " + player.getName());
            assertNotNull(fromPlayer, "the player lookup found no record for " + player.getName());
            assertSame(player, fromPlayer.getBase(),
                "a live player's lookup was answered with a user whose base is not that player: that base answers "
                    + "isOnline() false and carries no live metadata, so anything reading it during the session sees a "
                    + "player who is not there");
            assertSame(player, ess.getUsers().loadUncachedUser(player.getUniqueId()).getBase(),
                "the lookup after the race was answered with a user whose base is not the live player");
        } finally {
            callers.shutdownNow();
        }
    }

    /**
     * Null from a lookup means one thing only: nothing exists for that UUID. A record on disk with no player online is a
     * user, not an absence.
     */
    @Test
    public void aRecordOnDiskIsAUserEvenWithNoPlayerOnline() {
        final PlayerMock player = server.addPlayer("offlineRecordOwner");
        final User user = ess.getUser(player);
        final UUID id = user.getConfigUUID();
        player.disconnect();
        TestTeardown.settleAsyncWork(server);
        ess.getUsers().invalidate(id);

        final User fromDisk = ess.getUsers().loadUncachedUser(id);

        assertNotNull(fromDisk, "a record on disk with its player offline was answered with null, which callers read as "
            + "'this player does not exist' and act on");
        assertEquals(id, fromDisk.getConfigUUID(), "the record read back has to be the one the UUID names");
    }

    private static User reloadFromDisk(final User user) {
        final PlayerMock base = (PlayerMock) user.getBase();
        user.cleanup();
        ess.getUsers().invalidate(base.getUniqueId());
        return ess.getUser(base);
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static String readFile(final File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    @Test
    public void lastSeenWorldIsRecordedOnAWorldChangeAndSurvivesTheDiskRoundTrip() {
        final World other = server.addSimpleWorld("lastSeenWorld");
        User user = newUser("worldWalker");
        final PlayerMock base = (PlayerMock) user.getBase();

        base.teleport(new Location(other, 0.5, 64.0, 0.5));
        server.getPluginManager().callEvent(new PlayerChangedWorldEvent(base, world));

        assertEquals("lastSeenWorld", user.getLastWorldSeen(),
                "the world change did not record the world the player moved into: if "
                        + "EssencePlayerListener#onPlayerChangedWorldLastSeen stopped writing the field, every screen "
                        + "that asks where a player was last answers with a stale world or none");

        user = reloadFromDisk(user);

        assertEquals("lastSeenWorld", user.getLastWorldSeen(),
                "the last-seen world did not survive the write and the fresh read from disk, so the field is only ever "
                        + "right until the user cache drops the instance it was written on");
    }

    @Test
    public void savedUserdataIsReadBackFromDisk() throws MaxMoneyException {
        User user = newUser("testPlayer1");
        user.setHome("home", new Location(world, 1, 2, 3));
        user.setMoney(new BigDecimal("123.45"));

        user = reloadFromDisk(user);

        assertTrue(user.getHomes().contains("home"), "the home was lost on the way to disk");
        final Location home = user.getHome("home");
        assertNotNull(home, "the home came back without a location");
        assertEquals(world.getName(), home.getWorld().getName());
        assertEquals(1.0, home.getX(), 0.0);
        assertEquals(2.0, home.getY(), 0.0);
        assertEquals(3.0, home.getZ(), 0.0);
        assertEquals(0, user.getMoney().compareTo(new BigDecimal("123.45")), "the balance was lost on the way to disk");
    }

    /**
     * A home the player's file refuses is not a home. {@code User#setHome} put the location in the holder and handed the
     * write to a queue that only logs a refusal, so {@code /sethome} answered with the coordinates and the next start
     * had no home there: the player teleports to a name the file never held.
     *
     * <p>The refusal is real rather than stubbed: the player's own data file is replaced by a directory, so no writer
     * can put bytes at that path.</p>
     */
    @Test
    public void aHomeTheFileRefusesIsNotServed() {
        final User user = newUser("homeRefused");
        final File file = userFile(user);
        final Location home = new Location(world, 11, 65, -4);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(),
                "the player's data file could not be cleared to stand a directory in for it: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
        try {
            assertThrows(IllegalStateException.class, () -> user.setHome("base", home),
                    "User#setHome answered as though it had stored a home the file would not keep");
        } finally {
            assertTrue(file.delete(),
                    "the directory standing in for the player's data file could not be removed, so the rest of the "
                            + "class would run on a file it cannot write: " + file);
        }

        assertFalse(user.getHomes().contains("base"),
                "a home the file refused is served by the store, so /home takes the player to coordinates the next "
                        + "start does not have");
    }

    @Test
    public void deletedHomeStaysDeleted() throws Exception {
        User user = newUser("testPlayer2");
        user.setHome("home", new Location(world, 4, 5, 6));
        user = reloadFromDisk(user);

        user.delHome("home");
        user = reloadFromDisk(user);

        assertFalse(user.getHomes().contains("home"), "the deleted home came back from disk");
    }

    @Test
    public void flagsAndScalarsRoundTrip() {
        User user = newUser("scalarPlayer");
        user.setNickname("ScalarNick");
        user.setTeleportEnabled(false);
        user.setAutoTeleportEnabled(true);
        user.setGodModeEnabled(true);
        user.setFlyModeEnabled(true);
        user.setMuted(true);
        user.setMuteReason("spamming chat");
        user.setJail("the-pit");
        user.setJailed(true);
        user.setSocialSpyEnabled(true);
        user.setGeoLocation("Karachi, PK");
        user.setPowerToolsEnabled(false);
        user.setAcceptingPay(false);
        user.setPromptingPayConfirm(false);
        user.setPromptingClearConfirm(false);
        user.setLastMessageReplyRecipient(false);
        user.setBaltopExemptCache(true);
        user.setShouting(false);

        user = reloadFromDisk(user);

        assertEquals("ScalarNick", user.getNickname(), "nickname");
        assertFalse(user.isTeleportEnabled(), "teleportenabled");
        assertTrue(user.isAutoTeleportEnabled(), "teleportauto");
        assertTrue(user.isGodModeEnabled(), "godmode");
        assertTrue(user.isFlyModeEnabled(), "flymode");
        assertTrue(user.isMuted(), "muted");
        assertEquals("spamming chat", user.getMuteReason(), "mute reason");
        assertEquals("the-pit", user.getJail(), "jail name");
        assertTrue(user.isJailed(), "jailed");
        assertTrue(user.isSocialSpyEnabled(), "socialspy");
        assertEquals("Karachi, PK", user.getGeoLocation(), "geolocation");
        assertFalse(user.arePowerToolsEnabled(), "powertoolsenabled");
        assertFalse(user.isAcceptingPay(), "accepting-pay");
        assertFalse(user.isPromptingPayConfirm(), "confirm pay");
        assertFalse(user.isPromptingClearConfirm(), "confirm clear");
        assertFalse(user.isLastMessageReplyRecipient(), "last message reply recipient");
        assertTrue(user.isBaltopExcludeCache(), "baltop-exempt");
        assertFalse(user.isShouting(), "shouting");
    }

    /**
     * A sentence written through {@code User#setJailState} is on disk when the call returns, and a fresh instance reads
     * it back. This is the round trip {@code EssenceConfiguration#writeNow} only has when it serialises the holder
     * first: for a user file the save hook is what turns the holder into the node, so a write-through that skipped the
     * hook would put the file back to its load-time contents - a sentence erased rather than kept.
     *
     * <p>Nothing is drained between the write and the read, because nothing is queued: the write is made on the
     * calling thread, and the reload below reads the file rather than the holder the write left behind.</p>
     */
    @Test
    public void aSentenceWrittenThroughIsOnDiskWhenTheCallReturns() {
        User user = newUser("jailWrittenThrough");
        final long deadline = 1_600_000_000_666L;

        user.setJailState(true, "the-pit", deadline, 42L);

        final String onDisk = readFile(userFile(user));
        assertNotNull(onDisk, "setJailState wrote nothing: the sentence exists only in the holder the caller holds");
        assertTrue(onDisk.contains("the-pit"),
                "the cell was missing from the file when setJailState returned, so the write was not made on the "
                        + "calling thread - or it wrote the node the user was loaded from instead of the holder it was "
                        + "just changed in; file was: " + onDisk);

        user = reloadFromDisk(user);

        assertTrue(user.isJailed(), "the flag did not survive the round trip, so a restart releases a jailed player");
        assertEquals("the-pit", user.getJail(), "the cell did not survive the round trip");
        assertEquals(deadline, user.getJailTimeout(), "the deadline did not survive the round trip");
        assertEquals(42L, user.getOnlineJailedTime(), "the played-tick clock did not survive the round trip");
    }

    @Test
    public void booleansThatDefaultToOnRoundTrip() {
        User user = newUser("onDefaultPlayer");
        user.setTeleportEnabled(true);
        user.setAutoTeleportEnabled(false);
        user.setGodModeEnabled(false);
        user.setFlyModeEnabled(false);
        user.setMuted(false);
        user.setJailed(false);
        user.setSocialSpyEnabled(false);
        user.setPowerToolsEnabled(true);
        user.setAcceptingPay(true);
        user.setShouting(true);

        user = reloadFromDisk(user);

        assertTrue(user.isTeleportEnabled(), "teleportenabled");
        assertFalse(user.isAutoTeleportEnabled(), "teleportauto");
        assertFalse(user.isGodModeEnabled(), "godmode");
        assertFalse(user.isFlyModeEnabled(), "flymode");
        assertFalse(user.isMuted(), "muted");
        assertFalse(user.isJailed(), "jailed");
        assertFalse(user.isSocialSpyEnabled(), "socialspy");
        assertTrue(user.arePowerToolsEnabled(), "powertoolsenabled");
        assertTrue(user.isAcceptingPay(), "accepting-pay");
        assertTrue(user.isShouting(), "shouting");
    }

    /**
     * A session record the file refuses is not a session. {@code User#setLastLogin} handed its write to a queue that
     * only logs a refusal, so {@code /seen} answered with a login time the file did not hold, and the inactivity
     * thresholds the cleanup reads were measured against a value the next start overwrote.
     *
     * <p>The refusal is real rather than stubbed: the player's own data file is replaced by a directory, so no writer
     * can put bytes at that path.</p>
     */
    @Test
    public void aSessionRecordTheFileRefusesIsNotServed() {
        final User user = newUser("sessionRefused");
        final File file = userFile(user);
        final long before = user.getLastLogin();
        assertTrue(before != 1_700_000_000_123L,
                "the fixture's login time is already the one this case writes, so a refused write could pass for a stored one");
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(),
                "the player's data file could not be cleared to stand a directory in for it: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
        try {
            assertThrows(IllegalStateException.class, () -> user.setLastLogin(1_700_000_000_123L),
                    "User#setLastLogin answered as though it had recorded a login the file would not keep");
        } finally {
            assertTrue(file.delete(),
                    "the directory standing in for the player's data file could not be removed, so the rest of the "
                            + "class would run on a file it cannot write: " + file);
        }

        assertEquals(before, user.getLastLogin(),
                "a login the file refused is served by the store, so /seen reports a time the next start does not have");
    }

    /**
     * A join whose login the file refuses still lets the player in, and still stops the save transaction.
     *
     * <p>{@code User#setLastLogin} throws when the disk refuses, and the join flow runs it inside a transaction that
     * only ends at the end of that flow. An escaping exception would skip {@code stopTransaction}, so every write the
     * rest of that player's session made would be dropped. Nobody typed a command on this path, so the flow logs the
     * refusal instead of answering it - and it still has to reach its {@code stopTransaction}.</p>
     */
    @Test
    public void aLoginTheFileRefusesAtJoinStillEndsTheTransaction() {
        final User user = cachedUser("joinRefused");
        final EssenceConfiguration config = configOf(user);
        replaceWithDirectory(userFile(user));
        try {
            server.getPluginManager().callEvent(new PlayerJoinEvent(user.getBase(), "joinRefused joined"));
            // The join listener schedules the flow off the calling thread, so the wait belongs inside the window the
            // file refuses in: restoring it first would let the flow write to a file that takes the write, and the
            // case would then be asserting about a refusal that never happened.
            TestTeardown.awaitSettled(server, "the join flow of " + user.getName() + " to finish");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals("joinRefused", user.getLastAccountName(),
                "the join flow never ran: recording the joining name is the first thing it does, so a case firing this "
                        + "event has to see that name before it can claim anything about the refused login");
        assertFalse(config.isTransaction(),
                "the join flow left its save transaction open when the login write was refused: every later write of "
                        + "that session would be dropped, and no player was told why");
    }

    /**
     * The same for the quit flow, which records the logout inside its own transaction before the player is disposed.
     */
    @Test
    public void aLogoutTheFileRefusesAtQuitStillEndsTheTransaction() {
        final User user = cachedUser("quitRefused");
        final EssenceConfiguration config = configOf(user);
        replaceWithDirectory(userFile(user));
        try {
            server.getPluginManager().callEvent(new PlayerQuitEvent(user.getBase(), "quitRefused left"));
        } finally {
            restoreFile(userFile(user));
            TestTeardown.awaitSettled(server, "the quit flow of " + user.getName() + " to finish");
        }
        assertFalse(config.isTransaction(),
                "the quit flow left its save transaction open when the logout write was refused, so a player who "
                        + "leaves on a full disk would silently stop every write made before they are disposed");
    }

    /**
     * A vanish records a logout time, and a refusal there must not stop the vanish: the player asked to disappear,
     * not to keep a timestamp, and there is no sender on this path to answer.
     */
    @Test
    public void aLogoutTheFileRefusesOnVanishIsCaught() {
        final User user = cachedUser("vanishRefused");
        final long before = user.getLastLogout();
        replaceWithDirectory(userFile(user));
        try {
            user.setHidden(true);
        } finally {
            restoreFile(userFile(user));
        }
        assertTrue(user.isHidden(),
                "the player was not vanished because the logout time could not be written: nothing on this path has a "
                        + "sender to refuse to, so the vanish has to stand");
        assertEquals(before, user.getLastLogout(), "the refused logout time is served by the store after a vanish");
    }

    /**
     * A shutdown ends every online player in turn, so one refused file must not leave the players after it running.
     *
     * <p>The loop takes the online players in the order the server hands them back, so the case reads that order
     * instead of assuming one: the player it makes refuse is the first one the loop will reach, and the player whose
     * session has to be written afterwards is the last. A first-versus-last assertion is the only version of this
     * that cannot pass on a lucky ordering.</p>
     */
    @Test
    public void aLogoutTheFileRefusesAtShutdownDoesNotLeaveThePlayersAfterItBehind() {
        cachedUser("shutdownRefused");
        cachedUser("shutdownLast");
        final List<User> online = new ArrayList<>();
        for (final User user : ess.getOnlineUsers()) {
            online.add(user);
        }
        assertTrue(online.size() >= 2,
                "the fixture needs a player after the refused one, or the shutdown has nothing left to end: " + online);

        final User refused = online.get(0);
        final User last = online.get(online.size() - 1);
        final File lastFile = userFile(last);
        replaceWithDirectory(userFile(refused));
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!lastFile.exists() || lastFile.delete(),
                "the last player's data file could not be cleared, so the case could not tell a write from a leftover: "
                        + lastFile);
        try {
            ess.shutdownUsers(true);
        } finally {
            restoreFile(userFile(refused));
            TestTeardown.awaitSettled(server, "the shutdown of " + refused.getName() + " and " + last.getName()
                    + " to finish");
        }
        assertTrue(lastFile.isFile(),
                "the shutdown stopped at " + refused.getName() + "'s refused file, so the session of "
                        + last.getName() + ", the last player in the loop, was never written");
    }

    /**
     * A nickname the file refuses has not been stored: {@code /nick} answered with the new name, every chat line used
     * it, and the next start had the old one back.
     *
     * <p>{@code User#setNickname} handed the write to a queue that only logs a refusal, so the store served a name the
     * file did not keep. The refusal is real rather than stubbed: the player's own data file is replaced by a
     * directory.</p>
     */
    @Test
    public void aNicknameTheFileRefusesIsNotServed() {
        final User user = newUser("nickRefused");
        final String before = user.getNickname();
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setNickname("RefusedNick"),
                    "User#setNickname answered as though it had stored a nickname the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(before, user.getNickname(),
                "a nickname the file refused is served by the store, so /nick reports a name the next start does not "
                        + "have and every chat line carries it");
    }

    /**
     * The join flow clears a stale nickname when the account was renamed while its player was away, and it does that
     * inside the transaction that only stops at the end of the flow: a refusal there has to be caught, or the rest of
     * the join is skipped and every later write of that session is dropped.
     */
    @Test
    public void aRefusedNicknameResetAtJoinStillEndsTheTransaction() {
        final User user = cachedUser("nickResetRefused");
        final EssenceConfiguration config = configOf(user);
        setResetNickOnNameChange(true);
        assertTrue(ess.getSettings().isResetNickOnNameChange(),
                "the fixture could not turn reset-nick-on-name-change on, so the join flow would read the old value "
                        + "and this case would assert on a branch it never reaches");
        user.setNickname("StaleNick");
        user.setLastAccountName("PreviousAccountName");
        EssenceConfiguration.flushPendingWrites();

        // The branch has to be proved to run at all, or the case below would pass on a join that never reaches it:
        // one join with a writable file clears the stale name, which is the behaviour the refused one has to keep.
        // The join listener this fixture registers schedules the flow off the calling thread, so the proof waits for
        // the flow rather than reading a record it has not written yet.
        server.getPluginManager().callEvent(new PlayerJoinEvent(user.getBase(), "nickResetRefused joined"));
        TestTeardown.awaitSettled(server, "the first join of " + user.getName() + " to finish");
        assertEquals("nickResetRefused", user.getLastAccountName(),
                "the join flow never ran: recording the joining name is the first thing it does, so a case firing this "
                        + "event has to see that name before it can claim anything about the reset");
        assertNull(user.getNickname(),
                "the fixture never reached the nickname reset: with reset-nick-on-name-change on and the account "
                        + "renamed since the last join, the join flow has to clear the nickname");
        user.setNickname("StaleNick");
        user.setLastAccountName("PreviousAccountName");
        EssenceConfiguration.flushPendingWrites();

        replaceWithDirectory(userFile(user));
        try {
            server.getPluginManager().callEvent(new PlayerJoinEvent(user.getBase(), "nickResetRefused joined"));
            // The flow runs off the calling thread, so it is waited for here rather than in the finally: restoring the
            // file or turning the setting off first would leave the flow writing to a file that takes the write.
            TestTeardown.awaitSettled(server, "the join flow of " + user.getName() + " to finish");
        } finally {
            restoreFile(userFile(user));
            setResetNickOnNameChange(false);
        }
        assertFalse(config.isTransaction(),
                "the join flow left its save transaction open when the nickname reset was refused, so every later "
                        + "write of that session would be dropped");
        assertEquals("StaleNick", user.getNickname(),
                "the nickname reset the file refused is served by the store: the player is shown a name that is gone "
                        + "at the next start");
    }

    /**
     * A social-spy toggle the file refuses has not been stored: the moderator is told it is on, the chat repeats they
     * were promised never arrive, and the next start has it off again.
     */
    @Test
    public void aSocialSpyToggleTheFileRefusesIsNotServed() {
        final User user = newUser("socialSpyRefused");
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setSocialSpyEnabled(true),
                    "User#setSocialSpyEnabled answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertFalse(user.isSocialSpyEnabled(), "a social-spy toggle the file refused is served by the store");
    }

    /**
     * The same for god mode, which is the one toggle a server operator can be certain was never written: the player
     * was invulnerable for a session the file says nothing about.
     */
    @Test
    public void aGodModeToggleTheFileRefusesIsNotServed() {
        final User user = newUser("godModeRefused");
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setGodModeEnabled(true),
                    "User#setGodModeEnabled answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertFalse(user.isGodModeEnabled(), "a god-mode toggle the file refused is served by the store");
    }

    /**
     * A vanish records its logout time on the way, and a file that refuses that write must not leave the player
     * half-vanished: the hiding, the metadata and the vanished list are what the moderator asked for, and the
     * timestamp is bookkeeping.
     */
    @Test
    public void aVanishWhoseLogoutTimeTheFileRefusesStillVanishes() {
        final User user = cachedUser("vanishRefusedPlayer");
        replaceWithDirectory(userFile(user));
        try {
            user.setVanished(true);
            // Read the state before the finally lifts the vanish: the case is about the toggle landing, not about
            // whether it survives being turned back off.
            assertTrue(user.isVanished(),
                    "the player was not vanished because the logout time could not be written, so the one thing the "
                            + "moderator asked for did not happen");
            assertTrue(user.isHidden(),
                    "the player vanished without being hidden, so every other player still sees them in the world");
        } finally {
            restoreFile(userFile(user));
            user.setVanished(false);
        }
    }

    /**
     * The join flow turns off a social-spy setting its player may no longer use, inside the transaction that only
     * stops at the end of the flow: a refused write there must not skip the rest of the join.
     */
    @Test
    public void aRefusedSocialSpyCleanupAtJoinStillEndsTheTransaction() {
        final User user = cachedUser("socialSpyJoinRefused");
        final EssenceConfiguration config = configOf(user);
        user.setSocialSpyEnabled(true);
        EssenceConfiguration.flushPendingWrites();
        replaceWithDirectory(userFile(user));
        try {
            server.getPluginManager().callEvent(new PlayerJoinEvent(user.getBase(), "socialSpyJoinRefused joined"));
            TestTeardown.awaitSettled(server, "the join flow of " + user.getName() + " to finish");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals("socialSpyJoinRefused", user.getLastAccountName(),
                "the join flow never ran, so this case cannot claim anything about its clean-up");
        assertFalse(config.isTransaction(),
                "the join flow left its save transaction open when the social-spy clean-up was refused, so every "
                        + "later write of that session would be dropped");
    }

    /**
     * Fly mode's clean-up is the branch ten lines below that one, and it had no guard: the flow has no try/finally, so
     * a refused release there skipped <em>every</em> branch after it and {@code stopTransaction} with them — the
     * session then runs with saving paused, dropping each write the player makes until the next start.
     */
    @Test
    public void aRefusedFlyCleanupAtJoinStillEndsTheTransaction() {
        final User user = cachedUser("flyJoinRefused");
        final EssenceConfiguration config = configOf(user);
        user.setFlyModeEnabled(true);
        EssenceConfiguration.flushPendingWrites();
        replaceWithDirectory(userFile(user));
        try {
            try {
                server.getPluginManager().callEvent(new PlayerJoinEvent(user.getBase(), "flyJoinRefused joined"));
                TestTeardown.awaitSettled(server, "the join flow of " + user.getName() + " to finish");
            } catch (final IllegalStateException escaped) {
                // The flow runs on its own thread, so today the refusal surfaces out of the wait rather than the
                // event call: the assertions below are what this case is about, not which thread the throw landed on.
            }
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals("flyJoinRefused", user.getLastAccountName(),
                "the join flow never ran, so this case cannot claim anything about its clean-up");
        assertFalse(config.isTransaction(),
                "the join flow left its save transaction open when the fly-mode clean-up was refused, so every later "
                        + "write of that session would be dropped: the player joins, plays, earns and keeps nothing "
                        + "until the next start");
    }

    /**
     * A teleport toggle the file refuses has not been stored: the player is told teleports are off, the server still
     * teleports them, and the next start has the setting back the way it was.
     */
    @Test
    public void aTeleportToggleTheFileRefusesIsNotServed() {
        final User user = newUser("teleportRefused");
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setTeleportEnabled(false),
                    "User#setTeleportEnabled answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertTrue(user.isTeleportEnabled(), "a teleport toggle the file refused is served by the store");
    }

    /**
     * The same for auto-teleport, which is the setting a player turns on to have requests accepted for them.
     */
    @Test
    public void anAutoTeleportToggleTheFileRefusesIsNotServed() {
        final User user = newUser("autoTeleportRefused");
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setAutoTeleportEnabled(true),
                    "User#setAutoTeleportEnabled answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertFalse(user.isAutoTeleportEnabled(), "an auto-teleport toggle the file refused is served by the store");
    }

    /**
     * A power-tool toggle the file refuses has not been stored: the player is told their tools are live, the next
     * start has them off, and every tool they bind in between does nothing after a restart.
     */
    @Test
    public void aPowerToolToggleTheFileRefusesIsNotServed() {
        final User user = newUser("powerToolRefused");
        final boolean before = user.arePowerToolsEnabled();
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setPowerToolsEnabled(!before),
                    "User#setPowerToolsEnabled answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(before, user.arePowerToolsEnabled(), "a power-tool toggle the file refused is served by the store");
    }

    /**
     * A pay toggle the file refuses has not been stored: the player is told other players can pay them, and the next
     * start has `/pay` refusing again.
     */
    @Test
    public void aPayToggleTheFileRefusesIsNotServed() {
        final User user = newUser("acceptingPayRefused");
        final boolean before = user.isAcceptingPay();
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setAcceptingPay(!before),
                    "User#setAcceptingPay answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(before, user.isAcceptingPay(), "a pay toggle the file refused is served by the store");
    }

    /**
     * The same for the confirmation a player turns on so a mistyped `/pay` cannot take money they did not mean to
     * send: a prompt that is not stored is a payment that goes out on one keystroke after the next start.
     */
    @Test
    public void aPayConfirmToggleTheFileRefusesIsNotServed() {
        final User user = newUser("payConfirmRefused");
        final boolean before = user.isPromptingPayConfirm();
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setPromptingPayConfirm(!before),
                    "User#setPromptingPayConfirm answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(before, user.isPromptingPayConfirm(),
                "a pay-confirmation toggle the file refused is served by the store");
    }

    /**
     * And the confirmation on `/clear`, where an unstored prompt empties a whole inventory on one command.
     */
    @Test
    public void aClearConfirmToggleTheFileRefusesIsNotServed() {
        final User user = newUser("clearConfirmRefused");
        final boolean before = user.isPromptingClearConfirm();
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setPromptingClearConfirm(!before),
                    "User#setPromptingClearConfirm answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(before, user.isPromptingClearConfirm(),
                "a clear-confirmation toggle the file refused is served by the store");
    }

    /**
     * A shout toggle the file refuses is not served: the player is told their chat shouts while the next start has
     * their ordinary chat back, which reads as the server losing a setting they set twice.
     */
    @Test
    public void aShoutToggleTheFileRefusesIsNotServed() {
        final User user = newUser("shoutRefused");
        user.setShouting(true);
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setShouting(false),
                    "User#setShouting answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertTrue(user.isShouting(),
                "a shout toggle the file refused is served by the store; the setting it held was true");
    }

    /**
     * The baltop exemption cache is written from inside a run of the balance ranking rather than from a command, so
     * the refusal has no sender to reach; what it does mean is that the cache must not take the value the file
     * rejected, because the ranking trusts it for every offline player.
     */
    @Test
    public void aBaltopExemptionCacheTheFileRefusesIsNotServed() {
        final User user = newUser("baltopExemptRefused");
        user.setBaltopExemptCache(true);
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setBaltopExemptCache(false),
                    "User#setBaltopExemptCache answered as though it had stored a setting the file would not keep");
        } finally {
            restoreFile(userFile(user));
        }
        assertTrue(user.isBaltopExcludeCache(),
                "a baltop exemption cache the file refused is served by the store");
    }

    /**
     * A kit's use time the file refuses is not served: the player would be told the kit is on cooldown from a time
     * the next start does not know about, or worse, be handed the kit again immediately after a refusal that looked
     * like it had recorded the use.
     */
    @Test
    public void aKitTimeTheFileRefusesIsNotServed() {
        final User user = newUser("kitTimeRefused");
        user.setKitTimestamp("daily", 1_600_000_000_888L);
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setKitTimestamp("daily", 1_700_000_000_000L),
                    "User#setKitTimestamp answered as though it had stored a use the file would not");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(1_600_000_000_888L, user.getKitTimestamp("daily"),
                "a kit time the file refused is served by the store");
    }

    /**
     * The key a refusal must not leave behind: a kit this player has never used has no time at all, and a refused
     * first use that stayed in the map would start a cooldown the file cannot end.
     */
    @Test
    public void aKitTimeTheFileRefusesLeavesNoRecordOfAFirstUse() {
        final User user = newUser("kitFirstUseRefused");
        assertEquals(0L, user.getKitTimestamp("weekly"), "the fixture expects a kit this player has never used");
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class, () -> user.setKitTimestamp("weekly", 1_700_000_000_000L),
                    "User#setKitTimestamp answered as though it had stored a first use the file would not");
        } finally {
            restoreFile(userFile(user));
        }
        assertEquals(0L, user.getKitTimestamp("weekly"),
                "a refused first use is served by the store as a used kit");
    }

    /**
     * A command cooldown the file refuses is not served: the command was already run, so the cooldown is the only
     * thing in question, and one that exists only in memory lets the same command be run again until the restart.
     */
    @Test
    public void aCommandCooldownTheFileRefusesIsNotServed() {
        final User user = newUser("cooldownRefused");
        replaceWithDirectory(userFile(user));
        try {
            assertThrows(IllegalStateException.class,
                    () -> user.addCommandCooldown(Pattern.compile("heal"),
                            new Date(System.currentTimeMillis() + 60_000L), true),
                    "User#addCommandCooldown answered as though it had stored a cooldown the file would not");
        } finally {
            restoreFile(userFile(user));
        }
        assertTrue(user.getCommandCooldowns().isEmpty(),
                "a command cooldown the file refused is served by the store");
    }

    /**
     * The heal cooldown stamp is written through the refusing path: the heal has already happened, so the stamp stays
     * for the session and a refusal is a WARNING naming the player, the way the teleport stamp's own refusal is.
     */
    @Test
    public void aHealStampTheFileRefusesIsKeptAndNamed() {
        final User user = newUser("healStampRefused");
        final long stamp = 1_700_000_000_123L;
        final Warnings warnings = new Warnings();
        final Logger logger = Logger.getLogger(ess.getName());
        logger.addHandler(warnings);
        replaceWithDirectory(userFile(user));
        try {
            user.setLastHealTimestamp(stamp);
            EssenceConfiguration.flushPendingWrites();
        } finally {
            logger.removeHandler(warnings);
            restoreFile(userFile(user));
        }
        assertEquals(stamp, user.getLastHealTimestamp(),
            "the heal stamp was dropped rather than kept for the session: /heal has already happened, so the stamp is "
                + "the only thing in question and losing it lets the same player heal again");
        assertFalse(warnings.naming(user.getName()).isEmpty(),
            "the refused heal stamp was handed to the write queue, which logs without a name, so nothing in the log "
                + "says whose cooldown was lost: every WARNING this case saw was " + warnings.all());
    }

    /** Collects the WARNING lines the plugin logs while a case runs. */
    private static final class Warnings extends Handler {

        private final List<String> lines = new ArrayList<>();

        @Override
        public void publish(final LogRecord record) {
            if (record.getLevel() == Level.WARNING && record.getMessage() != null) {
                this.lines.add(record.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        private List<String> naming(final String name) {
            final List<String> named = new ArrayList<>();
            for (final String line : this.lines) {
                if (line.contains(name)) {
                    named.add(line);
                }
            }
            return named;
        }

        private List<String> all() {
            return this.lines;
        }
    }

    /**
     * A cooldown the server deliberately keeps in memory only - {@code command-cooldowns} entries that are not
     * persistent - must still be recorded, because there is no file for it to agree with.
     */
    @Test
    public void aCommandCooldownThatIsNotPersistedIsServedWithoutTheFile() {
        final User user = newUser("cooldownMemoryOnly");
        replaceWithDirectory(userFile(user));
        try {
            user.addCommandCooldown(Pattern.compile("heal"),
                    new Date(System.currentTimeMillis() + 60_000L), false);
        } finally {
            restoreFile(userFile(user));
        }
        assertFalse(user.getCommandCooldowns().isEmpty(),
                "a cooldown kept in memory only was refused because the file could not take it");
    }

    @Test
    public void timestampsAndCountersRoundTrip() {
        User user = newUser("timestampPlayer");
        user.setLastLogin(1_600_000_000_111L);
        user.setLastLogout(1_600_000_000_222L);
        user.setLastTeleportTimestamp(1_600_000_000_333L);
        user.setLastHealTimestamp(1_600_000_000_444L);
        user.setMuteTimeout(1_600_000_000_555L);
        user.setJailTimeout(1_600_000_000_666L);
        user.setOnlineJailedTime(1_600_000_000_777L);
        user.setKitTimestamp("daily", 1_600_000_000_888L);
        user.setKitTimestamp("weekly", 1_600_000_000_999L);
        user.addCommandCooldown(Pattern.compile("heal"), new Date(1_600_000_001_000L), true);

        user = reloadFromDisk(user);

        assertEquals(1_600_000_000_111L, user.getLastLogin(), "last login");
        assertEquals(1_600_000_000_222L, user.getLastLogout(), "last logout");
        assertEquals(1_600_000_000_333L, user.getLastTeleportTimestamp(), "last teleport");
        assertEquals(1_600_000_000_444L, user.getLastHealTimestamp(), "last heal");
        assertEquals(1_600_000_000_555L, user.getMuteTimeout(), "mute timeout");
        assertEquals(1_600_000_000_666L, user.getJailTimeout(), "jail timeout");
        assertEquals(1_600_000_000_777L, user.getOnlineJailedTime(), "online jail time");
        assertEquals(1_600_000_000_888L, user.getKitTimestamp("daily"), "kit timestamp: daily");
        assertEquals(1_600_000_000_999L, user.getKitTimestamp("weekly"), "kit timestamp: weekly");
        assertEquals(new Date(1_600_000_001_000L), user.getCommandCooldownExpiry("heal"), "command cooldown");
        assertNull(user.getCommandCooldownExpiry("spawn"), "an unrelated command must not pick up a cooldown");
    }

    @Test
    public void loginAddressIsWrittenAlongsideTheTimestamp() {
        final PlayerMock player = server.addPlayer("addressPlayer");
        player.setAddress(new InetSocketAddress("203.0.113.7", 25565));
        User user = ess.getUser(player);
        awaitJoinSettled(user);
        user.cleanup();
        user.setLastLogin(1_600_000_002_000L);

        user = reloadFromDisk(user);

        assertEquals(1_600_000_002_000L, user.getLastLogin(), "last login");
        assertEquals("203.0.113.7", user.getLastLoginAddress(), "last login address");
    }

    @Test
    public void collectionsRoundTrip() {
        User user = newUser("collectionPlayer");
        final UUID firstIgnore = UUID.randomUUID();
        final UUID secondIgnore = UUID.randomUUID();
        final UUID mailSender = UUID.randomUUID();

        user.setUnlimited(new ItemStack(Material.DIRT), true);
        user.setUnlimited(new ItemStack(Material.STONE), true);
        user.setPowertool(new ItemStack(Material.STICK), Arrays.asList("say hello", "spawn"));
        user.setIgnoredPlayerUUIDs(Arrays.asList(firstIgnore, secondIgnore));
        user.addPastUsername("FirstPastName");
        user.addPastUsername("SecondPastName");

        final ArrayList<MailMessage> mails = new ArrayList<>();
        mails.add(new MailMessage(false, false, "MailSender", mailSender, 1_600_000_003_000L, 0L, "you have mail"));
        user.setMailList(mails);

        user = reloadFromDisk(user);

        assertTrue(user.getUnlimited().contains(Material.DIRT), "unlimited: dirt");
        assertTrue(user.getUnlimited().contains(Material.STONE), "unlimited: stone");
        assertEquals(Arrays.asList("say hello", "spawn"), user.getPowertool(Material.STICK), "powertools");
        assertTrue(user._getIgnoredPlayers().contains(firstIgnore), "ignore list: first entry");
        assertTrue(user._getIgnoredPlayers().contains(secondIgnore), "ignore list: second entry");
        assertEquals(Arrays.asList("SecondPastName", "FirstPastName"), user.getPastUsernames(), "past usernames");

        final List<MailMessage> reloaded = user.getMailMessages();
        assertEquals(1, reloaded.size(), "mail count");
        final MailMessage mail = reloaded.get(0);
        assertEquals("you have mail", mail.getMessage(), "mail body");
        assertFalse(mail.isRead(), "mail read flag");
        assertFalse(mail.isLegacy(), "mail legacy flag");
        assertEquals("MailSender", mail.getSenderUsername(), "mail sender name");
        assertEquals(mailSender, mail.getSenderUUID(), "mail sender uuid");
        assertEquals(1_600_000_003_000L, mail.getTimeSent(), "mail timestamp");
        assertEquals(1, user.getUnreadMailAmount(), "unread mail count");
    }

    @Test
    public void locationsRoundTrip() {
        User user = newUser("locationPlayer");
        user.setLastLocation(new Location(world, 12.5, 64.25, -3.75, 90.0f, 45.0f));
        user.setLogoutLocation(new Location(world, -8.0, 30.0, 4.0, 180.0f, -10.0f));

        user = reloadFromDisk(user);

        final Location last = user.getLastLocation();
        assertNotNull(last, "last location");
        assertEquals(world.getName(), last.getWorld().getName());
        assertEquals(12.5, last.getX(), 1.0e-9);
        assertEquals(64.25, last.getY(), 1.0e-9);
        assertEquals(-3.75, last.getZ(), 1.0e-9);
        assertEquals(90.0f, last.getYaw(), 1.0e-6f);
        assertEquals(45.0f, last.getPitch(), 1.0e-6f);

        final Location logout = user.getLogoutLocation();
        assertNotNull(logout, "logout location");
        assertEquals(world.getName(), logout.getWorld().getName());
        assertEquals(-8.0, logout.getX(), 1.0e-9);
        assertEquals(30.0, logout.getY(), 1.0e-9);
        assertEquals(4.0, logout.getZ(), 1.0e-9);
        assertEquals(180.0f, logout.getYaw(), 1.0e-6f);
        assertEquals(-10.0f, logout.getPitch(), 1.0e-6f);
    }

    @Test
    public void identityAndNpcFieldsRoundTrip() {
        User user = newUser("identityPlayer");
        user.setLastAccountName("StorageRenamed");
        user.addPastUsername("BeforeTheRename");
        user._setAfk(true);

        user = reloadFromDisk(user);

        assertEquals("StorageRenamed", user.getLastAccountName(), "last account name");
        // The join records the name the account has now, and renaming prepends the previous one, so the history
        // is the rename the test made and then the name the join itself had recorded.
        assertEquals(Arrays.asList("BeforeTheRename", "identityPlayer"), user.getPastUsernames(), "past usernames");
        assertTrue(user.isAfk(), "afk");
    }

    @Test
    public void npcFlagRoundTrips() {
        User user = newUser("npcPlayer");
        user.setNPC(true);

        user = reloadFromDisk(user);

        assertTrue(user.isNPC(), "npc flag");
    }

    @Test
    public void untouchedUserKeepsDefaultsInsteadOfAnotherUsersValues() throws MaxMoneyException {
        User touched = newUser("touchedPlayer");
        touched.setNickname("TouchedNick");
        touched.setMoney(new BigDecimal("77.00"));
        touched.setHome("home", new Location(world, 9, 9, 9));
        touched.setMuted(true);
        touched.setMuteReason("touched reason");
        touched.setJailed(true);
        touched.setGodModeEnabled(true);
        touched.setFlyModeEnabled(true);
        touched.setSocialSpyEnabled(true);
        touched.setGeoLocation("Lahore, PK");
        touched.setIgnoredPlayerUUIDs(Arrays.asList(UUID.randomUUID()));
        touched.setKitTimestamp("daily", 1_600_000_004_000L);
        touched.setLastLogout(1_600_000_005_000L);

        User untouched = newUser("untouchedPlayer");
        touched = reloadFromDisk(touched);
        untouched = reloadFromDisk(untouched);

        assertEquals("TouchedNick", touched.getNickname(), "the touched user keeps its nickname");
        assertEquals(0, touched.getMoney().compareTo(new BigDecimal("77.00")), "the touched user keeps its balance");

        assertNull(untouched.getNickname(), "nickname must not leak from another user");
        assertNull(untouched.getMuteReason(), "mute reason must not leak from another user");
        assertNull(untouched.getJail(), "jail name must not leak from another user");
        assertNull(untouched.getGeoLocation(), "geolocation must not leak from another user");
        assertTrue(untouched.getHomes().isEmpty(), "homes must not leak from another user");
        assertTrue(untouched._getIgnoredPlayers().isEmpty(), "ignore list must not leak from another user");
        assertEquals(0, untouched.getMailAmount(), "mail must not leak from another user");
        assertEquals(0, untouched.getMoney().compareTo(ess.getSettings().getStartingBalance()), "balance must be the starting balance");
        assertFalse(untouched.isMuted(), "muted must stay at its default");
        assertFalse(untouched.isJailed(), "jailed must stay at its default");
        assertFalse(untouched.isGodModeEnabled(), "godmode must stay at its default");
        assertFalse(untouched.isFlyModeEnabled(), "flymode must stay at its default");
        assertFalse(untouched.isSocialSpyEnabled(), "socialspy must stay at its default");
        assertEquals(0L, untouched.getKitTimestamp("daily"), "kit delay must stay at its default");
        assertEquals(0L, untouched.getLastLogout(), "last logout must stay at its default");
        assertEquals(((PlayerMock) untouched.getBase()).getAddress().getAddress().getHostAddress(),
                untouched.getLastLoginAddress(), "the join records this player's own address, never another user's");
        assertEquals(0, untouched.getUnreadMailAmount(), "unread mail must stay at its default");
    }

    @Test
    public void settingsDerivedDefaultsComeBackFromSettings() {
        User user = newUser("settingsDefaultPlayer");

        user = reloadFromDisk(user);

        assertEquals(ess.getSettings().isShoutDefault(), user.isShouting(), "shouting falls back to the configured default");
        assertEquals(ess.getSettings().isConfirmCommandEnabledByDefault("pay"), user.isPromptingPayConfirm(), "pay confirmation falls back to the configured default");
        assertEquals(ess.getSettings().isConfirmCommandEnabledByDefault("clearinventory"), user.isPromptingClearConfirm(), "clear confirmation falls back to the configured default");
        assertEquals(ess.getSettings().isLastMessageReplyRecipient(), user.isLastMessageReplyRecipient(), "reply recipient falls back to the configured default");
        assertTrue(user.isTeleportEnabled(), "teleport is enabled for a fresh user");
        assertFalse(user.isAutoTeleportEnabled(), "auto teleport is disabled for a fresh user");
        assertTrue(user.arePowerToolsEnabled(), "powertools are enabled for a fresh user");
        assertTrue(user.isAcceptingPay(), "pay is accepted by a fresh user");
        assertFalse(user.isBaltopExcludeCache(), "baltop exclusion is off for a fresh user");
        assertEquals(0, user.getMoney().compareTo(ess.getSettings().getStartingBalance()), "fresh money is the starting balance");
        assertFalse(user.hasHome(), "a fresh user has no homes");
    }

    @Test
    public void resetRemovesTheFileAndTheReloadedUserIsEmpty() throws MaxMoneyException {
        User user = newUser("resetCleanPlayer");
        user.setNickname("ResetNick");
        user.setMoney(new BigDecimal("500.00"));
        user.setHome("home", new Location(world, 1, 2, 3));
        user.cleanup();

        final File file = userFile(user);
        assertTrue(file.isFile(), "the userdata file was never written, so the reset below has nothing to remove");

        user.reset();
        assertFalse(file.isFile(), "the reset left the userdata file behind");

        user = reloadFromDisk(user);

        assertTrue(user.getHomes().isEmpty(), "the reset user was reloaded with the home it was reset from");
        assertNull(user.getNickname(), "the reset user was reloaded with the nickname it was reset from");
        assertEquals(0, user.getMoney().compareTo(ess.getSettings().getStartingBalance()),
                "the reset user was reloaded with the balance it was reset from");
    }

    @Test
    public void aSaveQueuedBehindTheResetDoesNotRecreateTheFile() throws MaxMoneyException {
        final User user = newUser("resetSavePlayer");
        user.setNickname("NicknameThatMustNotComeBack");
        user.setMoney(new BigDecimal("42.50"));
        user.setHome("home", new Location(world, 1, 2, 3));
        user.cleanup();

        final File file = userFile(user);
        assertTrue(file.isFile(), "the userdata file was never written, so the reset below has nothing to remove");

        user.reset();
        assertFalse(file.isFile(), "the reset left the userdata file behind");

        // A command handler or any other holder of this instance can still ask it to write. The reset closed the
        // configuration, so the write is refused where the caller can see it instead of being dropped by the queue -
        // and either way nothing may put the player's old data back.
        assertThrows(IllegalStateException.class, () -> user.setHome("afterReset", new Location(world, 7, 8, 9)),
                "User#setHome answered as though it had stored a home in a file the reset had closed");
        user.save();
        EssenceConfiguration.flushPendingWrites();

        assertFalse(file.isFile(), "a save that came after the reset recreated the userdata file");

        final User reloaded = reloadFromDisk(user);
        assertTrue(reloaded.getHomes().isEmpty(), "the home written after the reset came back from disk");
        assertNull(reloaded.getNickname(), "the nickname of the reset user came back from disk");
    }

    @Test
    public void aWriteQueuedBehindTheResetDoesNotBringTheFileBack() throws Exception {
        final User user = newUser("resetQueuedWritePlayer");
        user.setHome("home", new Location(world, 1, 2, 3));
        user.cleanup();

        final File file = userFile(user);
        assertTrue(file.isFile(), "the userdata file was never written, so the reset below has nothing to remove");

        final HeldFileMonitor held = holdTheFileMonitor(fileMonitorOf(user));
        final CountDownLatch resetDone = new CountDownLatch(1);
        final Thread reset = new Thread(() -> {
            user.reset();
            resetDone.countDown();
        });
        reset.setDaemon(true);
        try {
            user.setGeoLocation("QueuedGeoLocation");
            reset.start();
            assertFalse(resetDone.await(1, TimeUnit.SECONDS),
                    "the reset deleted the user's file while a write to it was still to come, so that write lands after the delete and puts the player's data back: the delete has to be taken under the monitor the writer holds");
        } finally {
            held.release();
        }
        reset.join(TimeUnit.SECONDS.toMillis(10));
        assertTrue(resetDone.await(10, TimeUnit.SECONDS), "the reset never finished once the write it waits for was released");
        EssenceConfiguration.flushPendingWrites();

        assertFalse(file.isFile(), "the write that was queued behind the reset recreated the userdata file");
        assertNull(reloadFromDisk(user).getGeoLocation(),
                "the geolocation queued behind the reset came back from disk after it");
    }

    /**
     * The user cache can drop an instance while its write is still queued — size, expiry and soft values all remove
     * entries the server never asked it to remove — and the next lookup builds a second configuration over the same
     * file. That instance's write counter and file monitor are its own, so a {@code load()} that only consults its own
     * counter parses the bytes the first instance's queued write has not replaced yet, and the balance it reads is the
     * one the write is about to change.
     *
     * <p>The write queue is held by a task waiting on a latch, so the write provably cannot have landed while the
     * replacement is built, and the replacement is built on its own thread so a load that waits for the write can be
     * told from one that reads straight past it. No test here sleeps or races the executor thread.</p>
     */
    @Test
    public void anInstanceRebuiltAfterCacheEvictionWaitsForTheFileItWouldOtherwiseParseTooEarly() throws Exception {
        final User user = newUser("evictionQueuedPlayer");
        final File file = userFile(user);
        final User[] rebuilt = new User[1];
        final CountDownLatch rebuiltDone = new CountDownLatch(1);
        final Thread rebuild;
        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            user.setGeoLocation("EvictedQueued");
            assertFalse(String.valueOf(readFile(file)).contains("EvictedQueued"),
                    "the geolocation reached the file before the cache dropped the instance, so this test is not exercising a rebuild that parses bytes a queued write has not replaced: the write queue was held by a task waiting on a latch");

            // The removal a soft-value, size or expiry eviction performs, and it does not flush: the instance stays
            // open, so whoever still holds it can keep writing the file it no longer owns alone.
            ess.getUsers().invalidate(user.getConfigUUID());
            rebuild = new Thread(() -> {
                rebuilt[0] = ess.getUser(user.getBase());
                rebuiltDone.countDown();
            });
            rebuild.setDaemon(true);
            rebuild.start();
            assertFalse(rebuiltDone.await(1, TimeUnit.SECONDS),
                    "the second configuration parsed the file while a write the first instance had queued was still waiting, so it read the balance that write was about to replace: a load has to wait for the file's queued writes, whichever instance queued them");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }
        rebuild.join(TimeUnit.SECONDS.toMillis(10));

        assertNotNull(rebuilt[0], "the user map built no replacement instance, so the eviction path was never exercised");
        assertEquals("EvictedQueued", rebuilt[0].getGeoLocation(),
                "the instance rebuilt after the cache dropped the old one carried the value the queued write had not written yet, so a change is lost the moment the cache evicts a user whose write is still queued");
    }

    /**
     * Occupies the queue every scheduled configuration write runs on, so a write scheduled by a call in this thread
     * stays queued until {@link HeldWriteQueue#release()}.
     *
     * @return the holder, which must be released in a finally block
     */
    private static HeldWriteQueue holdTheWriteQueue() throws ReflectiveOperationException, InterruptedException {
        final HeldWriteQueue held = new HeldWriteQueue();
        writeQueue().submit(held);
        assertTrue(held.started.await(10, TimeUnit.SECONDS),
                "the write queue never started the task that holds it, so the ordering under test cannot be set up");
        return held;
    }

    /**
     * Returns the queue every scheduled configuration write runs on. {@code EssenceConfiguration#getExecutor()} is
     * package-private to {@code dev.essence.core.config}, which this class is not.
     *
     * @return the queue {@code EssenceConfiguration#save()} hands its writes to
     */
    private static ExecutorService writeQueue() throws ReflectiveOperationException {
        final Method getExecutor = EssenceConfiguration.class.getDeclaredMethod("getExecutor");
        getExecutor.setAccessible(true);
        return (ExecutorService) getExecutor.invoke(null);
    }

    /**
     * Returns the monitor {@code ConfigurationSaveTask} holds while it writes this user's file, so a test can keep a
     * write from landing while it drives the reset that races it.
     *
     * @param user the user whose file is under test
     * @return the loader that writers and deletes of that file synchronize on
     */
    private static Object fileMonitorOf(final User user) throws ReflectiveOperationException {
        final Field userConfig = UserData.class.getDeclaredField("config");
        userConfig.setAccessible(true);
        final Field loader = EssenceConfiguration.class.getDeclaredField("loader");
        loader.setAccessible(true);
        return loader.get(userConfig.get(user));
    }

    /**
     * Holds a file's monitor on another thread, so a write that has already been taken off the queue cannot land
     * while the test drives the reset.
     *
     * @param monitor the monitor {@code ConfigurationSaveTask} and {@link EssenceConfiguration#deleteFile()} take
     * @return the holder, which must be released in a finally block
     */
    private static HeldFileMonitor holdTheFileMonitor(final Object monitor) throws InterruptedException {
        final HeldFileMonitor held = new HeldFileMonitor(monitor);
        final Thread thread = new Thread(held);
        thread.setDaemon(true);
        thread.start();
        assertTrue(held.holding.await(10, TimeUnit.SECONDS),
                "the file monitor was never taken, so a write to the file could land while this test drives the reset and the ordering under test cannot be set up");
        return held;
    }

    /**
     * Holds a file's monitor for as long as the test needs it, and gives up after ten seconds so a failing test cannot
     * wedge the userdata writes of the classes that run after it.
     */
    private static final class HeldFileMonitor implements Runnable {
        private final Object monitor;
        private final CountDownLatch holding = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        HeldFileMonitor(final Object monitor) {
            this.monitor = monitor;
        }

        @Override
        public void run() {
            synchronized (this.monitor) {
                this.holding.countDown();
                try {
                    this.release.await(10, TimeUnit.SECONDS);
                } catch (final InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        void release() {
            this.release.countDown();
        }
    }

    /**
     * Holds the write queue for as long as the test needs it, and gives up after ten seconds so a failing test cannot
     * wedge the userdata writes of the classes that run after it.
     */
    private static final class HeldWriteQueue implements Runnable {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public void run() {
            this.started.countDown();
            try {
                this.release.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        void release() {
            this.release.countDown();
        }
    }
}
