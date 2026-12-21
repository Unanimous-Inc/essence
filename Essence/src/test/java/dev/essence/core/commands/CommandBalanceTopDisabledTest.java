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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.economy.EconomyLayer;
import dev.essence.core.economy.EconomyLayers;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentModificationException;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /baltop} answers when the ranking cannot be produced: the economy off, or a file that refuses a
 * balance while the ranking is being built.
 *
 * <p>The ranking is built on a worker thread and that thread returns as soon as it sees {@code disable-eco}, before it
 * sends anything: the sender reads no line at all, which is what a command that never ran looks like. A server with the
 * economy off has nothing to rank, so the silence is close to the truth - the answer is saying why, on the calling
 * thread, before the ranking is scheduled.</p>
 *
 * <p>The other way the ranking produces nothing is worse, because nothing was asked to be quiet: an economy layer whose
 * figure disagrees with the store makes the ranking write that figure back, and a file that refuses the write threw out
 * of the calculation before the lock was released. Every later caller then awaited a future nobody completed, so
 * {@code /baltop} answered nothing at all until the server restarted.</p>
 */
public class CommandBalanceTopDisabledTest {

    private static ServerMock server;
    private static Essence ess;
    /** Ticks MockBukkit's scheduler threw out of while this case waited, quoted when the page never arrives. */
    private static int ticksThatThrew;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** With the economy off, the sender is told why there is no ranking. */
    @Test
    public void aBalanceTopWithTheEconomyOffSaysSo() throws Exception {
        final Settings settings = (Settings) ess.getSettings();
        final File configFile = settings.getConfigFile();
        assertTrue(configFile.exists(), "the file Settings reads disable-eco from does not exist: " + configFile);
        final String original = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
        try {
            settings.getConfig().setProperty("disable-eco", true);
            settings.getConfig().writeNow();
            settings.reloadConfig();
            assertTrue(ess.getSettings().isEcoDisabled(),
                "the fixture did not switch the economy off, so this case proves nothing");
            drainConsole();

            assertTrue(server.dispatchCommand(server.getConsoleSender(), "balancetop"),
                "/baltop did not dispatch to the plugin at all, so this case proves nothing");

            final List<String> told = console();
            assertFalse(told.isEmpty(),
                "the sender is told nothing at all after '/baltop' on a server with disable-eco set: no ranking can be "
                    + "shown and no line says why, which is what a command that never ran looks like - the config key "
                    + "and the log line are all the operator has to go on");
        } finally {
            EssenceConfiguration.flushPendingWrites();
            Files.write(configFile.toPath(), original.getBytes(StandardCharsets.UTF_8));
            EssenceConfiguration.flushPendingWrites();
            settings.reloadConfig();
        }
    }

    /**
     * A write the store refuses leaves the ranking answered, with the account it belongs to still listed.
     *
     * <p>The refused balance is reachable only through an economy layer: {@code updateMoneyCache} returns early unless
     * one is selected, so the fixture installs a layer whose figure for one account disagrees with the store, and puts a
     * directory where that account's file goes so the write cannot land.</p>
     */
    @Test
    public void aRefusedWriteStillAnswersTheRanking() throws Exception {
        final PlayerMock refusedPlayer = server.addPlayer("rankingRefused");
        final PlayerMock listedPlayer = server.addPlayer("rankingListed");
        final User refusedUser = ess.getUser(refusedPlayer);
        final User listedUser = ess.getUser(listedPlayer);
        refusedUser.setMoney(new BigDecimal("500"));
        listedUser.setMoney(new BigDecimal("700"));
        EssenceConfiguration.flushPendingWrites();

        final File refusedFile = new File(new File(ess.getDataFolder(), "userdata"),
                refusedUser.getConfigUUID() + ".yml");
        assertTrue(!refusedFile.exists() || refusedFile.delete(),
            "the file under test could not be removed: " + refusedFile);
        assertTrue(refusedFile.mkdirs(), "a directory could not be created where the file was: " + refusedFile);

        final RecordingLayer layer = new RecordingLayer();
        layer.set(refusedPlayer, new BigDecimal("900"));
        EconomyLayers.registerLayer(layer);
        EconomyLayers.onPluginEnable(ess);
        assertTrue(EconomyLayers.isLayerSelected(),
            "the fixture did not select an economy layer, so the balance the ranking writes back is never reached");
        final RecordingWarnings warnings = new RecordingWarnings();
        final Logger logger = Logger.getLogger(ess.getName());
        logger.addHandler(warnings);
        try {
            drainConsole();
            assertTrue(server.dispatchCommand(server.getConsoleSender(), "balancetop force"),
                "/baltop did not dispatch to the plugin at all, so this case proves nothing");

            final List<String> told = waitForThePage();
            assertFalse(told.isEmpty(),
                "the sender is told nothing at all after '/baltop force' when one account's file refused a balance: the "
                    + "refusal left the ranking's calculation before it released its lock, so the future every caller "
                    + "waits on is never completed and the command answers nothing at all until the server restarts"
                    + racedTicksNote());
            assertTrue(names(told, "rankingListed"),
                "the ranking answered without " + listedPlayer.getName() + " in it, so the page is not the ranking: "
                    + told);
            assertTrue(names(told, "rankingRefused"),
                "the ranking dropped " + refusedPlayer.getName() + " instead of listing the figure it already had, and a "
                    + "page that silently loses an account is the same defect one layer down: " + told);
            assertEquals(1, warnings.about(refusedPlayer.getName(), "written back from the economy layer").size(),
                "the refused write was carried out of the ranking without exactly one WARNING naming the account and the "
                    + "layer write that failed, so an operator has nothing to go on: every WARNING this case saw was "
                    + warnings.all());
        } finally {
            logger.removeHandler(warnings);
            EconomyLayers.onPluginDisable(ess);
            EssenceConfiguration.flushPendingWrites();
            refusedFile.delete();
        }
    }

    /**
     * Waits for the ranking's page, which is drawn on the worker thread and sent from the primary one.
     *
     * <p>A tick that MockBukkit's scheduler throws out of is retried rather than failing the case: the throw is not
     * the ranking's, it is the scheduler's own, and the page stays queued for the tick that follows. The count is kept
     * so a case that never sees its page can say how many ticks were spent that way.</p>
     *
     * @return the lines the sender read, which may be empty when nothing arrived inside the bound
     */
    private static List<String> waitForThePage() {
        final List<String> first = console();
        if (!first.isEmpty()) {
            return first;
        }
        ticksThatThrew = 0;
        // The ranking draws the page on a worker and schedules its send from that same worker. MockBukkit's scheduler
        // iterates a copy of its task map inside performOneTick (which is synchronized on the scheduler, so a worker's
        // runTask cannot join it) - but the throw below is still real, arriving as a bare
        // ConcurrentModificationException out of performTicks, in this thread, with nothing wrong in what the case
        // asserts (main 58c7122, run 50723196310: CommandBalanceTopDisabledTest.java:194). So wait for the workers to
        // go idle before the first tick, and retry a tick that throws instead of letting the scheduler's own throw
        // decide this case: the send is queued, and the next tick still runs it.
        for (int settleAttempt = 0; settleAttempt < 10; settleAttempt++) {
            try {
                TestTeardown.awaitSettled(server, "the ranking's worker to finish scheduling the page");
                break;
            } catch (final ConcurrentModificationException racedTick) {
                recordRacedTick(racedTick);
            }
        }
        for (int attempt = 0; attempt < 250; attempt++) {
            try {
                server.getScheduler().performTicks(1);
            } catch (final ConcurrentModificationException racedTick) {
                recordRacedTick(racedTick);
            }
            final List<String> told = console();
            if (!told.isEmpty()) {
                return told;
            }
            try {
                Thread.sleep(20L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return console();
    }

    /**
     * Records a tick the mock scheduler threw out of, and says so in the log, so the count is readable from a run
     * rather than only from a failure message.
     *
     * @param racedTick the throw the scheduler raised out of the tick
     */
    private static void recordRacedTick(final ConcurrentModificationException racedTick) {
        ticksThatThrew++;
        ess.getLogger().log(Level.WARNING, "a tick threw out of MockBukkit's own scheduler while this case waited for the"
                + " ranking's page (" + ticksThatThrew + " so far); the tick is retried, and the page's send stays queued",
                racedTick);
    }

    /** How the case would say a harness throw cost it time, appended to the message a missing page fails with. */
    private static String racedTicksNote() {
        return ticksThatThrew == 0 ? ""
                : " (" + ticksThatThrew + " tick(s) threw ConcurrentModificationException out of MockBukkit's scheduler"
                        + " while this case waited, so the page's arrival was not given the whole bound)";
    }

    /** Whether any line the sender read names this account. */
    private static boolean names(final List<String> lines, final String name) {
        for (final String line : lines) {
            if (line.contains(name)) {
                return true;
            }
        }
        return false;
    }

    /** An economy layer with one balance per account, so the ranking finds a figure the store does not hold. */
    private static final class RecordingLayer implements EconomyLayer {

        private final Map<UUID, BigDecimal> balances = new HashMap<>();

        @Override
        public String getName() {
            return "Essence";
        }

        @Override
        public String getBackendName() {
            return "test";
        }

        @Override
        public void enable(final Plugin plugin) {
        }

        @Override
        public boolean onServerLoad() {
            return true;
        }

        @Override
        public void disable() {
        }

        @Override
        public String getPluginName() {
            return "Essence";
        }

        @Override
        public String getPluginVersion() {
            return "1.0";
        }

        @Override
        public boolean hasAccount(final OfflinePlayer player) {
            return this.balances.containsKey(player.getUniqueId());
        }

        @Override
        public boolean createPlayerAccount(final OfflinePlayer player) {
            return false;
        }

        @Override
        public BigDecimal getBalance(final OfflinePlayer player) {
            final BigDecimal held = this.balances.get(player.getUniqueId());
            return held == null ? BigDecimal.ZERO : held;
        }

        @Override
        public boolean deposit(final OfflinePlayer player, final BigDecimal amount) {
            return false;
        }

        @Override
        public boolean withdraw(final OfflinePlayer player, final BigDecimal amount) {
            return false;
        }

        @Override
        public boolean set(final OfflinePlayer player, final BigDecimal amount) {
            this.balances.put(player.getUniqueId(), amount);
            return true;
        }
    }

    /** Collects the WARNING lines the plugin logs while a case runs. */
    private static final class RecordingWarnings extends Handler {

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

        private List<String> about(final String account, final String phrase) {
            final List<String> named = new ArrayList<>();
            for (final String line : this.lines) {
                if (line.contains(account) && line.contains(phrase)) {
                    named.add(line);
                }
            }
            return named;
        }

        private List<String> all() {
            return this.lines;
        }
    }

    /** Empties what the plugin announced at load, so the case reads only what its own command sent. */
    private static void drainConsole() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        while (target.nextMessage() != null) {
            continue;
        }
    }

    private static List<String> console() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        final List<String> messages = new ArrayList<>();
        String next = target.nextMessage();
        while (next != null) {
            messages.add(next);
            next = target.nextMessage();
        }
        return messages;
    }
}
