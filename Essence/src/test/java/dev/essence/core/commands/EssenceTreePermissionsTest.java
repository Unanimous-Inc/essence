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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.userstorage.ModernUserMap;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.lang.reflect.Field;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the nodes the destructive sub-commands of the {@code /essence} tree check for themselves:
 * {@code /essence cleanup}, {@code /essence homes delete}, {@code /essence homes fix},
 * {@code /essence reload}, {@code /essence debug} and {@code /essence dump}.
 *
 * <p>{@code essence.essence} only says "may use {@code /essence}", and it is the node a helper is
 * given so they can read {@code /essence version}. Each of those six now also checks a node of its
 * own, so that grant alone no longer reaches {@code /essence cleanup 30} — which deletes every
 * dormant userdata file on the server — {@code /essence homes delete}, which deletes every home of
 * every user, or {@code /essence homes fix}, which deletes the homes of a world that is not loaded.
 * The refusals are pinned here as the {@code noPerm} wording naming the node, because a refusal that
 * does not name the node leaves the admin with nothing to grant.</p>
 *
 * <p>Every case is driven through {@link Essence#onCommand} with the {@code /essence} command
 * {@code plugin.yml} declares, so the parent {@code essence.essence} gate runs first and the node
 * guard is what decides the outcome. {@code Essence.TESTING} makes every permission check answer
 * false, so the cases that turn on a node run with the flag cleared and only the nodes they name
 * attached to the player; the console case keeps it set, since the console is exempt from the
 * permission gates and must stay exempt.</p>
 *
 * <p>{@code /essence resetdata}, which erases every piece of Essence data one player has, is pinned
 * here too, in the same fixture and through the same seam: its two nodes, its confirmation sequence
 * (a wrong answer cancels, a minute of silence expires it, a second invocation restarts it, and two
 * senders do not share one), its backup (written first, refused rather than skipped when it cannot
 * be written, and a JSON record of every store the reset goes on to clear), the scope of the wipe
 * (every store it names, and nothing of a second player's), and the state it has no business
 * touching at all: the player's op flag and a permission node they held are read before and after.
 * A refusal case is useless if the allowed one is refused for the same reason, so each one either
 * holds every node but the one under test or finishes the sequence the command actually demands.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EssenceTreePermissionsTest {

    /** The node that only allows using the command at all; every sender below already holds it. */
    private static final String PARENT_NODE = "essence.essence";

    /** The opening sentence of the {@code internalError} message. */
    private static final String INTERNAL_ERROR_PROSE = "That command failed before it could start";

    /** A login or logout timestamp as a userdata record carries one, so a wait can tell a dated record from an undated one. */
    private static final Pattern RECORDED_LOGIN = Pattern.compile("(login|logout): 1[0-9]{12}");

    /** How long a wait for the console to read a sentence waits, and how often it looks. */
    private static final long CONSOLE_TIMEOUT_MS = 20000L;
    private static final long CONSOLE_POLL_MS = 20L;

    /** The node the form of {@code /essence resetdata} that resets the sender checks. */
    private static final String RESET_NODE = "essence.essence.resetdata";

    /** The node the form that names a player checks, and that the sender form must not reach. */
    private static final String RESET_OTHERS_NODE = "essence.essence.resetdata.others";

    private ServerMock server;
    private Essence ess;
    private World world;

    /** A command body that is allowed to throw, so a permission-gated case can be driven from a lambda. */
    private interface PermittedRun {
        void run() throws Exception;
    }

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        // /essence homes delete works on stored homes, and a stored home carries a world.
        this.world = this.server.addSimpleWorld("treePermissionsWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        // Every addPlayer above fires the join flow, whose user-data save runs on the async pool.
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void cleanupIsRefusedWithoutItsOwnNode() throws Exception {
        this.assertRefused(this.staff("cleanupDenied"), "essence.essence.cleanup", "cleanup", "30");
    }

    @Test
    public void cleanupRefusedLeavesTheDormantUserdataFileOnDisk() throws Exception {
        final PlayerMock staff = this.staff("cleanupDataDenied");
        final PlayerMock dormant = this.server.addPlayer("dormantAccount");
        final User user = this.ess.getUser(dormant);
        TestTeardown.settleAsyncWork(this.server);
        final long stale = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(40L);
        user.setLastLogin(stale);
        user.setLastLogout(stale);
        user.save();
        final File data = this.awaitDataFile(dormant);

        this.assertRefused(staff, "essence.essence.cleanup", "cleanup", "30");

        EssenceConfiguration.flushPendingWrites();
        assertTrue(data.isFile(),
            "/essence cleanup deleted a dormant account's userdata for a sender holding only essence.essence: "
                + "the guard for essence.essence.cleanup must return before the deletion loop starts");
    }

    /**
     * An account nobody can date is the most inactive account there is, and the scan used to write a last-login for it
     * — a data write inside a loop that only reads, whose local copy stayed 0 — so the account was skipped on this run
     * and on every run after it. The write was the one thing that guaranteed it could never be cleaned, while
     * `/essence cleanup 30` reported that the userfiles were cleaned.
     *
     * <p>The command now treats "no login recorded" as the oldest possible last-seen. An account with nothing of
     * value — no money, no homes, and nothing above the thresholds the sender names — is exactly what the command
     * exists to remove, and the threshold case beside this one keeps an account with money in it.</p>
     */
    @Test
    public void cleanupDeletesAnAccountWithNoLoginRecorded() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final PlayerMock ghost = this.server.addPlayer("cleanupNoLogin");
        // The scan leaves an account alone while its owner is online, so the account under test has to be one it may
        // visit: otherwise the case would pass or fail on the online guard rather than on the last-login rule.
        ghost.disconnect();
        TestTeardown.awaitSettled(this.server, "the quit's save of " + ghost.getName());
        this.forgetTheLogin(ghost, BigDecimal.ZERO);
        final File data = this.dataFile(ghost);
        assertTrue(data.isFile(), "the fixture left no userdata file for the account under test, so its deletion would prove nothing: " + data);
        this.drainConsole();

        this.dispatchFrom(console, "cleanup", "30", "10000");
        this.awaitConsole(this.expected("cleaned"), "the end of the /essence cleanup scan");

        assertFalse(data.isFile(),
            "an account with no login recorded survived /essence cleanup 30 even though it holds no money and no "
                + "homes: the scan wrote a last-login for it and then skipped it, which is the write that made such an "
                + "account impossible to clean at all: " + data);
    }

    /**
     * A record that is in use right now is not a cleanup candidate, whatever it says about the last session.
     *
     * <p>This is the shape unit 4 opened: a player in their first session has no login and no logout recorded, which the
     * scan now reads as the oldest last-seen there is, so under the default thresholds an account with no money and no
     * homes was deletable while its owner stood in the world. {@code UserData#reset} takes the cache entry with the
     * file, so the instance the player keeps playing on writes a ghost record back when they leave.</p>
     *
     * <p>The second half is the other side of the same rule: once that player is gone, the account is the command's
     * business again.</p>
     */
    @Test
    public void cleanupLeavesTheUndatedRecordOfAnOnlinePlayerAlone() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final PlayerMock online = this.server.addPlayer("cleanupFirstSession");
        this.forgetTheLogin(online, BigDecimal.ZERO);
        final File data = this.dataFile(online);
        assertTrue(data.isFile(), "the fixture left no userdata file for the account under test: " + data);
        this.drainConsole();

        this.dispatchFrom(console, "cleanup", "30", "10000");
        this.awaitConsole(this.expected("cleaned"), "the end of the /essence cleanup scan");

        assertTrue(data.isFile(),
            "/essence cleanup deleted the userdata of a player in their first session, whose record carries no login "
                + "at all: the scan reads that as the oldest last-seen there is and never asked whether the player was "
                + "standing in the world: " + data);
        assertNotNull(this.server.getPlayer(online.getUniqueId()),
            "the fixture disconnected the player under test, so the case proves nothing about an online account");
        assertTrue(((ModernUserMap) this.ess.getUsers()).isCached(online.getUniqueId()),
            "the scan dropped the cache entry of a player who is online: UserData#reset invalidates it with the file, "
                + "so the instance the player keeps using is no longer the one the user map serves");

        online.disconnect();
        TestTeardown.awaitSettled(this.server, "the quit's save of " + online.getName());
        assertNull(this.server.getPlayer(online.getUniqueId()),
            "the player under test is still online after the disconnect, so the second half cannot show the deletion");
        this.forgetTheLogin(online, BigDecimal.ZERO);
        this.drainConsole();

        this.dispatchFrom(console, "cleanup", "30", "10000");
        TestTeardown.awaitState(this.server,
            "the userdata record of " + online.getName() + " at " + data + " to be removed once its owner left",
            () -> !data.isFile());

        assertFalse(data.isFile(),
            "the same account survived the scan after its owner disconnected, so the guard is refusing every account "
                + "rather than the ones the server answers for: " + data);
    }

    /**
     * The dated shape of the same guard: an online player's file still carries the logout time of the previous session,
     * so an old one says nothing about whether they are here now. This was reachable before unit 4 and is the case
     * {@code /cleanup 1} hit during a long session.
     */
    @Test
    public void cleanupLeavesTheDatedRecordOfAnOnlinePlayerAlone() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final PlayerMock online = this.server.addPlayer("cleanupLongSession");
        TestTeardown.awaitSettled(this.server, "the join's save of " + online.getName());
        final long stale = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(40L);
        this.ageTheRecord(online, stale);
        final File data = this.awaitDataFile(online);
        TestTeardown.awaitSettled(this.server, "the record of " + online.getName());
        this.drainConsole();

        this.dispatchFrom(console, "cleanup", "30", "10000");
        this.awaitConsole(this.expected("cleaned"), "the end of the /essence cleanup scan");

        assertTrue(data.isFile(),
            "/essence cleanup deleted the userdata of an online player whose record still carried the logout time of "
                + "their previous session: a player serving a long session was deletable while standing in the world: "
                + data);
        assertTrue(((ModernUserMap) this.ess.getUsers()).isCached(online.getUniqueId()),
            "the scan dropped the cache entry of a player who is online");
    }

    /**
     * The other half of the same decision: "no login recorded" is not a reason to ignore the thresholds. A record the
     * sender's money figure protects has to survive untouched — and untouched is the assertion, because the old scan
     * rewrote the file of every account with no login, which is a write into data the command was only asked to read.
     */
    @Test
    public void cleanupKeepsAnUndatedAccountTheThresholdProtectsAndDoesNotRewriteIt() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final PlayerMock keeper = this.server.addPlayer("cleanupNoLoginRich");
        // Offline for the same reason: the threshold has to be what protects this record, not the online guard.
        keeper.disconnect();
        TestTeardown.awaitSettled(this.server, "the quit's save of " + keeper.getName());
        this.forgetTheLogin(keeper, BigDecimal.valueOf(50000L));
        final File data = this.dataFile(keeper);
        TestTeardown.awaitSettled(this.server, "the record of " + keeper.getName());
        final byte[] seeded = Files.readAllBytes(data.toPath());
        this.drainConsole();

        this.dispatchFrom(console, "cleanup", "30", "10000");
        this.awaitConsole(this.expected("cleaned"), "the end of the /essence cleanup scan");
        TestTeardown.awaitSettled(this.server, "the scan's writes to " + data);

        assertTrue(data.isFile(),
            "a record holding more money than the sender's threshold was deleted by /essence cleanup 30 10000: " + data);
        assertArrayEquals(seeded, Files.readAllBytes(data.toPath()),
            "the scan rewrote the record of an account it kept: a pass that only reads must leave the file byte for "
                + "byte as it was, and a last-login written here is what used to stop this account from ever being "
                + "cleaned: " + data);
    }

    /**
     * No two nodes of the {@code /essence} tree answer to the same word.
     *
     * <p>{@code EssenceTreeCommand#registerNode} files every label into a {@code TreeMap} keyed case-insensitively, so
     * a node registered under a word another node already holds overwrites it: no error, no log, and the loser is
     * unreachable while its word still sits in the tab-completion list. The tree is collision-free today, and this
     * walks the tree the plugin really builds so it fails on the day that stops being true.</p>
     *
     * <p>The overwritten node is gone from the map rather than shadowed inside it, so the per-node check alone cannot
     * see it: what catches a collision is the listing, where the word appears once per registration. A probe that
     * registered {@code /essence dump} twice failed here and named the second {@code dump}.</p>
     */
    @Test
    public void noTwoNodesOfTheEssenceTreeAnswerToTheSameWord() throws Exception {
        final Commandessence root = new Commandessence();
        final Map<String, EssenceTreeNode> nodes = this.nodesOf(root);

        for (final EssenceTreeNode node : new HashSet<>(nodes.values())) {
            for (final String name : node.names()) {
                final EssenceTreeNode answered = nodes.get(name);
                assertSame(node, answered,
                    "/essence " + name + " is answered by "
                        + (answered == null ? "nothing" : answered.getClass().getSimpleName()) + " rather than "
                        + node.getClass().getSimpleName() + ": two children of the tree claim one word and the tree "
                        + "keeps only the last, so the other handler is unreachable with no error and no log");
            }
        }

        final Field listed = EssenceTreeCommand.class.getDeclaredField("publicNodes");
        listed.setAccessible(true);
        @SuppressWarnings("unchecked")
        final List<String> publicNodes = (List<String>) listed.get(root);
        final TreeSet<String> distinct = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        distinct.addAll(publicNodes);
        assertEquals(distinct.size(), publicNodes.size(),
            "/essence offers a word twice in tab completion, which means two nodes claim it: " + publicNodes);
    }

    /** The label-to-node map the tree really built, which is private to {@code EssenceTreeCommand}. */
    @SuppressWarnings("unchecked")
    private Map<String, EssenceTreeNode> nodesOf(final EssenceTreeCommand root) throws Exception {
        final Field field = EssenceTreeCommand.class.getDeclaredField("nodes");
        field.setAccessible(true);
        return (Map<String, EssenceTreeNode>) field.get(root);
    }

    @Test
    public void homesDeleteIsRefusedWithoutItsOwnNodeAndDeletesNoHome() throws Exception {
        final PlayerMock staff = this.staff("homesDeleteDenied");
        final PlayerMock owner = this.server.addPlayer("homeOwner");
        final User user = this.ess.getUser(owner);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));

        this.assertRefused(staff, "essence.essence.homes.delete", "homes", "delete");

        assertTrue(user.getHomes().contains("base"),
            "/essence homes delete deleted a home for a sender holding only essence.essence: the guard for "
                + "essence.essence.homes.delete must return before the deletion loop starts, or one grant of the "
                + "generic /essence node wipes every home on the server");
    }

    @Test
    public void homesFixIsRefusedWithoutItsOwnNodeAndDeletesNoHome() throws Exception {
        final PlayerMock staff = this.staff("homesFixDenied");
        final PlayerMock owner = this.server.addPlayer("homesFixOwner");
        final User user = this.ess.getUser(owner);
        final WorldMock gone = this.server.addSimpleWorld("homesFixGoneWorld");
        user.setHome("lost", new Location(gone, 0.5, 64.0, 0.5));
        assertTrue(this.server.removeWorld(gone),
            "the world holding the home could not be removed, so no home is deletable and the case proves nothing");

        this.assertRefused(staff, "essence.essence.homes.fix", "homes", "fix");

        assertTrue(user.getHomes().contains("lost"),
            "/essence homes fix deleted a home for a sender holding only essence.essence: the guard for "
                + "essence.essence.homes.fix must return before the deletion loop starts, or one grant of the "
                + "generic /essence node wipes the homes of every world that is not currently loaded");
    }

    @Test
    public void homesFixRunsForAHolderOfItsNode() throws Exception {
        final PlayerMock staff = this.staff("homesFixAllowed");
        final PlayerMock owner = this.server.addPlayer("homesFixOwner2");
        final User user = this.ess.getUser(owner);
        final WorldMock gone = this.server.addSimpleWorld("homesFixGoneWorld2");
        user.setHome("lost", new Location(gone, 0.5, 64.0, 0.5));
        EssenceConfiguration.flushPendingWrites();
        assertTrue(this.server.removeWorld(gone),
            "the world holding the home could not be removed, so the home is not deletable and the case proves nothing");
        this.drain(staff);

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "homes", "fix"), "essence.essence.homes.fix");
        TestTeardown.settleAsyncWork(this.server);

        this.awaitPlayer(staff, this.expected("fixedHomes"), "/essence homes fix to run to completion for a sender "
            + "holding essence.essence.homes.fix: the guard must refuse only a sender without the node, so granting it "
            + "has to reach the body");
    }

    @Test
    public void reloadIsRefusedWithoutItsOwnNode() throws Exception {
        this.assertRefused(this.staff("reloadDenied"), "essence.essence.reload", "reload");
    }

    @Test
    public void debugIsRefusedWithoutItsOwnNode() throws Exception {
        final PlayerMock staff = this.staff("debugDenied");
        final boolean before = this.ess.getSettings().isDebug();
        this.ess.getSettings().setDebug(false);
        try {
            this.assertRefused(staff, "essence.essence.debug", "debug", "on");

            assertFalse(this.ess.getSettings().isDebug(),
                "/essence debug toggled the debug setting for a sender holding only essence.essence: the guard for "
                    + "essence.essence.debug must return before setDebug runs");
        } finally {
            this.ess.getSettings().setDebug(before);
        }
    }

    @Test
    public void dumpIsRefusedWithoutItsOwnNode() throws Exception {
        this.assertRefused(this.staff("dumpDenied"), "essence.essence.dump", "dump");
    }

    @Test
    public void resetDataIsRefusedWithoutItsOwnNode() throws Exception {
        final PlayerMock staff = this.staff("resetDenied");
        final PlayerMock victim = this.server.addPlayer("resetDeniedVictim");
        final User user = this.ess.getUser(victim);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        final File data = this.awaitDataFile(victim);

        this.assertRefused(staff, RESET_NODE, "resetdata");
        this.assertRefused(staff, RESET_OTHERS_NODE, "resetdata", victim.getName());

        assertTrue(data.isFile(),
            "/essence resetdata deleted a player's userdata for a sender holding only essence.essence: the guards for "
                + RESET_NODE + " and " + RESET_OTHERS_NODE + " must return before the backup or the erase starts: "
                + data);
    }

    @Test
    public void resetDataStartsForAHolderOfItsOwnNode() throws Exception {
        final PlayerMock staff = this.staff("resetAllowed");
        this.drain(staff);

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata"), RESET_NODE);

        final String said = this.drain(staff);
        assertTrue(said.contains(this.expected("resetDataStepErase", Integer.valueOf(1), Integer.valueOf(4),
                staff.getName(), staff.getUniqueId())),
            "/essence resetdata did not ask its first step of a sender holding " + RESET_NODE + ": the guard must "
                + "refuse only a sender without the node, so granting it has to reach the body. The sender read: " + said);
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata", "cancel"), RESET_NODE);
    }

    @Test
    public void resetDataCancelsOnAWrongAnswerAndErasesNothing() throws Exception {
        final PlayerMock staff = this.staff("resetWrongAnswer");
        final User user = this.ess.getUser(staff);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        final File data = this.awaitDataFile(staff);
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata"), RESET_NODE);
        this.drain(staff);

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata", "confirm"), RESET_NODE);

        final String said = this.drain(staff);
        assertTrue(said.contains(this.expected("resetDataWrongAnswer", "confirm", Integer.valueOf(1), Integer.valueOf(4))),
            "an answer the first step did not ask for was not reported as a cancellation: a sender who typed the wrong "
                + "word is left unable to tell a refused step from an accepted one. The sender read: " + said);
        assertTrue(data.isFile(),
            "a wrong answer to step 1 erased the sender's userdata: the sequence must cancel before anything is "
                + "touched: " + data);
        assertTrue(this.ess.getUser(staff).getHomes().contains("base"),
            "a wrong answer to step 1 deleted the sender's homes");
    }

    @Test
    public void resetDataSequenceExpiresAndThenCannotBeAnswered() throws Exception {
        final PlayerMock staff = this.staff("resetExpiry");
        final User user = this.ess.getUser(staff);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        final File data = this.awaitDataFile(staff);
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata"), RESET_NODE);
        this.drain(staff);

        this.server.getScheduler().performTicks(20L * 60L);

        final String expired = this.drain(staff);
        assertTrue(expired.contains(this.expected("resetDataExpired", staff.getName())),
            "a sequence left unanswered for a minute was not told to have expired, so the sender waits on a sequence "
                + "that is gone. The sender read: " + expired);

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata", "reset"), RESET_NODE);

        final String afterExpiry = this.drain(staff);
        assertEquals(this.expected("noPerm", RESET_OTHERS_NODE), afterExpiry.trim(),
            "a word that used to answer step 1 was answered as a step after the sequence expired: an expired sequence "
                + "must leave nothing a later word can answer, so the word has to arrive as a fresh invocation — here "
                + "the named form, which this sender without " + RESET_OTHERS_NODE + " may not use — rather than "
                + "advancing a step that no longer exists. The sender read: " + afterExpiry);
        assertTrue(data.isFile(), "the expired sequence erased the sender's userdata: " + data);
        assertTrue(this.ess.getUser(staff).getHomes().contains("base"), "the expired sequence deleted the sender's homes");
    }

    @Test
    public void resetDataStartsOverWhenTheCommandIsRunAgain() throws Exception {
        final PlayerMock staff = this.staff("resetRestart");
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata"), RESET_NODE);
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata", "reset"), RESET_NODE);
        this.drain(staff);

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata"), RESET_NODE);

        final String said = this.drain(staff);
        assertTrue(said.contains(this.expected("resetDataRestarted")),
            "a second invocation of /essence resetdata while a sequence was live did not say the first one was "
                + "discarded. The sender read: " + said);
        assertTrue(said.contains(this.expected("resetDataStepErase", Integer.valueOf(1), Integer.valueOf(4),
                staff.getName(), staff.getUniqueId())),
            "a second invocation did not restart the sequence at step 1. The sender read: " + said);
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata", "cancel"), RESET_NODE);
    }

    @Test
    public void resetDataNamedFormIsRefusedWithoutTheOthersNode() throws Exception {
        final PlayerMock staff = this.staff("resetOthersDenied");
        final PlayerMock victim = this.server.addPlayer("resetOthersDeniedVictim");
        final User user = this.ess.getUser(victim);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        final File data = this.awaitDataFile(victim);

        this.assertRefused(staff, RESET_OTHERS_NODE, "resetdata", victim.getName());

        assertTrue(data.isFile(),
            "the named form erased a player for a sender holding only " + RESET_NODE + ": naming a player has to check "
                + RESET_OTHERS_NODE + " itself, or the node that grants the sender's own reset also grants everybody "
                + "else's: " + data);
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata"), RESET_NODE);
        assertTrue(this.drain(staff).contains(this.expected("resetDataStepErase", Integer.valueOf(1), Integer.valueOf(4),
                staff.getName(), staff.getUniqueId())),
            "the refusal above proves nothing unless the same sender reaches the self form with the same grant");
        this.asPermitted(staff, () -> this.dispatchFrom(staff, "resetdata", "cancel"), RESET_NODE);
    }

    @Test
    public void resetDataRefusesANameItCannotResolve() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.dispatchFrom(console, "resetdata", "SomebodyWhoNeverJoined");

        final String said = this.drainConsole();
        assertTrue(said.contains(this.expected("resetDataUnknownPlayer", "SomebodyWhoNeverJoined")),
            "a name no record answers to was not refused by name: a prefix or a guess here would reset the wrong player. "
                + "The console read: " + said);

        this.dispatchFrom(console, "resetdata", "reset");

        assertTrue(this.drainConsole().contains(this.expected("resetDataUnknownPlayer", "reset")),
            "a refused name left a sequence behind: the next word typed was read as its answer instead of as a new "
                + "invocation, so the refusal did not start from nothing");
    }

    @Test
    public void resetDataRefusesToEraseWhenItsBackupCannotBeWritten() throws Exception {
        final PlayerMock victim = this.server.addPlayer("resetNoBackupVictim");
        this.seed(victim);
        final File folder = this.backupFolder();
        final File parked = new File(folder.getParentFile(), "reset-backups-parked");
        if (folder.exists() && !folder.renameTo(parked)) {
            fail("the backup folder could not be moved aside, so nothing below can make the backup fail: " + folder);
        }
        try {
            assertTrue(folder.createNewFile(),
                "the backup folder could not be replaced with a plain file, so the backup cannot be made to fail: " + folder);
            final CommandSender console = this.server.getConsoleSender();
            this.drainConsole();

            this.walkNamedSequence(console, victim);
            EssenceConfiguration.flushPendingWrites();

            final String said = this.drainConsole();
            assertTrue(said.contains("the folder " + folder.getAbsolutePath() + " could not be created"),
                "a reset whose backup could not be written did not say why: the refusal is the only thing between an "
                    + "operator and an unbacked wipe. The console read: " + said);
            assertTrue(this.dataFile(victim).isFile(),
                "a reset whose backup could not be written deleted the userdata file anyway: the backup has to land "
                    + "before the first store is touched");
            assertTrue(this.ess.getUser(victim).getHomes().contains("base"),
                "a reset whose backup could not be written deleted the player's homes");
            assertFalse(this.ess.getWarnings().get(victim.getName()).isEmpty(),
                "a reset whose backup could not be written cleared the player's warnings");
        } finally {
            assertTrue(folder.delete() || !folder.exists(), "the stand-in file for the backup folder could not be removed");
            parked.renameTo(folder);
        }
    }

    @Test
    public void resetDataClearsEveryStoreOfTheTargetAndLeavesAnotherPlayerAlone() throws Exception {
        final PlayerMock victim = this.server.addPlayer("resetWipeVictim");
        final PlayerMock bystander = this.server.addPlayer("resetWipeBystander");
        this.seed(victim);
        this.seed(bystander);
        final String bystanderBefore = this.readData(bystander);
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.walkNamedSequence(console, victim);
        EssenceConfiguration.flushPendingWrites();

        final String said = this.drainConsole();
        assertEquals(1, this.occurrences(said, this.backupFolder().getAbsolutePath()),
            "/essence resetdata did not tell the console exactly once where the backup is: the operator has no other "
                + "way to find it, and a second copy of the line reads as a second reset. The console read: " + said);

        assertFalse(this.dataFile(victim).isFile(),
            "the completed reset left the target's userdata file on disk, and that file holds the balance, the homes, "
                + "the kit usage, the cooldowns, the mail and every toggle");
        final User after = this.ess.getUser(victim);
        assertTrue(after.getHomes().isEmpty(), "the completed reset left the target's homes in the record: " + after.getHomes());
        assertTrue(after.getMoney().compareTo(BigDecimal.valueOf(1200L)) != 0,
            "the completed reset left the target's balance at " + after.getMoney());
        assertEquals(0L, after.getKitTimestamp("daily"), "the completed reset left the target's kit usage in place");
        assertFalse(after.isMuted(), "the completed reset left the target muted");
        assertNull(after.getJail(), "the completed reset left the target's jail record in place");
        assertTrue(this.ess.getWarnings().get(victim.getName()).isEmpty(),
            "the completed reset left the target's warnings in warn.yml");
        assertEquals(0, this.ess.getBounties().get(victim.getName()).compareTo(BigDecimal.ZERO),
            "the completed reset left a bounty pool on the target");
        assertNull(this.ess.getWarps().getLastOwner(this.warpName(victim)),
            "the completed reset left the target as the last owner of its warp");

        assertEquals(bystanderBefore, this.readData(bystander),
            "the reset rewrote another player's userdata file, so it clears more than the player it names");
        final User untouched = this.ess.getUser(bystander);
        assertTrue(untouched.getHomes().contains("base"), "the reset deleted another player's home");
        assertTrue(untouched.isMuted(), "the reset unmuted another player");
        assertEquals("resetJail", untouched.getJail(), "the reset cleared another player's jail record");
        assertEquals(42L, untouched.getKitTimestamp("daily"), "the reset cleared another player's kit usage");
        assertEquals(1, this.ess.getWarnings().get(bystander.getName()).size(),
            "the reset cleared another player's warnings");
        assertEquals(0, this.ess.getBounties().get(bystander.getName()).compareTo(BigDecimal.TEN),
            "the reset cleared the bounty on another player");
        assertEquals(bystander.getUniqueId(), this.ess.getWarps().getLastOwner(this.warpName(bystander)),
            "the reset cleared another player's warp ownership");
    }

    @Test
    public void resetDataWritesABackupThatParsesWithThePlayersRecord() throws Exception {
        final PlayerMock victim = this.server.addPlayer("resetBackupVictim");
        this.seed(victim);
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.walkNamedSequence(console, victim);
        EssenceConfiguration.flushPendingWrites();

        final File[] backups = this.backupsFor(victim);
        assertEquals(1, backups.length,
            "a completed reset wrote " + backups.length + " backups for one player instead of one: " + this.backupFolder());
        final JsonObject root = JsonParser.parseString(this.readText(backups[0])).getAsJsonObject();
        assertTrue(root.has("meta") && root.has("userdata") && root.has("warnings") && root.has("bounty")
                && root.has("warps") && root.has("stores"),
            "the backup does not hold the sections a restore needs: " + root);
        assertEquals(victim.getUniqueId().toString(), root.getAsJsonObject("meta").get("target-uuid").getAsString(),
            "the backup does not name the player it belongs to: " + root.getAsJsonObject("meta"));
        final JsonObject userdata = root.getAsJsonObject("userdata");
        assertTrue(userdata.has("homes") && userdata.getAsJsonObject("homes").has("base"),
            "the backup does not carry the homes it was written to protect: " + userdata);
        assertEquals(1, root.getAsJsonArray("warnings").size(), "the backup does not carry the warnings it removed: " + root);
        assertEquals("10", root.getAsJsonObject("bounty").get("total").getAsString(),
            "the backup does not carry the bounty it removed: " + root.getAsJsonObject("bounty"));
        assertEquals(1, root.getAsJsonArray("warps").size(), "the backup does not carry the warp ownership it cleared: " + root);
    }

    @Test
    public void resetDataLeavesOpAndPermissionStateIdentical() throws Exception {
        final PlayerMock victim = this.server.addPlayer("resetOpVictim");
        this.seed(victim);
        victim.setOp(true);
        final PermissionAttachment granted = victim.addAttachment(this.ess, "essence.fly.others", true);
        this.ess.getUser(victim);
        EssenceConfiguration.flushPendingWrites();
        final boolean opBefore = victim.isOp();
        final boolean nodeBefore = victim.hasPermission("essence.fly.others");
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        try {
            this.walkNamedSequence(console, victim);
            EssenceConfiguration.flushPendingWrites();

            assertEquals(opBefore, victim.isOp(),
                "the reset changed the player's op flag: the wipe is scoped to Essence data and may not touch it");
            assertEquals(nodeBefore, victim.hasPermission("essence.fly.others"),
                "the reset changed a permission node the player held: nothing here may grant or take a permission");
            assertTrue(victim.isOp(), "the case needs an operator to prove anything, and one was not set");
            assertTrue(victim.hasPermission("essence.fly.others"),
                "the case needs a node the player holds to prove anything, and one was not attached");
            assertFalse(this.dataFile(victim).isFile(),
                "the wipe did not run, so this case proves nothing about the op flag or the node");
        } finally {
            granted.remove();
            victim.setOp(false);
        }
    }

    @Test
    public void resetDataTellsTheOnlineTargetOnceAndAnOfflineTargetNotAtAll() throws Exception {
        final PlayerMock online = this.server.addPlayer("resetNotifiedVictim");
        this.seed(online);
        final PlayerMock offline = this.server.addPlayer("resetSilentVictim");
        this.seed(offline);
        this.drain(online);
        this.drain(offline);
        offline.disconnect();
        TestTeardown.settleAsyncWork(this.server);
        final CommandSender console = this.server.getConsoleSender();
        final String notice = this.expected("resetDataTargetReset", "Console");
        this.drainConsole();

        this.walkNamedSequence(console, online);
        EssenceConfiguration.flushPendingWrites();

        final String toldTarget = this.drain(online);
        assertEquals(1, this.occurrences(toldTarget, notice),
            "the player whose homes, balance and mail were just erased was not told exactly once who erased them: they "
                + "find out by typing /home otherwise, and a player holding no record of being told cannot ask an "
                + "operator what happened. What they read: " + toldTarget);
        assertEquals(1, this.occurrences(this.drainConsole(), this.backupFolder().getAbsolutePath()),
            "the sender's success line was not exactly one for a reset that had a target to notify as well");

        this.walkNamedSequence(console, offline);
        EssenceConfiguration.flushPendingWrites();

        assertFalse(this.dataFile(offline).isFile(),
            "the reset of a player who logged out before it finished did not erase their record");
        assertEquals(0, this.occurrences(this.drain(offline), notice),
            "a player who was offline at the reset was messaged anyway: nothing may be sent to a target the plugin has "
                + "to look up to reach");
    }

    @Test
    public void resetDataSequencesFromTwoSendersDoNotInterleave() throws Exception {
        final PlayerMock first = this.staff("resetFirstSender");
        final PlayerMock second = this.staff("resetSecondSender");
        final PlayerMock firstTarget = this.server.addPlayer("resetFirstTarget");
        final PlayerMock secondTarget = this.server.addPlayer("resetSecondTarget");
        this.seed(firstTarget);
        this.seed(secondTarget);
        final PermissionAttachment firstNode = first.addAttachment(this.ess, RESET_OTHERS_NODE, true);
        final PermissionAttachment secondNode = second.addAttachment(this.ess, RESET_OTHERS_NODE, true);
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            this.dispatchFrom(first, "resetdata", firstTarget.getName());
            this.dispatchFrom(second, "resetdata", secondTarget.getName());
            this.drain(first);
            this.drain(second);

            this.dispatchFrom(first, "resetdata", "reset");
            this.drain(first);

            this.dispatchFrom(second, "resetdata", firstTarget.getName());

            final String secondSaid = this.drain(second);
            assertTrue(secondSaid.contains(this.expected("resetDataWrongAnswer", firstTarget.getName(),
                    Integer.valueOf(1), Integer.valueOf(5))),
                "a word that only answers the first sender's sequence was accepted by the second sender's: two people "
                    + "typing at once are feeding one wipe. The second sender read: " + secondSaid);

            this.dispatchFrom(first, "resetdata", firstTarget.getName());

            final String firstSaid = this.drain(first);
            assertTrue(firstSaid.contains(this.expected("resetDataStepBackup", Integer.valueOf(3), Integer.valueOf(5),
                    firstTarget.getName(), firstTarget.getUniqueId(), "reset-backups")),
                "the second sender's cancelled sequence took the first sender's with it: the first sender is no longer "
                    + "on the step its own answer reached. The first sender read: " + firstSaid);
            assertTrue(this.dataFile(firstTarget).isFile(), "the interleaving erased the first sender's target");
            assertTrue(this.dataFile(secondTarget).isFile(), "the interleaving erased the second sender's target");
            this.dispatchFrom(first, "resetdata", "cancel");
            this.drain(first);
        } finally {
            Essence.TESTING = testing;
            firstNode.remove();
            secondNode.remove();
        }
    }

    @Test
    public void debugRunsForAHolderOfItsNode() throws Exception {
        final PlayerMock staff = this.staff("debugAllowed");
        final boolean before = this.ess.getSettings().isDebug();
        this.ess.getSettings().setDebug(false);
        try {
            this.drain(staff);
            this.asPermitted(staff, () -> this.dispatchFrom(staff, "debug", "on"), "essence.essence.debug");

            assertTrue(this.ess.getSettings().isDebug(),
                "/essence debug did not enable debug mode for a sender holding essence.essence.debug: the guard "
                    + "must refuse only a sender without the node, so granting it has to reach the body");
            assertTrue(this.drain(staff).contains("debug mode enabled"),
                "/essence debug reached the body without telling the sender: a silent run leaves the admin "
                    + "unable to tell a toggle from a refusal");
        } finally {
            this.ess.getSettings().setDebug(before);
        }
    }

    @Test
    public void theConsoleReachesTheGuardedSubCommands() throws Exception {
        final boolean before = this.ess.getSettings().isDebug();
        this.ess.getSettings().setDebug(false);
        try {
            this.drainConsole();

            this.dispatchFrom(this.server.getConsoleSender(), "debug", "on");

            assertTrue(this.ess.getSettings().isDebug(),
                "the console was refused by an essence.essence.* guard: CommandSource#isAuthorized answers true for "
                    + "every non-player sender, and the console is the sender an operator has when no permission "
                    + "plugin is installed, so it must keep reaching these sub-commands");
        } finally {
            this.ess.getSettings().setDebug(before);
        }
    }

    @Test
    public void cleanupWithoutADayCountAnswersWithItsUsage() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.dispatchFrom(console, "cleanup");

        this.assertAnsweredWithItsUsage(this.drainConsole(), "/essence cleanup <days> [money] [homes]", "cleanup");
    }

    @Test
    public void cleanupWithADayCountThatIsNotANumberAnswersWithItsUsage() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.dispatchFrom(console, "cleanup", "soon");

        this.assertAnsweredWithItsUsage(this.drainConsole(), "/essence cleanup <days> [money] [homes]", "cleanup soon");
    }

    @Test
    public void homesWithoutASubCommandAnswersWithItsUsage() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.dispatchFrom(console, "homes");

        this.assertAnsweredWithItsUsage(this.drainConsole(), "/essence homes (fix | delete [world])", "homes");
    }

    @Test
    public void homesWithAnUnknownSubCommandAnswersWithItsUsage() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.dispatchFrom(console, "homes", "explode");

        this.assertAnsweredWithItsUsage(this.drainConsole(), "/essence homes (fix | delete [world])", "homes explode");
    }

    /**
     * The homes that strand players are exactly the ones recorded in a world that is unloaded or deleted, so a
     * world filter that refuses such a name refuses the case it exists for.
     *
     * <p>The command used to answer {@code invalidWorld} before it looked at a single home. It now decides from the
     * world name the record holds, which is what a home in an unloaded world still has, and deletes through the user
     * map's UUID cache; the fixture seeds that cache so the loop has the owner to visit, and reads the home back off
     * the user the loop visits. The userdata file itself is not asserted: in this fixture the command's save does not
     * reach the file within the case, so a record read here says nothing about whether the deletion happened.</p>
     */
    @Test
    public void homesDeleteAcceptsAWorldThatIsNotLoaded() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final PlayerMock owner = this.server.addPlayer("homesDeleteGoneOwner");
        final User user = this.ess.getUser(owner);
        final WorldMock gone = this.server.addSimpleWorld("homesDeleteGoneWorld");
        user.setHome("lost", new Location(gone, 0.5, 64.0, 0.5));
        user.setHome("here", new Location(this.world, 1.5, 64.0, 1.5));
        EssenceConfiguration.flushPendingWrites();
        // The delete walks the user map's UUID cache, which a real join fills through getUser(Player); this asserts the
        // fixture has done the same, so an empty cache cannot make the case pass by visiting nobody.
        this.ess.getUsers().loadUncachedUser(owner);
        assertTrue(this.ess.getUsers().getAllUserUUIDs().contains(owner.getUniqueId()),
            "the fixture did not cache the owner's UUID, so the delete loop had nobody to walk and the case could not "
                + "tell a filter that works from one that was never asked");
        assertTrue(this.server.removeWorld(gone), "the world under test has to be gone for this case to mean anything");
        assertEquals("homesDeleteGoneWorld", user.getHomeWorld("lost"),
            "the home was not recorded against the world the filter is asked for before the command ran, so a home "
                + "missing afterwards would not show the command deleted anything");
        this.drainConsole();

        this.dispatchFrom(console, "homes", "delete", "homesDeleteGoneWorld");
        TestTeardown.settleAsyncWork(this.server);
        EssenceConfiguration.flushPendingWrites();

        // The prompt is marshalled onto the primary thread, so it arrives through a queued task: wait for it on the
        // wait that ticks, and assert over everything the console read while waiting.
        final String said = this.awaitConsole("homesDeleteGoneWorld", "the /essence homes delete prompt");
        assertFalse(said.contains(this.expected("invalidWorld")),
            "/essence homes delete refused a world that is not loaded: the live world lookup answers null for "
                + "exactly the homes an operator has to clear. The console read: " + said);
        assertTrue(said.contains("homesDeleteGoneWorld") && said.contains("1 player"),
            "/essence homes delete told the admin which world it would clear and not how many players it is about to "
                + "strip: an operator who typed /essence homes expecting a listing reads a prompt with no number in it "
                + "and finds out what it did afterwards. The prompt has to name the world and the count of players "
                + "whose homes match it. The console read: " + said);
        this.awaitConsole(this.expected("deletedHomesWorld", "homesDeleteGoneWorld"),
            "/essence homes delete to report the world it was asked to clear. The console had read: " + said);
        assertNull(user.getHomeWorld("lost"),
            "/essence homes delete kept the home recorded in the world it was asked to clear: the filter compares the "
                + "world name the record holds, which is the only thing a home in an unloaded world still has, so a "
                + "surviving home here is a home the filter matched and the loop then failed to delete");
        assertTrue(user.getHomes().contains("here"),
            "/essence homes delete cleared homes outside the world it was asked for: the filter must match on the "
                + "recorded world name and nothing else");
    }

    /**
     * The prompt counts the players whose homes it is about to strip, not the homes: an operator reading "4 homes" for
     * two accounts has been told the size of the wrong thing, and a set of home names folds these two players into one
     * entry because both call the home {@code home} — which is the collapse this case rules out.
     *
     * <p>The remaining collapse, a set of player names folding every user the store cannot name into one null entry, is
     * held by the loop the collection walks rather than by a record here: {@code addPlayer} always names its player and
     * a UUID only enters the user map's cache through a player, so this fixture cannot build a nameless user to count.
     * </p>
     */
    @Test
    public void homesDeleteCountsPlayersAndNotTheirHomes() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final WorldMock gone = this.server.addSimpleWorld("homesDeleteCountedWorld");
        final PlayerMock[] owners = {this.server.addPlayer("homesDeleteCountedOne"),
            this.server.addPlayer("homesDeleteCountedTwo")};
        for (final PlayerMock owner : owners) {
            final User homeOwner = this.ess.getUser(owner);
            homeOwner.setHome("home", new Location(gone, 0.5, 64.0, 0.5));
            homeOwner.setHome("spare", new Location(gone, 1.5, 64.0, 1.5));
            EssenceConfiguration.flushPendingWrites();
            this.ess.getUsers().loadUncachedUser(owner);
            assertTrue(this.ess.getUsers().getAllUserUUIDs().contains(owner.getUniqueId()),
                "the fixture did not cache " + owner.getName() + "'s UUID, so the delete loop had nobody to walk");
        }
        assertTrue(this.server.removeWorld(gone), "the world under test has to be gone for this case to mean anything");
        this.drainConsole();

        this.dispatchFrom(console, "homes", "delete", "homesDeleteCountedWorld");
        TestTeardown.settleAsyncWork(this.server);
        EssenceConfiguration.flushPendingWrites();

        final String said = this.awaitConsole("homesDeleteCountedWorld", "the /essence homes delete prompt");
        assertTrue(said.contains("2 players"),
            "/essence homes delete told the admin a number that is not the players whose homes it will strip: two "
                + "accounts hold four homes between them in the world it was asked for, so the prompt says 2 players — "
                + "a count of home names reads 1 here, and a count of homes reads 4. The console read: " + said);
    }

    /**
     * The map's promise, made executable: one {@code User} per UUID. Two lookups of a UUID the cache does not hold
     * must be handed the same object, and two that ask at the same moment must share one construction.
     *
     * <p>This is the invariant the case below needs, not a decoration. While the second lookup built a second user, a
     * mass delete and a login held one record each and the later write dropped the other's field, which is a data loss
     * no amount of serialising writes can prevent: two holders cannot be merged by a lock.</p>
     */
    @Test
    public void oneUuidIsOneUserWhicheverWayItIsAskedFor() throws Exception {
        final PlayerMock owner = this.server.addPlayer("oneUserPerUuid");
        this.ess.getUser(owner).setHome("here", new Location(this.world, 0.5, 64.0, 0.5));
        EssenceConfiguration.flushPendingWrites();
        final UUID id = owner.getUniqueId();

        this.ess.getUsers().invalidate(id);
        final User first = this.ess.getUsers().loadUncachedUser(id);
        final User second = this.ess.getUsers().loadUncachedUser(id);
        assertNotNull(first, "the fixture has no record for " + owner.getName() + ", so the lookups below prove nothing");
        assertSame(first, second,
            "two lookups of one UUID were handed two User objects, so a walk over the user map and a player's own "
                + "session can each hold a record for one file: every field one writes is marshalled from its own "
                + "holder, and the later write puts the other's changes back to what it had read");

        this.ess.getUsers().invalidate(id);
        final CountDownLatch together = new CountDownLatch(1);
        final ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            final List<Future<User>> asked = new ArrayList<>();
            for (int caller = 0; caller < 2; caller++) {
                asked.add(callers.submit(() -> {
                    together.await();
                    return this.ess.getUsers().loadUncachedUser(id);
                }));
            }
            together.countDown();
            final User one = asked.get(0).get(30, TimeUnit.SECONDS);
            final User other = asked.get(1).get(30, TimeUnit.SECONDS);
            assertNotNull(one, "one of the two lookups found no record for " + owner.getName());
            assertSame(one, other,
                "two callers asking at the same moment for one UUID were handed two User objects: a cache check is a "
                    + "check-then-act race, so the construction has to be shared as well as the lookup");
        } finally {
            callers.shutdownNow();
        }
    }

    /**
     * The map's promise, made executable: one {@code User} per UUID. Two lookups of a UUID the cache does not hold
     * must be handed the same object, and two that ask at the same moment must share one construction.
     *
     * <p>This is the invariant the case below needs, not a decoration. While the second lookup built a second user, a
     * mass delete and a login held one record each and the later write dropped the other's field, which is a data loss
     * no amount of serialising writes can prevent: two holders cannot be merged by a lock.</p>
     */
    @Test
    public void oneUuidIsOneUserWhicheverWayItIsAskedFor() throws Exception {
        final PlayerMock owner = this.server.addPlayer("oneUserPerUuid");
        this.ess.getUser(owner).setHome("here", new Location(this.world, 0.5, 64.0, 0.5));
        EssenceConfiguration.flushPendingWrites();
        final UUID id = owner.getUniqueId();

        this.ess.getUsers().invalidate(id);
        final User first = this.ess.getUsers().loadUncachedUser(id);
        final User second = this.ess.getUsers().loadUncachedUser(id);
        assertNotNull(first, "the fixture has no record for " + owner.getName() + ", so the lookups below prove nothing");
        assertSame(first, second,
            "two lookups of one UUID were handed two User objects, so a walk over the user map and a player's own "
                + "session can each hold a record for one file: every field one writes is marshalled from its own "
                + "holder, and the later write puts the other's changes back to what it had read");

        this.ess.getUsers().invalidate(id);
        final CountDownLatch together = new CountDownLatch(1);
        final ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            final List<Future<User>> asked = new ArrayList<>();
            for (int caller = 0; caller < 2; caller++) {
                asked.add(callers.submit(() -> {
                    together.await();
                    return this.ess.getUsers().loadUncachedUser(id);
                }));
            }
            together.countDown();
            final User one = asked.get(0).get(30, TimeUnit.SECONDS);
            final User other = asked.get(1).get(30, TimeUnit.SECONDS);
            assertNotNull(one, "one of the two lookups found no record for " + owner.getName());
            assertSame(one, other,
                "two callers asking at the same moment for one UUID were handed two User objects: a cache check is a "
                    + "check-then-act race, so the construction has to be shared as well as the lookup");
        } finally {
            callers.shutdownNow();
        }
    }

    /**
     * A mass delete walks every user on the async pool while a player's own session rewrites that player's file, so one
     * record has two writers. Whatever the run removes and whatever the login records must both be in the file
     * afterwards: a home the delete took and still on disk, or a login stamp that is not there, is one writer's work
     * written from a snapshot the other had already moved past.
     *
     * <p>The login is driven as {@code User#setLastLogin}, which is the call the join flow makes, because this fixture
     * cannot issue a second join for a player object that already exists. The walk's own summary is the wait: it is
     * sent from the primary thread after the last removal, and the wait ticks, so it tells a run that finished from one
     * whose phase-two task was still going when the file was read. The file is read raw, because rebuilding a user
     * saves the holder first and would put the in-memory state back over the very loss this case is about.</p>
     */
    @Test
    public void aMassDeleteBesideALoginKeepsOneRecord() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        final PlayerMock owner = this.server.addPlayer("homesDeleteLoginOwner");
        final User user = this.ess.getUser(owner);
        final WorldMock world = this.server.addSimpleWorld("homesDeleteLoginWorld");
        for (int home = 0; home < 40; home++) {
            user.setHome("loginhome" + home, new Location(world, home + 0.5, 64.0, 0.5));
        }
        EssenceConfiguration.flushPendingWrites();
        this.ess.getUsers().loadUncachedUser(owner);
        final File record = this.userRecord(user);
        this.drainConsole();

        final long login = 1_600_000_000_777L;
        this.dispatchFrom(console, "homes", "delete", "homesDeleteLoginWorld");
        // The join flow's own write, on this thread while the delete walks the store on the async pool.
        user.setLastLogin(login);
        final String said = this.awaitConsole(this.expected("deletedHomesWorld", "homesDeleteLoginWorld"),
            "the /essence homes delete run to report the world it cleared");

        final String onDisk = readText(record);
        assertFalse(onDisk.contains("loginhome"),
            "/essence homes delete reported clearing the world and the player's file still holds homes from it: the "
                + "delete's write and the login's write both landed, and one of them wrote a record it had read before "
                + "the other ran. The console read: " + said + " The file read: " + onDisk);
        assertTrue(onDisk.contains(String.valueOf(login)),
            "the login stamp a session recorded while that player's homes were deleted beside it is not in their file: "
                + "the run reported clearing them and the record kept the earlier stamp, so one of the two writes went "
                + "to disk from a snapshot the other had already moved past. The console read: " + said
                + " The file read: " + onDisk);
    }

    /**
     * A name the server has never seen has no entry in the user map's cache, and reading one out of it turned a
     * typo into an internal error.
     */
    @Test
    public void usermapAnswersANameItHasNeverSeenAsAnUnknownUser() throws Exception {
        final PlayerMock staff = this.staff("usermapUnknown");
        this.drain(staff);

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "usermap", "nosuchplayer"), "essence.usermap");

        final String said = this.drain(staff);
        assertTrue(said.contains(this.expected("userDoesNotExist", "nosuchplayer")),
            "/essence usermap for a name the server has never seen did not say so: the cache lookup answered null "
                + "and the command called toString() on it. The sender read: " + said);
        assertFalse(said.contains(INTERNAL_ERROR_PROSE),
            "/essence usermap for an unknown name arrived as an internal error: " + said);
    }

    @Test
    public void aSubCommandTypedInAnotherCaseIsStillThatSubCommand() throws Exception {
        final CommandSender console = this.server.getConsoleSender();
        this.drainConsole();

        this.dispatchFrom(console, "HOMES");

        this.assertAnsweredWithItsUsage(this.drainConsole(), "/essence homes (fix | delete [world])", "HOMES");
    }

    /**
     * {@code /essence cmd} was the one node with no check of its own: a sender holding only the generic
     * {@code essence.essence} could list the commands the plugin relays to other plugins. This case used to pin
     * that hole as the intended behaviour ("the base node keeps reaching the harmless sub-commands"), which is why
     * it is rewritten rather than kept alongside the refusal below.
     */
    @Test
    public void commandListIsRefusedWithoutItsOwnNode() throws Exception {
        this.assertRefused(this.staff("commandListDenied"), "essence.essence.cmd", "cmd");
    }

    @Test
    public void commandListRunsForAHolderOfItsOwnNode() throws Exception {
        final PlayerMock staff = this.staff("commandListAllowed");

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "cmd"), "essence.essence.cmd");

        assertTrue(this.drain(staff).contains(this.expected("blockListEmpty")),
            "/essence cmd was refused for a sender holding essence.essence.cmd: the gate must refuse only a sender "
                + "without the node, so granting it has to reach the body");
    }

    /**
     * Asserts a sub-command answered a usage mistake with its own usage line, and not with the
     * {@code internalError} sentence and the stack trace the dispatcher adds to a bare exception.
     *
     * @param said everything the console read during the dispatch
     * @param usage the usage line the sub-command has to answer with
     * @param typed what the console typed, for the failure message
     */
    private void assertAnsweredWithItsUsage(final String said, final String usage, final String typed) {
        assertTrue(said.contains(usage),
            "/essence " + typed + " did not answer with its own usage line (" + usage + "): a usage mistake "
                + "leaves the admin with no shape to type. The console read: " + said);
        assertFalse(said.contains(INTERNAL_ERROR_PROSE),
            "/essence " + typed + " reported an internal error for a usage mistake: " + said);
    }

    /**
     * Gives an account the shape the cleanup cases are about: no login recorded, and the money the caller seeds.
     *
     * <p>The join flow stamps its own login and saves it from the async pool, so the write is settled first and the
     * two timestamps are zeroed afterwards. The wait then reads the file rather than the cached instance, because the
     * scan reads the record a restart would read as well as this one.</p>
     *
     * @param player the account under test
     * @param money the balance the record has to hold
     */
    private void forgetTheLogin(final PlayerMock player, final BigDecimal money) {
        final User user = this.ess.getUser(player);
        TestTeardown.awaitSettled(this.server, "the join's save of " + player.getName());
        try {
            user.setMoney(money, false);
        } catch (final MaxMoneyException tooMuch) {
            fail("the fixture could not set the balance of " + player.getName() + ": " + tooMuch.getMessage());
        }
        final File data = this.dataFile(player);
        // setLastLogin writes on the calling thread and puts the previous value back when the disk refuses the write,
        // so one refused save leaves the record stamped and the wait below can never be satisfied. Three zeroings, each
        // settled first, turn that into a retry instead of a red run that names a login timestamp no test can remove.
        for (int attempt = 1; attempt <= 3; attempt++) {
            user.setLastLogin(0L);
            user.setLastLogout(0L);
            if (!RECORDED_LOGIN.matcher(this.readTextQuietly(data)).find()) {
                return;
            }
            TestTeardown.awaitSettled(this.server, "the write of the cleared login of " + player.getName());
        }
        fail("the userdata record at " + data + " still carries a login timestamp after three zeroings. The store holds "
            + user.getLastLogin() + " for the login, so "
            + (user.getLastLogin() == 0L
                    ? "the write of the zero was refused and the previous value restored"
                    : "the store kept the stamp the join wrote")
            + ". The record reads: " + this.readTextQuietly(data));
    }

    /**
     * Gives an account the shape a dormant one has: no money, no homes, and a last-seen 40 days old. The join flow
     * stamps its own timestamps and saves them from the async pool, so the caller settles before this runs.
     *
     * @param player the account under test
     * @param lastSeen the timestamp the record has to carry
     */
    private void ageTheRecord(final PlayerMock player, final long lastSeen) {
        final User user = this.ess.getUsers().loadUncachedUser(player.getUniqueId());
        assertNotNull(user, "the fixture has no user record for " + player.getName() + ", so the scan has nothing to visit");
        try {
            user.setMoney(BigDecimal.ZERO, false);
        } catch (final MaxMoneyException tooMuch) {
            fail("the fixture could not zero the balance of " + player.getName() + ": " + tooMuch.getMessage());
        }
        user.setLastLogin(lastSeen);
        user.setLastLogout(lastSeen);
    }

    /** The bytes of a file, or an empty string while a write holds it, for a wait that re-reads on every pass. */
    private String readTextQuietly(final File file) {
        try {
            return this.readText(file);
        } catch (final IOException notWrittenYet) {
            return "";
        }
    }

    /**
     * Waits, bounded, for the console to read a sentence, so a case can tell a scan that finished from one whose
     * async task is still running, and fails naming the sentence it waited for.
     *
     * <p>Ticks the scheduler on every pass. The report the scan ends with is sent from the primary thread, so it sits
     * in a queued task until a tick runs it: a wait that only sleeps sees nothing however long it waits, and blames the
     * command for a reply that is already on its way.</p>
     *
     * @param fragment the sentence the console has to read
     * @param what what the wait is for, for the failure to name
     * @return everything the console read while waiting, so a failing assertion can print it
     */
    private String awaitConsole(final String fragment, final String what) {
        final StringBuilder read = new StringBuilder();
        final long deadline = System.currentTimeMillis() + CONSOLE_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            read.append(this.drainConsole());
            if (read.indexOf(fragment) >= 0) {
                return read.toString();
            }
            this.server.getScheduler().performTicks(1L);
            try {
                Thread.sleep(CONSOLE_POLL_MS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + what);
            }
        }
        fail("waited " + CONSOLE_TIMEOUT_MS + " ms for " + what + " and the console never read it: it read " + read);
        return read.toString();
    }

    /**
     * Waits, bounded, for a player to read a sentence, ticking the scheduler on every pass.
     *
     * <p>The same reason as {@link #awaitConsole(String, String)}: a reply the scan marshals onto the primary thread
     * sits in a queued task until a tick runs it, so a wait that only sleeps sees nothing however long it waits.</p>
     *
     * @param player the player the command answered
     * @param fragment the sentence the player has to read
     * @param what what the wait is for, for the failure to name
     * @return everything the player read while waiting, so a failing assertion can print it
     */
    private String awaitPlayer(final PlayerMock player, final String fragment, final String what) {
        final StringBuilder read = new StringBuilder();
        final long deadline = System.currentTimeMillis() + CONSOLE_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            read.append(this.drain(player));
            if (read.indexOf(fragment) >= 0) {
                return read.toString();
            }
            this.server.getScheduler().performTicks(1L);
            try {
                Thread.sleep(CONSOLE_POLL_MS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + what);
            }
        }
        fail("waited " + CONSOLE_TIMEOUT_MS + " ms for " + what + " and the player never read it: it read " + read);
        return read.toString();
    }

    /**
     * Dispatches one sub-command from a sender holding only {@code essence.essence} and asserts the
     * refusal is the stock {@code noPerm} sentence naming the node the sub-command checks.
     *
     * @param player the sender, already holding {@code essence.essence}
     * @param node the node the sub-command under test must check
     * @param args the command label's arguments, without {@code /essence}
     */
    private void assertRefused(final PlayerMock player, final String node, final String... args) throws Exception {
        this.drain(player);
        this.asPermitted(player, () -> this.dispatchFrom(player, args));

        final String said = this.drain(player);
        assertTrue(said.contains(this.expected("noPerm", node)),
            "/essence " + String.join(" ", args) + " was not refused by a check for " + node + ": a sender "
                + "holding only essence.essence must be told the node it lacks, or the generic /essence grant "
                + "still reaches a destructive sub-command. The sender read: " + said);
    }

    /**
     * A staff member holding {@code essence.essence} and nothing else, which is the grant that used to
     * reach every sub-command.
     *
     * @param name the player name
     * @return the created player
     */
    private PlayerMock staff(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.addAttachment(this.ess, PARENT_NODE, true);
        this.ess.getUser(player);
        this.drain(player);
        return player;
    }

    /**
     * Gives one player a record in every store {@code /essence resetdata} clears, so a case can tell a completed
     * wipe from a wipe that only deleted the userdata file. The warp is named after the player, because a warp's
     * ownership record is what a reset has to clear without deleting the warp itself.
     *
     * @param player the player to give data to
     */
    private void seed(final PlayerMock player) throws Exception {
        final User user = this.ess.getUser(player);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        user.setMoney(BigDecimal.valueOf(1200L), false);
        user.setKitTimestamp("daily", 42L);
        user.setMuted(true);
        user.setJail("resetJail");
        this.ess.getWarnings().add(player.getName(), "resetIssuer", "resetReason");
        this.ess.getBounties().add(player.getName(), BigDecimal.TEN);
        this.ess.getWarps().setWarp(user, this.warpName(player), new Location(this.world, 1.5, 64.0, 1.5));
        // The file has to be on disk before the command runs: a case that reads it afterwards to prove the wipe
        // happened, or that it spared another player, sees nothing at all when the write had not landed.
        this.awaitDataFile(player);
    }

    /**
     * Answers every step of the named form of {@code /essence resetdata} as the sender given, so a case can reach the
     * erase with the sequence the command actually demands.
     *
     * @param sender the sender to type the sequence
     * @param target the player named in it
     */
    private void walkNamedSequence(final CommandSender sender, final PlayerMock target) throws Exception {
        this.dispatchFrom(sender, "resetdata", target.getName());
        this.dispatchFrom(sender, "resetdata", "reset");
        this.dispatchFrom(sender, "resetdata", target.getName());
        this.dispatchFrom(sender, "resetdata", "essence");
        this.dispatchFrom(sender, "resetdata", target.getUniqueId().toString().substring(0, 8));
        this.dispatchFrom(sender, "resetdata", "confirm");
    }

    /** The name of the warp {@link #seed(PlayerMock)} gives a player. */
    private String warpName(final PlayerMock player) {
        return player.getName().toLowerCase(Locale.ENGLISH) + "warp";
    }

    /** The userdata file the plugin writes for one player. */
    private File dataFile(final PlayerMock player) {
        return new File(new File(this.ess.getDataFolder(), "userdata"), player.getUniqueId() + ".yml");
    }

    /**
     * The userdata file of a player whose record a case just seeded, once the write has reached the disk.
     *
     * <p>{@code User#save()} and every store save go through {@link EssenceConfiguration#save()}, which does not write:
     * it hands a snapshot of the record to the write queue, and a save that arrives while the join flow holds that
     * record's transaction is dropped outright and replaced by the save that closes it. The player a case adds is
     * joined by {@code delayedJoin} on the scheduler's async pool, so the record on disk is usually that thread's
     * write rather than the case's. {@link TestTeardown#awaitFile} is what waits for it.
     *
     * @param player the player whose userdata file is awaited
     * @return the file, present on disk
     */
    private File awaitDataFile(final PlayerMock player) {
        final File file = this.dataFile(player);
        TestTeardown.awaitFile(this.server, file, "the userdata record of " + player.getName());
        return file;
    }

    /** The folder {@code /essence resetdata} writes its pre-wipe backups to. */
    private File backupFolder() {
        return new File(this.ess.getDataFolder(), "reset-backups");
    }

    /** The backups one player has, by the UUID their names start with. */
    private File[] backupsFor(final PlayerMock player) {
        final File[] files = this.backupFolder().listFiles();
        final List<File> owned = new ArrayList<>();
        if (files != null) {
            for (final File file : files) {
                if (file.getName().startsWith(player.getUniqueId().toString())) {
                    owned.add(file);
                }
            }
        }
        return owned.toArray(new File[0]);
    }

    /**
     * How many times one text appears in what a sender read, so a case can tell "told once" from "told at all".
     *
     * @param said everything the sender read during the dispatch
     * @param text the text to count
     * @return the number of occurrences
     */
    private int occurrences(final String said, final String text) {
        int found = 0;
        int from = said.indexOf(text);
        while (from >= 0) {
            found++;
            from = said.indexOf(text, from + text.length());
        }
        return found;
    }

    /** Everything one player's userdata file holds, as the bytes the next reader would see. */
    private String readData(final PlayerMock player) throws IOException {
        return this.readText(this.dataFile(player));
    }

    private String readText(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private void dispatchFrom(final CommandSender sender, final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand("essence");
        assertNotNull(command, "plugin.yml no longer declares /essence, so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, "essence", args);
    }

    /**
     * Runs the body with {@code Essence.TESTING} off and exactly these nodes granted to the player.
     * TESTING denies every node whatever attachments the mock player holds, so a case that turns on a
     * node has to leave it off; the attachments are removed afterwards so no case inherits another's.
     */
    private void asPermitted(final PlayerMock player, final PermittedRun body, final String... nodes) throws Exception {
        final PermissionAttachment[] attachments = new PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(this.ess, nodes[i], true);
        }
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = testing;
            for (final PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    /** The wording an admin reads for a translation key, rendered the way the sender renders it. */
    private String expected(final String key, final Object... args) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args));
    }

    /** The userdata file a user's writes land in. */
    private File userRecord(final User user) {
        return new File(new File(this.ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Empties the console's message queue, so a case reads only what its own dispatch produced. */
    private String drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = console.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = console.nextMessage();
        }
        return builder.toString();
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }
}
