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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.commands.essence.HomesCommand;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the homes path: the per-permission home limit, {@code /sethome} refusing at the cap,
 * {@code /delhome} deleting (or refusing to delete), and what {@code /home} answers for a missing
 * name, a home in a removed world, and a player holding several homes.
 *
 * <p>{@link dev.essence.core.StorageTest} already proves that one home survives a write and a
 * fresh read, so nothing here re-tests persistence.</p>
 *
 * <p>{@code /homes} is an alias of {@code /home} (see {@code plugin.yml}); there is no pager and no
 * page argument, so the listing is a single message. {@code UserConfigHolder.homes()} is a
 * {@code HashMap}, so the order names come back in is the map's, not insertion order: these tests
 * assert which names the listing contains, never their sequence.</p>
 *
 * <p>{@code Essence.TESTING} makes every permission check answer false, so the cases that turn on a
 * node are run with the flag cleared and exactly that node attached to the player. The plugin is
 * loaded once for the class, as in {@code CommandmailTest}: a per-test MockBukkit load costs more
 * memory than the CI worker has.</p>
 */
public class HomeCommandsTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;
    private static Commandhome homeCommand;
    private static Commandsethome sethomeCommand;
    private static Commanddelhome delhomeCommand;
    private static int nextSpot;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // Homes carry a world, and /sethome reads the player's location, so a world has to exist.
        world = server.addSimpleWorld("homesWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        homeCommand = new Commandhome();
        homeCommand.setEssence(ess);
        sethomeCommand = new Commandsethome();
        sethomeCommand.setEssence(ess);
        delhomeCommand = new Commanddelhome();
        delhomeCommand.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        // Every addPlayer above fires the join flow, whose user-data save runs on the async pool; let it finish
        // before the plugin is disabled under it.
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A command body that is allowed to throw, so a permission-gated case can be driven from a lambda. */
    private interface PermittedRun {
        void run() throws Exception;
    }

    /**
     * Runs the body with {@code Essence.TESTING} off and exactly these nodes granted to the player.
     * TESTING denies every node whatever attachments the mock player holds, so the allowed path has
     * to leave it off; the attachments are removed afterwards so no case inherits another's node.
     */
    private static void asPermitted(final PlayerMock player, final PermittedRun body, final String... nodes) throws Exception {
        final PermissionAttachment[] attachments = new PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(ess, nodes[i], true);
        }
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = true;
            for (final PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    /**
     * A creative player with flight. {@code LocationUtil} fills {@code HOLLOW_MATERIALS} from
     * {@code Material#isTransparent()} only when {@code Essence.TESTING} is false, and the plugin is loaded
     * here with it set, so on this server every block reads as damaging and {@code /sethome} would refuse
     * every destination with {@code unsafeTeleportDestination}. The creative-and-flying short circuit at
     * the top of {@code LocationUtil#isBlockUnsafeForUser} is the supported way past that, and the safety
     * of the destination is not what this class tests.
     */
    private static PlayerMock newPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        player.setGameMode(GameMode.CREATIVE);
        player.setAllowFlight(true);
        ess.getUser(player);
        drainMessages(player);
        return player;
    }

    /** A spot in the one world, far enough from the previous spot that two homes never coincide. */
    private static Location newSpot() {
        nextSpot += 4;
        final int x = nextSpot;
        return new Location(world, x + 0.5, 64.0, 4.5);
    }

    /** Runs /sethome from a fresh spot, so each call both moves the player and stores a home. */
    private static void sethome(final PlayerMock player, final String name) throws Exception {
        player.teleport(newSpot());
        sethomeCommand.run(server, ess.getUser(player), "sethome", new String[]{name});
    }

    /**
     * Runs /home and swallows the {@code NoChargeException} the command always ends with: it is the
     * signal the dispatcher reads as "no charge taken", and only surfaces when {@code run} is called directly.
     */
    private static void runHome(final User user, final String... args) throws Exception {
        try {
            homeCommand.run(server, user, "home", args);
        } catch (final NoChargeException expected) {
            // the command completed; the listing or teleport has already been sent
        }
    }

    private static void delhome(final PlayerMock player, final String name) throws Exception {
        delhomeCommand.run(server, new CommandSource(ess, player), "delhome", new String[]{name});
    }

    /**
     * Runs {@code /essence homes delete} as the given player.
     *
     * <p>{@link HomesCommand#run} is protected inside the {@code commands.essence} package and this class lives next
     * door, so it is reached by reflection rather than by a second {@code MockBukkit.load} in a class of its own: a
     * plugin load is what the suite's heap is spent on.</p>
     *
     * @param player who runs the command
     */
    private static void runHomesDelete(final PlayerMock player) throws Exception {
        runHomesDelete(new CommandSource(ess, player));
    }

    /**
     * Runs {@code /essence homes delete} from the given source, so a case can wrap the player in a recording sender.
     *
     * @param source who runs the command, and where its replies are recorded
     */
    private static void runHomesDelete(final CommandSource source) throws Exception {
        final HomesCommand command = new HomesCommand();
        final Field essence = HomesCommand.class.getSuperclass().getDeclaredField("ess");
        essence.setAccessible(true);
        essence.set(command, ess);
        final Method run = HomesCommand.class.getDeclaredMethod("run", CommandSource.class, String.class, String[].class);
        run.setAccessible(true);
        run.invoke(command, source, "essence", new String[]{"delete"});
    }

    /** Every message still queued for the player, drained so a line sent after the awaited one can be checked. */
    private static List<String> remainingMessages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            messages.add(next);
            next = player.nextMessage();
        }
        return messages;
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /**
     * Stands a directory where a player's data file goes, so no writer can put bytes at that path. A read-only folder
     * does not refuse a write to a file that already exists, so the file itself has to be replaced.
     */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    /** Clears the directory that stood in for the data file, so the rest of the class runs on a path writers can use. */
    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
            "the directory standing in for the data file could not be removed, so the rest of the class would run on a "
                + "path no writer can use: " + file);
        EssenceConfiguration.flushPendingWrites();
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever an earlier step queued
        }
    }

    /** {@code /home} answers through a completed bed-spawn future, so the message may arrive after the call. */
    private static String awaitMessageContaining(final PlayerMock player, final String needle) {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            final String message = player.nextMessage();
            if (message != null && message.contains(needle)) {
                return message;
            }
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for a message containing '" + needle + "'");
            }
        }
        return fail("no message containing '" + needle + "' arrived");
    }

    /** The teleport the command handed to {@code AsyncTeleport}, which arrives through the bed-lookup future. */
    private static PreTeleportEvent awaitPreTeleport(final TeleportRecorder recorder) {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            if (!recorder.preTeleports().isEmpty()) {
                return recorder.preTeleports().get(0);
            }
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the teleport the command resolved");
            }
        }
        return fail("no teleport was handed to AsyncTeleport within five seconds");
    }

    /** Refuses every teleport the way another plugin does, through the event the async teleport reads as a refusal. */
    private static final class CancelPreTeleport implements Listener {
        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            event.setCancelled(true);
        }
    }

    /** Records the teleport targets {@code AsyncTeleport} resolves, so a case can name the location it was given. */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
        }

        public List<PreTeleportEvent> preTeleports() {
            synchronized (this.preTeleports) {
                return new ArrayList<>(this.preTeleports);
            }
        }
    }

    /** One reply a run sent: the translation key it used and the thread it was sent from. */
    private static final class ReplyRecord {
        private final String key;
        private final Thread thread;

        ReplyRecord(final String key, final Thread thread) {
            this.key = key;
            this.thread = thread;
        }

        String key() {
            return this.key;
        }

        Thread thread() {
            return this.thread;
        }
    }

    /** Every reply a run sent, in the order it sent them, with the thread each one ran on. */
    private static final class ReplyRecorder {
        private final List<ReplyRecord> records = Collections.synchronizedList(new ArrayList<ReplyRecord>());

        void record(final String key) {
            this.records.add(new ReplyRecord(key, Thread.currentThread()));
        }

        /**
         * A copy taken under the list's own monitor.
         *
         * <p>{@code Collections.synchronizedList} is synchronized on itself, and its own iteration and
         * {@code toArray} hold that monitor - a bare {@code new ArrayList<>(list)} does not, so it walks the backing
         * array while a worker appends to it and throws the {@code ConcurrentModificationException} through the copy
         * that was meant to make the read safe.</p>
         */
        List<ReplyRecord> records() {
            synchronized (this.records) {
                return new ArrayList<>(this.records);
            }
        }
    }

    /**
     * A sender that records each reply, its key and the thread it was sent from.
     *
     * <p>{@code CommandSource#sendTl} is the entry point every sender passes through, so the record is taken before
     * the Adventure facet, which is where a spy on a console sender loses the call.</p>
     */
    private static final class RecordingSource extends CommandSource {
        private final ReplyRecorder recorder;

        RecordingSource(final Essence ess, final CommandSender sender, final ReplyRecorder recorder) {
            super(ess, sender);
            this.recorder = recorder;
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.recorder.record(tlKey);
            super.sendTl(tlKey, args);
        }
    }

    /**
     * Waits for the run to send a reply with the given key.
     *
     * <p>A reply marshalled onto the primary thread arrives through the scheduler queue, so this polls by ticking as
     * well as sleeping: a wait that only slept would never see it.</p>
     *
     * @param recorder what the run's sender has recorded so far
     * @param tlKey the translation key the reply uses
     * @return the record of the reply, so a case can name its thread
     */
    private static ReplyRecord awaitReply(final ReplyRecorder recorder, final String tlKey) {
        final long deadline = System.currentTimeMillis() + 20000L;
        while (System.currentTimeMillis() < deadline) {
            for (final ReplyRecord record : recorder.records()) {
                if (record.key().equals(tlKey)) {
                    return record;
                }
            }
            server.getScheduler().performTicks(1L);
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the run to send '" + tlKey + "'");
            }
        }
        return fail("the run never sent '" + tlKey + "'; it sent " + keysOf(recorder.records()));
    }

    private static String keysOf(final List<ReplyRecord> replies) {
        final List<String> keys = new ArrayList<>();
        for (final ReplyRecord record : replies) {
            keys.add(record.key());
        }
        return keys.toString();
    }

    @Test
    public void aPlayerWithoutTheMultipleNodeIsLimitedToOneHome() throws Exception {
        final PlayerMock player = newPlayer("limitBase");

        asPermitted(player, () -> assertEquals(1, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit starts at 1 and raises it only for essence.sethome.multiple; reading "
                + "sethome-multiple.default up front would hand every player three homes"));
    }

    @Test
    public void aNumericLimitNodeOverridesTheConfiguredLimit() throws Exception {
        final PlayerMock player = newPlayer("limitNode");

        asPermitted(player, () -> assertEquals(7, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit ignores essence.homes.limit.7, so the per-player permission override never "
                + "changes the configured home limit"), "essence.homes.limit.7");
    }

    @Test
    public void theHighestNumericLimitNodeWins() throws Exception {
        final PlayerMock player = newPlayer("limitNodeBoth");

        asPermitted(player, () -> assertEquals(7, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit kept a smaller essence.homes.limit node instead of the highest one held"),
            "essence.homes.limit.2", "essence.homes.limit.7");
    }

    @Test
    public void aNonNumericLimitNodeIsIgnoredAndTheConfigStillApplies() throws Exception {
        final PlayerMock player = newPlayer("limitNodeInvalid");
        final int shipped = ess.getSettings().getHomeLimit("default");
        assertTrue(shipped > 1, "config.yml ships sethome-multiple.default above 1, otherwise this case proves nothing");

        asPermitted(player, () -> assertEquals(shipped, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit let a non-numeric essence.homes.limit node replace the configured limit"),
            "essence.sethome.multiple", "essence.homes.limit.soon");
    }

    @Test
    public void aNumericLimitNodeCanLowerTheConfiguredSetLimit() throws Exception {
        final PlayerMock player = newPlayer("limitNodeLower");

        asPermitted(player, () -> assertEquals(2, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit ignored a numeric override below the configured rank limit, so an administrator "
                + "cannot cap one player below their rank"),
            "essence.sethome.multiple.staff", "essence.homes.limit.2");
    }

    @Test
    public void aNumericLimitNodeAdmitsThatManyHomes() throws Exception {
        final PlayerMock player = newPlayer("limitNodeHomes");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            for (int i = 0; i < 4; i++) {
                sethome(player, "home" + i);
            }
            assertEquals(4, user.getHomes().size(),
                "Commandsethome#checkHomeLimit refused a home under essence.homes.limit.4 before four were stored");
            final TranslatableException refusal = assertThrows(TranslatableException.class,
                () -> sethome(player, "overflow"));
            assertEquals(Integer.valueOf(4), refusal.getArgs()[0],
                "the maxHomes refusal named a limit other than the numeric permission override the player holds");
        }, "essence.homes.limit.4");
    }

    @Test
    public void theNewUnlimitedNodeIgnoresTheCap() throws Exception {
        final PlayerMock player = newPlayer("limitNodeUnlimited");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            for (int i = 0; i < 6; i++) {
                sethome(player, "home" + i);
            }
            assertEquals(6, user.getHomes().size(),
                "Commandsethome#checkHomeLimit refused a home under essence.homes.limit.unlimited");
        }, "essence.homes.limit.unlimited");
    }

    @Test
    public void theMultipleNodeGrantsTheDefaultSetLimit() throws Exception {
        final PlayerMock player = newPlayer("limitDefault");
        final int shipped = ess.getSettings().getHomeLimit("default");
        assertTrue(shipped > 1, "config.yml ships sethome-multiple.default above 1, otherwise this case proves nothing");

        asPermitted(player, () -> assertEquals(shipped, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit checks essence.sethome.multiple for the sethome-multiple.default entry ("
                + shipped + " in config.yml); checking any other node leaves that player on one home"),
            "essence.sethome.multiple");
    }

    @Test
    public void aSetNodeRaisesTheLimitToThatSetsValue() throws Exception {
        final PlayerMock player = newPlayer("limitVip");
        final int vip = ess.getSettings().getHomeLimit("vip");

        asPermitted(player, () -> assertEquals(vip, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit maps essence.sethome.multiple.vip to the sethome-multiple.vip entry ("
                + vip + " in config.yml); looking up a different set name gives the wrong cap"),
            "essence.sethome.multiple.vip");
    }

    @Test
    public void theHighestAuthorisedSetWins() throws Exception {
        final PlayerMock player = newPlayer("limitBoth");
        final int staff = ess.getSettings().getHomeLimit("staff");
        assertTrue(staff > ess.getSettings().getHomeLimit("vip"),
            "config.yml ships sethome-multiple.staff above sethome-multiple.vip, otherwise the max is untested");

        asPermitted(player, () -> assertEquals(staff, ess.getSettings().getHomeLimit(ess.getUser(player)),
            "Settings#getHomeLimit keeps the largest authorised set via limit < getHomeLimit(set); flipping that "
                + "comparison pins the player to the first smaller set instead of staff's " + staff),
            "essence.sethome.multiple", "essence.sethome.multiple.vip", "essence.sethome.multiple.staff");
    }

    @Test
    public void sethomeIsRefusedOneHomePastThePermissionLimit() throws Exception {
        final PlayerMock player = newPlayer("capPlayer");
        final User user = ess.getUser(player);
        final int vip = ess.getSettings().getHomeLimit("vip");

        asPermitted(player, () -> {
            for (int i = 0; i < vip; i++) {
                sethome(player, "home" + i);
            }
            assertEquals(vip, user.getHomes().size(),
                "Commandsethome#checkHomeLimit must admit exactly " + vip + " homes for essence.sethome.multiple.vip; "
                    + "a strict > comparison refuses the last one");

            final TranslatableException refusal = assertThrows(TranslatableException.class,
                () -> sethome(player, "overflow"));
            assertEquals("maxHomes", refusal.getTlKey(),
                "Commandsethome#checkHomeLimit throws maxHomes once getHomes().size() reaches the limit; "
                    + "a > comparison instead of >= would have let this home through");
            assertEquals(Integer.valueOf(vip), refusal.getArgs()[0],
                "the maxHomes message carries ess.getSettings().getHomeLimit(user), so the player is told the "
                    + "limit their permission actually grants");
            assertEquals(vip, user.getHomes().size(), "a refused /sethome must not have stored anything");
        }, "essence.sethome.multiple.vip");
    }

    @Test
    public void sethomeOverwritesAnExistingHomeAtTheCap() throws Exception {
        final PlayerMock player = newPlayer("capOverwrite");
        final User user = ess.getUser(player);
        final int vip = ess.getSettings().getHomeLimit("vip");

        asPermitted(player, () -> {
            for (int i = 0; i < vip; i++) {
                sethome(player, "home" + i);
            }
            final Location before = user.getHome("home0");

            sethome(player, "home0");

            assertNotEquals(before, user.getHome("home0"),
                "Commandsethome#checkHomeLimit returns early for a name the player already holds; removing that "
                    + "branch refuses the overwrite at the cap and leaves the old location in place");
        }, "essence.sethome.multiple.vip");
    }

    @Test
    public void theUnlimitedNodeIgnoresTheCap() throws Exception {
        final PlayerMock player = newPlayer("unlimitedPlayer");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            for (int i = 0; i < 6; i++) {
                sethome(player, "home" + i);
            }
            assertEquals(6, user.getHomes().size(),
                "Commandsethome#checkHomeLimit returns before the limit comparison when "
                    + "essence.sethome.multiple.unlimited is held; dropping that guard leaves the base limit of 1 "
                    + "to refuse the second home");
        }, "essence.sethome.multiple.unlimited");
    }

    @Test
    public void aPlayerAtTheBaseLimitOnlyEverGetsTheDefaultHomeName() throws Exception {
        final PlayerMock player = newPlayer("baseName");
        final User user = ess.getUser(player);

        asPermitted(player, () -> sethome(player, "work"));

        assertEquals(Collections.singletonList("home"), user.getHomes(),
            "Commandsethome#checkHomeLimit answers limit == 1 so a named home collapses to 'home'; returning "
                + "false there stores a lone home under the player's chosen name instead");
    }

    @Test
    public void sethomeStoresTheNameLowercasedAndTheLookupIsCaseSensitive() throws Exception {
        final PlayerMock player = newPlayer("caseSet");
        final User user = ess.getUser(player);

        asPermitted(player, () -> sethome(player, "Beta"), "essence.sethome.multiple");

        assertEquals(Collections.singletonList("beta"), user.getHomes(),
            "Commandsethome lowercases the name with Locale.ENGLISH before setHome; keeping the typed case stores "
                + "'Beta' and makes /home beta miss");
        assertNotNull(user.getHome("beta"), "the stored home must be reachable under its lowercased name");
        assertNull(user.getHome("BETA"),
            "UserData keys homes case-sensitively, which is why Commandsethome and Commanddelhome lowercase first; "
                + "this assertion is what makes the lowercasing load-bearing rather than decorative");
    }

    @Test
    public void deletingTheDefaultHomeLeavesTheRestAndHomeListsThem() throws Exception {
        final PlayerMock player = newPlayer("delDefault");
        final User user = ess.getUser(player);
        user.setHome("home", newSpot());
        user.setHome("work", newSpot());
        user.setHome("farm", newSpot());
        drainMessages(player);

        delhome(player, "home");

        assertFalse(user.hasHome("home"),
            "Commanddelhome#deleteHome calls UserData#delHome for the resolved name; the default home is not special");
        assertTrue(user.hasHome("work") && user.hasHome("farm"), "deleting one home must leave the others");
        assertEquals(2, user.getHomes().size(), "exactly the deleted home must be gone");

        drainMessages(player);
        runHome(user);

        final String listing = awaitMessageContaining(player, "Homes");
        assertTrue(listing.contains("work"), "Commandhome lists what is left after the default home went: " + listing);
        assertTrue(listing.contains("farm"), "Commandhome lists what is left after the default home went: " + listing);
        assertFalse(listing.contains("home"),
            "the deleted default home must not still be listed, which would mean /delhome never removed it: " + listing);
    }

    @Test
    public void deletingAnUnknownHomeReportsItAndKeepsTheOthers() throws Exception {
        final PlayerMock player = newPlayer("delUnknown");
        final User user = ess.getUser(player);
        user.setHome("cave", newSpot());
        drainMessages(player);

        delhome(player, "nowhere");

        final String message = awaitMessageContaining(player, "nowhere");
        assertTrue(message.contains("exist"),
            "Commanddelhome catches the TranslatableException from UserData#delHome and sends invalidHome; "
                + "swallowing it deletes nothing and says nothing: " + message);
        assertTrue(user.hasHome("cave"), "an unknown name must not take another home with it");
    }

    /**
     * A removal the file refused is a different event from a home that never existed, and {@code /delhome} answered
     * both with {@code invalidHome}. {@code UserData#delHome} writes with {@code writeNow()}, puts the home back when
     * the file refuses it and throws {@code IllegalStateException}; {@code Commanddelhome#deleteHome} catches every
     * exception from it and says the home does not exist, over a home that is still in the player's file and still
     * claimable.
     */
    @Test
    public void aRemovalTheFileRefusesIsNotReportedAsAHomeThatNeverExisted() throws Exception {
        final PlayerMock player = newPlayer("delRefused");
        final User user = ess.getUser(player);
        user.setHome("home", newSpot());
        final File file = userFile(user);
        drainMessages(player);

        replaceWithDirectory(file);
        try {
            delhome(player, "home");
            final String message = awaitMessageContaining(player, "home");

            assertTrue(user.hasHome("home"),
                "UserData#delHome puts the home back when the file refuses the write, so after the refusal the home "
                    + "'home' is still in the player's data and still claimable");
            assertFalse(message.contains("exist"),
                "the player was told \"" + message + "\" and the home 'home' is still in their file: "
                    + "Commanddelhome#deleteHome catches every exception from delHome and answers invalidHome, so a "
                    + "refused write is reported as a home that never existed");
            assertTrue(message.contains("Error") && message.contains("could not be removed"),
                "a removal the file refused has to be answered with the refusal itself, not as absence: " + message);
        } finally {
            restoreFile(file);
        }
    }

    /**
     * {@code /essence homes delete} reports the homes its removals could not touch instead of announcing that every
     * one of them is gone, and every reply it sends reaches the admin from the primary thread.
     *
     * <p>The command removes one home at a time, swallows a refused removal into a log line and then sends
     * {@code deletedHomes} for the whole run, so an admin was told "All homes deleted" over a home the store had put
     * back. The refusal is the store's own sentence and names the player and the home, and the run's summary belongs
     * to a run that had nothing to report.</p>
     *
     * <p>The sweep runs off the primary thread, so the reply it sends to the admin was sent from that thread: a
     * source that records the key and the thread of each reply pins where the refused home's report came from. The
     * summary keys are not reachable from this fixture - a run that refused anything sends no summary - so the
     * coverage here is the per-home refusal, and the summaries are routed through the same seam.</p>
     */
    @Test
    public void aMassDeletionReportsTheHomesItsFileRefused() throws Exception {
        final PlayerMock admin = newPlayer("homesAdmin");
        final PlayerMock willing = newPlayer("homesWilling");
        final PlayerMock refused = newPlayer("homesRefused");
        final User willingUser = ess.getUser(willing);
        final User refusedUser = ess.getUser(refused);
        willingUser.setHome("home", newSpot());
        refusedUser.setHome("home", newSpot());
        final File refusedFile = userFile(refusedUser);
        final ReplyRecorder recorder = new ReplyRecorder();
        drainMessages(admin);

        EssenceConfiguration.flushPendingWrites();
        assertTrue(refusedFile.setWritable(false),
            "the file under test could not be made unwritable, so the removal below would go through: " + refusedFile);
        try {
            asPermitted(admin, () -> runHomesDelete(new RecordingSource(ess, admin, recorder)),
                "essence.essence.homes.delete");

            final ReplyRecord refusalRecord = awaitReply(recorder, "errorWithMessage");
            assertSame(Thread.currentThread(), refusalRecord.thread(),
                "the admin ran /essence homes delete and the report that home 'home' could not be removed for "
                    + "'homesRefused' was sent from " + refusalRecord.thread().getName() + " rather than the primary "
                    + "thread, where a reply to a connection belongs");

            final String refusal = awaitMessageContaining(admin, "could not be removed");
            assertTrue(refusal.contains("homesRefused"),
                "the admin has to be told which player's home the file kept: " + refusal);
            assertFalse(remainingMessages(admin).stream().anyMatch(message -> message.contains("All homes deleted")),
                "the run announced every home deleted while one of them was still in its file");
            // The scan has to be finished before the record is read: the assertions below are about what the run
            // sent, and a reply recorded mid-flight belongs to a run that has not finished saying it.
            TestTeardown.settleAsyncWork(server);
            final List<ReplyRecord> replies = recorder.records();
            assertFalse(keysOf(replies).contains("deletedHomes"),
                "the run refused a removal, so its summary was never owed: " + keysOf(replies));
            for (final ReplyRecord reply : replies) {
                assertSame(Thread.currentThread(), reply.thread(),
                    "the admin ran /essence homes delete and its '" + reply.key() + "' reply was sent from "
                        + reply.thread().getName() + " rather than the primary thread, where a reply to a "
                        + "connection belongs");
            }
        } finally {
            assertTrue(refusedFile.setWritable(true),
                "the file under test could not be made writable again, so the rest of the class would run against a "
                    + "path its writers cannot use: " + refusedFile);
        }

        assertTrue(willingUser.getHomes().isEmpty(),
            "the run really removed the home it could, which is what makes the missing report the only thing wrong: "
                + willingUser.getHomes());
        assertTrue(refusedUser.hasHome("home"),
            "the home the file refused is still the player's: the store put it back, so a run that said every home "
                + "was deleted was wrong about this one");
    }

    @Test
    public void theWildcardDeletesEveryHome() throws Exception {
        final PlayerMock player = newPlayer("delAll");
        final User user = ess.getUser(player);
        user.setHome("home", newSpot());
        user.setHome("work", newSpot());
        user.setHome("farm", newSpot());
        drainMessages(player);

        delhome(player, "*");

        assertTrue(user.getHomes().isEmpty(),
            "Commanddelhome's '*' branch iterates getHomes() and deletes each entry; dropping the branch leaves "
                + "the homes in place");
    }

    @Test
    public void aHomeCanBeDeletedByItsIndex() throws Exception {
        final PlayerMock player = newPlayer("delIndex");
        final User user = ess.getUser(player);
        user.setHome("cave", newSpot());
        drainMessages(player);

        delhome(player, "1");

        assertFalse(user.hasHome("cave"),
            "UserData#getHomeName resolves a numeric argument through getHomes(), so /delhome 1 deletes the only "
                + "home; without that resolution the command looks for a home literally named '1'");
    }

    @Test
    public void delhomeLowercasesTheNameItLooksUp() throws Exception {
        final PlayerMock player = newPlayer("delCase");
        final User user = ess.getUser(player);
        user.setHome("beta", newSpot());
        drainMessages(player);

        delhome(player, "BETA");

        assertFalse(user.hasHome("beta"),
            "Commanddelhome lowercases the argument with Locale.ENGLISH before delHome; without that, UserData's "
                + "case-sensitive lookup misses 'beta' and reports it as invalid");
        final String message = awaitMessageContaining(player, "beta");
        assertTrue(message.contains("removed"),
            "/delhome reports the deletion by the name it actually removed: " + message);
    }

    @Test
    public void anUnknownHomeNameFallsBackToTheListing() throws Exception {
        final PlayerMock player = newPlayer("homeMissing");
        final User user = ess.getUser(player);
        user.setHome("work", newSpot());
        user.setHome("farm", newSpot());
        drainMessages(player);

        runHome(user, "nowhere");

        final String listing = awaitMessageContaining(player, "Homes");
        assertTrue(listing.contains("work") && listing.contains("farm"),
            "Commandhome#goHome throws NotEnoughArgumentsException when the name resolves to nothing, and the "
                + "catch answers with the homes the player does have rather than silence: " + listing);
    }

    @Test
    public void aHomeInAVanishedWorldIsRefusedByNamingTheWorld() throws Exception {
        final PlayerMock player = newPlayer("deadWorld");
        final User user = ess.getUser(player);
        final WorldMock doomed = server.addSimpleWorld("doomedWorld");
        user.setHome("gone", new Location(doomed, 4.5, 64.0, 4.5));
        user.setHome("live", newSpot());

        assertTrue(server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");
        assertNull(user.getHome("gone"),
            "LazyLocation#location resolves the stored world by uuid and then by name and answers null when "
                + "neither is loaded; falling back to another world would make this home teleportable");
        drainMessages(player);

        final TranslatableException refusal = assertThrows(TranslatableException.class, () -> runHome(user, "gone"));

        assertEquals("homeWorldNotLoaded", refusal.getTlKey(),
            "Commandhome#goHome answered a set-but-unloadable home with the usage line before this change, which sends "
                + "the player looking for a home that is still set: it has to refuse with a message that names the world");
        assertEquals("doomedWorld", refusal.getArgs()[1],
            "Commandhome#goHome passes the world its home is recorded in (UserData#getHomeWorld) as the second "
                + "argument, because that name is the only thing that tells the player which world is missing");
        assertTrue(refusal.getMessage().contains("doomedWorld"),
            "the refusal must carry the world name through to the player-facing text: " + refusal.getMessage());
    }

    @Test
    public void homeBedIsRefusedWithTheBedNodeNamed() throws Exception {
        final PlayerMock player = newPlayer("bedDenied");

        final TranslatableException refusal = assertThrows(TranslatableException.class,
            () -> runHome(ess.getUser(player), "bed"));

        assertEquals("noPerm", refusal.getTlKey(),
            "Commandhome.java:48 answers /home bed with noPerm naming the node the guard above it checks; "
                + "reverting that line to TranslatableException(\"noAccessCommand\") leaves the admin with "
                + "\"You do not have access to that command.\" and no node to grant");
        assertEquals("essence.home.bed", refusal.getArgs()[0],
            "Commandhome.java:48 passes essence.home.bed, the node isAuthorized(\"essence.home.bed\") just read; "
                + "any other argument names a node this guard never checks");
        assertTrue(refusal.getMessage().contains("essence.home.bed"),
            "the refusal the sender receives must name essence.home.bed, not only the missing-permission "
                + "sentence: " + refusal.getMessage());
    }

    @Test
    public void theBedNodeCarriesTheBedBranchPastTheGuard() throws Exception {
        final PlayerMock player = newPlayer("bedAllowed");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            try {
                runHome(user, "bed");
            } catch (final TranslatableException refused) {
                fail("Commandhome.java:48 must refuse only a sender without essence.home.bed; this sender holds "
                    + "it, so the guard has to let the bed branch run, but it answered " + refused.getTlKey()
                    + ": " + refused.getMessage());
            }
        }, "essence.home.bed");

        final String answer = awaitMessageContaining(player, "bed");
        assertFalse(answer.contains("permission"),
            "with essence.home.bed held, /home bed reaches the bed lookup and answers bedMissing when no bed is "
                + "set; a message naming a permission means Commandhome.java:48 refused a sender who holds the "
                + "node it checks: " + answer);
    }

    @Test
    public void aBareHomeInAVanishedWorldIsRefusedByName() throws Exception {
        final PlayerMock player = newPlayer("deadOnlyPlayer");
        final User user = ess.getUser(player);
        final WorldMock doomed = server.addSimpleWorld("deadOnlyWorld");
        user.setHome("gone", new Location(doomed, 4.5, 64.0, 4.5));

        assertTrue(server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");
        assertNull(user.getHome("gone"),
            "LazyLocation#location answers null for a home in a world the server does not have, and "
                + "UserData#hasValidHomes reads every such home as no home at all");
        drainMessages(player);

        runHome(user);

        final String refusal = awaitMessageContaining(player, "deadOnlyWorld");
        assertTrue(refusal.contains("gone"),
            "Commandhome.java:95-102 answered a player whose only home sits in a world that is not loaded with "
                + "noHomeSetPlayer, \"Player has not set a home\", which sends them to /sethome for a home they still "
                + "have. The refusal has to name the home and the world that needs loading, because that is the only "
                + "thing the player can act on: " + refusal);
        assertFalse(refusal.contains("has not set a home"),
            "noHomeSetPlayer is the wrong diagnosis for a home that exists: " + refusal);
    }

    @Test
    public void everyHomeInAVanishedWorldIsNamedInTheRefusal() throws Exception {
        final PlayerMock player = newPlayer("deadPairPlayer");
        final User user = ess.getUser(player);
        final WorldMock doomed = server.addSimpleWorld("deadPairWorld");
        user.setHome("camp", new Location(doomed, 4.5, 64.0, 4.5));
        user.setHome("mine", new Location(doomed, 12.5, 64.0, 12.5));

        assertTrue(server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");
        drainMessages(player);

        runHome(user);

        final String refusal = awaitMessageContaining(player, "deadPairWorld");
        assertTrue(refusal.contains("camp") && refusal.contains("mine"),
            "Commandhome.java:95-102 has to name the homes it is talking about, not just the world: a player with two "
                + "homes in a missing world needs to recognise which ones they are: " + refusal);
    }

    @Test
    public void aRefusedHomeTeleportTellsThePlayerItDidNotHappen() throws Exception {
        final PlayerMock player = newPlayer("refusedHomePlayer");
        final User user = ess.getUser(player);
        user.setHome("refused", new Location(world, 40.5, 64.0, 40.5));
        player.teleport(new Location(world, 200.5, 64.0, 200.5));
        drainMessages(player);

        final CancelPreTeleport canceller = new CancelPreTeleport();
        server.getPluginManager().registerEvents(canceller, ess);
        try {
            runHome(user, "refused");
            awaitMessageContaining(player, "The teleport did not happen");
        } finally {
            HandlerList.unregisterAll(canceller);
        }
    }

    @Test
    public void aSingleHomeInALoadedWorldStillTeleports() throws Exception {
        final PlayerMock player = newPlayer("liveOnlyPlayer");
        final User user = ess.getUser(player);
        final Location home = new Location(world, 40.5, 64.0, 40.5);
        user.setHome("only", home);
        player.teleport(new Location(world, 200.5, 64.0, 200.5));
        player.clearTeleported();
        drainMessages(player);

        final TeleportRecorder recorder = new TeleportRecorder();
        server.getPluginManager().registerEvents(recorder, ess);
        try {
            runHome(user);
            final PreTeleportEvent teleport = awaitPreTeleport(recorder);
            assertEquals(home.getBlockX(), teleport.getTarget().getLocation().getBlockX(),
                "Commandhome.goHome hands UserData#getHome's location to AsyncTeleport#teleport for the one home a "
                    + "player has; refusing it because other homes have been seen in unloaded worlds would break the "
                    + "path that is still correct");
            assertEquals(home.getBlockZ(), teleport.getTarget().getLocation().getBlockZ(),
                "the teleport target has to be the stored home, not the sender's own location");
        } finally {
            HandlerList.unregisterAll(recorder);
        }
    }

    @Test
    public void homesWithoutArgumentsListsEveryHome() throws Exception {
        final PlayerMock player = newPlayer("listPlayer");
        final User user = ess.getUser(player);
        user.setHome("home", newSpot());
        user.setHome("work", newSpot());
        user.setHome("farm", newSpot());
        drainMessages(player);

        runHome(user);

        final String listing = awaitMessageContaining(player, "Homes");
        for (final String name : new String[]{"home", "work", "farm"}) {
            assertTrue(listing.contains(name),
                "Commandhome joins every name in getHomes() into the homes message; '" + name + "' is missing from: "
                    + listing);
        }
    }
}
