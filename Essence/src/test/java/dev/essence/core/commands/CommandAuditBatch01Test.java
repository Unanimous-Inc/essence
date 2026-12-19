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
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.World;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the command surface of the first ten core commands in alphabetical order:
 * {@code afk}, {@code antioch}, {@code anvil}, {@code back}, {@code backup}, {@code balance},
 * {@code balancetop}, {@code ban}, {@code banip} and {@code beezooka}.
 *
 * <p>Four questions per command, and each case pins one of them:</p>
 *
 * <ul>
 *   <li><b>permission</b> — every command refuses a player without its node, and the refusal names the
 *       node the dispatcher checked, so the audit is driven through {@link Essence#onCommand} rather
 *       than against the command class. Tab completion that offers another player is gated on the same
 *       {@code .others} node the run path checks, and the console stays exempt, which is the design:
 *       a console sender is an operator when no permission plugin is installed.</li>
 *   <li><b>usage</b> — a wrong-argument shape answers with the usage lines {@code plugin.yml} declares,
 *       which is what a player reads when {@code verbose-command-usages} is off.</li>
 *   <li><b>refusal</b> — a bad player, world or amount is refused with a translation, never with a raw
 *       {@link NumberFormatException} or a silently accepted value.</li>
 *   <li><b>config</b> — none of these ten reads a world, amount or list out of the config, so there is
 *       nothing to validate here; {@code banip} and {@code balancetop} are the two that were wrong.</li>
 * </ul>
 *
 * <p>The plugin is loaded once for the class, as in {@link CommandWeatherTest}, because a per-test
 * MockBukkit load costs more memory than the CI worker has.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandAuditBatch01Test {

    /** The ten commands this batch covers, which is also the order the brief walks them in. */
    private static final List<String> BATCH = Arrays.asList(
            "afk", "antioch", "anvil", "back", "backup", "balance", "balancetop", "ban", "banip", "beezooka");

    /** The three of the ten that have no console form, so the console must be told so. */
    private static final List<String> PLAYER_ONLY = Arrays.asList("antioch", "anvil", "beezooka");

    private ServerMock server;
    private Essence ess;
    private World world;

    /**
     * {@code /balancetop} builds its ranking on a worker thread and then sends the page from wherever that work
     * finished. The page belongs on the primary thread, like every other reply.
     */
    @Test
    public void aBalancetopPageIsSentFromThePrimaryThread() throws Exception {
        final ReplyThreadRecorder recorder = new ReplyThreadRecorder();
        final PlayerMock player = this.server.addPlayer("baltopThreadSender");
        this.ess.getUser(player);
        final Commandbalancetop command = new Commandbalancetop();
        command.setEssence(this.ess);
        final Thread primary = Thread.currentThread();

        command.run(this.server, new ThreadRecordingSender(this.ess, player, recorder), "balancetop", new String[]{"1"});

        final long deadline = System.currentTimeMillis() + 5000L;
        while (recorder.events().isEmpty() && System.currentTimeMillis() < deadline) {
            this.server.getScheduler().performTicks(1L);
            Thread.sleep(20L);
        }
        final List<String> events = recorder.events();
        final List<Thread> threads = recorder.threads();
        assertFalse(events.isEmpty(), "the fixture never reached the page: /balancetop answers with its listing");
        for (int i = 0; i < events.size(); i++) {
            assertSame(primary, threads.get(i),
                "/balancetop sent " + events.get(i) + " on " + threads.get(i).getName() + " rather than the primary "
                    + "thread, where a reply to a connection belongs");
        }
    }

    /** One ordered record of what a command sent and which thread it sent it on. */
    private static final class ReplyThreadRecorder {
        private final List<String> events = new ArrayList<>();
        private final List<Thread> threads = new ArrayList<>();

        synchronized void record(final String event) {
            this.events.add(event);
            this.threads.add(Thread.currentThread());
        }

        synchronized List<String> events() {
            return new ArrayList<>(this.events);
        }

        synchronized List<Thread> threads() {
            return new ArrayList<>(this.threads);
        }
    }

    /** Records each reply it sends. */
    private static final class ThreadRecordingSender extends CommandSource {
        private final ReplyThreadRecorder recorder;

        ThreadRecordingSender(final Essence ess, final PlayerMock sender, final ReplyThreadRecorder recorder) {
            super(ess, sender);
            this.recorder = recorder;
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.recorder.record("page");
            super.sendTl(tlKey, args);
        }
    }

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("auditBatch01World");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void everyCommandInTheBatchRefusesAPlayerWithoutItsNode() throws Exception {
        for (final String name : BATCH) {
            final PlayerMock player = this.server.addPlayer("denied" + name);
            this.ess.getUser(player);
            this.drain(player);

            this.dispatch(player, name);

            final String said = this.drain(player);
            assertTrue(said.contains(this.expected("noPerm", "essence." + name)),
                    "/" + name + " did not refuse a sender holding no node, or refused without naming "
                            + "essence." + name + ", so an admin cannot tell what to grant. It said: " + said);
        }
    }

    @Test
    public void theConsoleIsNotRefusedByAPermissionGate() throws Exception {
        this.drainConsole();

        this.dispatch(this.server.getConsoleSender(), "backup");

        final String said = this.drainConsole();
        assertFalse(said.contains(this.expected("noPerm", "essence.backup")),
                "the console was refused /backup by a permission gate; a console sender is an operator and "
                        + "CommandSource#isAuthorized answers true for it on purpose. It read: " + said);
    }

    @Test
    public void everyCommandDeclaresAUsageLineInPluginYml() {
        final Map<String, Map<String, Object>> declared = this.ess.getDescription().getCommands();
        assertNotNull(declared, "plugin.yml declares no commands at all");

        for (final String name : BATCH) {
            final Map<String, Object> definition = declared.get(name);
            assertNotNull(definition, "plugin.yml no longer declares /" + name);
            final Object usage = definition.get("usage");
            assertNotNull(usage, "plugin.yml declares /" + name + " with no usage line, so the concise form "
                    + "of a wrong-argument answer has nothing to print");
            assertTrue(usage.toString().contains("/<command>"),
                    "the usage line for /" + name + " does not carry <command>: " + usage);
        }
    }

    @Test
    public void playerOnlyCommandsTellTheConsoleSo() throws Exception {
        for (final String name : PLAYER_ONLY) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("onlyPlayers", name)),
                    "/" + name + " did not answer the console with onlyPlayers, so the console's run of it "
                            + "either went nowhere or failed as an internal error. It read: " + said);
        }
    }

    @Test
    public void consoleWrongShapesAnswerWithTheUsageLines() throws Exception {
        for (final String name : Arrays.asList("afk", "back", "balance", "ban", "banip")) {
            this.drainConsole();

            this.dispatch(this.server.getConsoleSender(), name);

            final String said = this.drainConsole();
            assertTrue(said.contains(this.expected("commandHelpLine1", name)),
                    "/" + name + " with no arguments did not answer with the help header, so a wrong-argument "
                            + "shape prints nothing, a stack trace or the wrong command's usage. It read: " + said);
            assertFalse(said.contains(this.expected("internalError")),
                    "/" + name + " with no arguments arrived as an internal error: " + said);
        }
    }

    @Test
    public void afkOffersAnotherPlayerOnlyToAHolderOfTheOthersNode() {
        final PlayerMock other = this.server.addPlayer("afkTarget");
        this.ess.getUser(other);

        final PlayerMock sender = this.server.addPlayer("afkSender");
        final User user = this.ess.getUser(sender);

        assertFalse(this.completions(user, "afk").contains("afkTarget"),
                "/afk completed another player's name for a sender without essence.afk.others, which offers a "
                        + "target the run path refuses");

        final PermissionAttachment attachment = sender.addAttachment(this.ess, "essence.afk.others", true);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            assertTrue(this.completions(user, "afk").contains("afkTarget"),
                    "/afk did not complete another player's name for a holder of essence.afk.others, so the "
                            + "completion and the run path disagree about who may be targeted");
        } finally {
            Essence.TESTING = testing;
            attachment.remove();
        }
    }

    @Test
    public void backAndBalanceOfferAnotherPlayerOnlyToAHolderOfTheOthersNode() {
        final PlayerMock sender = this.server.addPlayer("othersSender");
        final User user = this.ess.getUser(sender);
        this.server.addPlayer("othersTarget");
        this.ess.getUser(this.server.getPlayer("othersTarget"));

        for (final String name : Arrays.asList("back", "balance")) {
            assertFalse(this.completions(user, name).contains("othersTarget"),
                    "/" + name + " completed another player's name for a sender without the .others node");
        }

        final PermissionAttachment back = sender.addAttachment(this.ess, "essence.back.others", true);
        final PermissionAttachment balance = sender.addAttachment(this.ess, "essence.balance.others", true);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            for (final String name : Arrays.asList("back", "balance")) {
                assertTrue(this.completions(user, name).contains("othersTarget"),
                        "/" + name + " did not complete another player's name for a holder of its .others node");
            }
        } finally {
            Essence.TESTING = testing;
            balance.remove();
            back.remove();
        }
    }

    @Test
    public void balancetopRefusesAPageThatIsNeitherANumberNorForce() throws Exception {
        final PlayerMock player = this.server.addPlayer("baltopTypo");
        final User user = this.ess.getUser(player);
        this.drain(player);

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("balancetop").run(this.server, user, "balancetop", new String[]{"tree"}),
                "/balancetop tree was accepted as if it were a page number, so a typo quietly shows page one "
                        + "and never tells the player what the argument should be");

        assertEquals("", thrown.getMessage(), "the usage header carries the argument shape, not the message");
    }

    @Test
    public void balancetopDoesNotReadForceAsAPageForASenderWithoutTheForceNode() {
        final PlayerMock player = this.server.addPlayer("baltopNoForce");
        final User user = this.ess.getUser(player);

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.command("balancetop").run(this.server, user, "balancetop", new String[]{"force"}),
                "/balancetop force was accepted from a sender without essence.balancetop.force instead of "
                        + "answering with the usage line: the force argument is a refresh, and the node that "
                        + "permits it is what decides whether the word is an argument at all");
        assertEquals("", thrown.getMessage());
    }

    @Test
    public void banipRefusesAnArgumentThatIsNeitherAnAddressNorAPlayer() {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command("banip").run(this.server, console, "banip", new String[]{"tree"}),
                "/banip tree banned the literal string \"tree\" as an IP address, which can never match a "
                        + "player, so the command reported success for a ban that does nothing");

        assertEquals(this.expected("invalidIpAddress", "tree"), plain(thrown.getMessage()));
        assertFalse(this.server.getBanList(org.bukkit.BanList.Type.IP).isBanned("tree"),
                "a rejected address must not be added to the IP ban list");
    }

    @Test
    public void banipBansAnAddressThatIsOne() throws Exception {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        this.command("banip").run(this.server, console, "banip", new String[]{"203.0.113.7", "griefing"});

        assertTrue(this.server.getBanList(org.bukkit.BanList.Type.IP).isBanned("203.0.113.7"),
                "/banip did not add a well-formed address to the IP ban list");
    }

    /**
     * Dispatches a bare command from a sender, the way the server would.
     *
     * @param sender the sender to dispatch as
     * @param name the command name, also the label
     */
    private void dispatch(final org.bukkit.command.CommandSender sender, final String name) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name + ", so these cases cannot dispatch it");
        this.ess.onCommand(sender, command, name, new String[0]);
    }

    /** The tab completions a player receives for the first argument of a command. */
    private List<String> completions(final User user, final String name) {
        final PluginCommand command = this.server.getPluginCommand(name);
        assertNotNull(command, "plugin.yml no longer declares /" + name);
        return this.command(name).tabComplete(this.server, user, name, command, new String[]{""});
    }

    /** A command instance wired to the loaded plugin, without going through the dispatcher. */
    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /**
     * The text without its colour codes. A refusal arrives wrapped by whichever key carried it
     * ({@code errorWithMessage} prefixes "Error:"), so the codes land in different places for the same
     * sentence and a comparison of the raw strings compares formatting, not wording.
     */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return plain(builder.toString());
    }

    private String drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = console.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = console.nextMessage();
        }
        return plain(builder.toString());
    }
}
