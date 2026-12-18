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

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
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
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EssenceTreePermissionsTest {

    /** The node that only allows using the command at all; every sender below already holds it. */
    private static final String PARENT_NODE = "essence.essence";

    /** The opening sentence of the {@code internalError} message. */
    private static final String INTERNAL_ERROR_PROSE = "That command failed before it could start";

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
        EssenceConfiguration.flushPendingWrites();
        final File data = new File(new File(this.ess.getDataFolder(), "userdata"),
                dormant.getUniqueId() + ".yml");
        assertTrue(data.isFile(),
            "the dormant account has no userdata file, so a refused /essence cleanup would pass this case "
                + "with nothing to delete");

        this.assertRefused(staff, "essence.essence.cleanup", "cleanup", "30");

        EssenceConfiguration.flushPendingWrites();
        assertTrue(data.isFile(),
            "/essence cleanup deleted a dormant account's userdata for a sender holding only essence.essence: "
                + "the guard for essence.essence.cleanup must return before the deletion loop starts");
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

        assertTrue(this.drain(staff).contains(this.expected("fixedHomes")),
            "/essence homes fix did not run to completion for a sender holding essence.essence.homes.fix: the guard "
                + "must refuse only a sender without the node, so granting it has to reach the body");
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
    public void commandListStillRunsForAHolderOfTheParentNode() throws Exception {
        final PlayerMock staff = this.staff("commandListAllowed");

        this.asPermitted(staff, () -> this.dispatchFrom(staff, "cmd"));

        assertTrue(this.drain(staff).contains(this.expected("blockListEmpty")),
            "/essence cmd was refused for a sender holding only essence.essence: the tree's base node must keep "
                + "reaching the harmless sub-commands, or every helper's /essence grant breaks");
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
