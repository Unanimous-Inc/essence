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
import dev.essence.legacy.api.MaxMoneyException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * A payment is two writes: the payer's balance is debited and then the receiver's is credited. When the receiver sits
 * at {@code max-money} that credit throws {@link MaxMoneyException} after the payer's debit has already been written, so
 * the payer must be put back inside {@code payUser} — the same shape {@code /sell} had between removing the item and
 * crediting the worth. The command path must also stay correct while that compensation moves, because a second refund
 * at the call site would credit the payer twice.
 */
public class CommandPayMaxMoneyTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("payCapWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static PlayerMock newPlayer(final String name, final BigDecimal money) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        user.setMoney(money);
        return player;
    }

    @Test
    public void aPayUserRefusedByTheReceiversCapPutsThePayerBack() throws Exception {
        final PlayerMock sender = newPlayer("payCapApi", new BigDecimal("500"));
        final PlayerMock receiver = newPlayer("payCapApiRecv", ess.getSettings().getMaxMoney());
        final User senderUser = ess.getUser(sender);
        final User receiverUser = ess.getUser(receiver);

        try {
            senderUser.payUser(receiverUser, new BigDecimal("100"));
            fail("paying a capped receiver must be refused with MaxMoneyException");
        } catch (final MaxMoneyException expected) {
            // the receiver's cap is the refusal this case is about
        }

        assertEquals(0, senderUser.getMoney().compareTo(new BigDecimal("500")),
                "a payment refused by the receiver's money cap left the payer debited: the payer's debit is written "
                        + "before the receiver's credit throws, and payUser does not put it back");
        assertEquals(0, receiverUser.getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "the capped receiver is credited nothing");
    }

    @Test
    public void thePayCommandToACappedReceiverDoesNotDoubleCreditThePayer() throws Exception {
        final PlayerMock sender = newPlayer("payCapCmd", new BigDecimal("500"));
        final PlayerMock receiver = newPlayer("payCapCmdRecv", ess.getSettings().getMaxMoney());
        final Commandpay command = new Commandpay();
        command.setEssence(ess);
        try {
            command.run(server, ess.getUser(sender), "pay", new String[]{"payCapCmdRecv", "100"});
        } catch (final Exception ignored) {
            // the balances are what this case reads
        }

        assertEquals(0, ess.getUser(sender).getMoney().compareTo(new BigDecimal("500")),
                "the /pay to a capped receiver must leave the payer's balance exactly as it was, not refund the "
                        + "already-restored debit a second time");
        assertEquals(0, ess.getUser(receiver).getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "the capped receiver is credited nothing");
    }

    /**
     * The cap is answered per name on the command path: {@code /eco give} over a selector skips the accounts that cannot
     * take the amount, names each skip, and pays the rest — including an account the selector reaches after a skip.
     *
     * <p>The selector walks the server's own online order, so this case reads that order and chooses which of its
     * players stands at the cap from it: the last of them is the one that has to be paid after a skip, and the rest are
     * the skips. Nothing here depends on the order the players joined in.</p>
     */
    @Test
    public void anEcoGiveAtTheCapAnswersForEveryNameInTheSelector() throws Exception {
        final List<PlayerMock> mine = new ArrayList<>();
        mine.add(newPlayer("ecoCapOne", new BigDecimal("500")));
        mine.add(newPlayer("ecoCapTwo", new BigDecimal("500")));
        mine.add(newPlayer("ecoCapThree", new BigDecimal("500")));
        mine.add(newPlayer("ecoCapFour", new BigDecimal("500")));

        final List<User> walked = new ArrayList<>();
        for (final User online : ess.getOnlineUsers()) {
            if (isOneOf(mine, online.getName())) {
                walked.add(online);
            }
        }
        assertEquals(4, walked.size(),
            "the selector does not see all four accounts this case made, so nothing below is about a selection: " + mine);
        final User paidLast = walked.get(walked.size() - 1);
        for (final User skipped : walked) {
            if (!skipped.getName().equals(paidLast.getName())) {
                skipped.setMoney(ess.getSettings().getMaxMoney());
            }
        }
        drainConsole();

        assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco give * 100"),
            "/eco give did not dispatch to the plugin at all, so this case proves nothing");

        final List<String> told = console();
        for (final User skipped : walked) {
            if (skipped.getName().equals(paidLast.getName())) {
                continue;
            }
            assertTrue(names(told, skipped.getName()),
                "the sender is told nothing that names " + skipped.getName() + " after '/eco give * 100' with three of "
                    + "the four accounts already at the maximum balance, and read " + told + ": the refusal ended the "
                    + "run instead of skipping that name, so the operator cannot tell which accounts were skipped");
            assertEquals(0, skipped.getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "an account at the maximum balance moved when its credit was refused: " + skipped.getName());
        }
        assertEquals(0, paidLast.getMoney().compareTo(new BigDecimal("600")),
            "the account the selector reached after a skip has " + paidLast.getMoney() + " rather than 600: one refusal "
                + "ended the run, so the names behind it were never offered the amount at all, and read " + told);
    }

    /** Whether one of these players is the account with this name. */
    private static boolean isOneOf(final List<PlayerMock> players, final String name) {
        for (final PlayerMock player : players) {
            if (player.getName().equals(name)) {
                return true;
            }
        }
        return false;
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

    /** The file this account's balance is written to. */
    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Stands a directory where the player's data file goes, so every write to it is refused. */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    /** Removes that directory so the next case reads a server without it. */
    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
            "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
    }

    /** Reads everything a player was sent since the last read. */
    private static String drainOf(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(org.bukkit.ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /** Empties what the plugin announced before the case, so only the command's own lines are read. */
    private static void drainConsole() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        while (target.nextMessage() != null) {
            continue;
        }
    }

    /** The lines the sender read, in the order they arrived. */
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

    /**
     * A give the store refuses must leave the economy layer untouched.
     *
     * <p>The layer is the figure {@code /bal} and every Vault plugin read, and it is written from the same method as the
     * store. With the layer first, an over-cap give moved the external balance and then threw the store's own cap
     * refusal: the cap was enforced in the file and nowhere else, and the sentence the operator read denied money the
     * layer had taken.</p>
     */
    @Test
    public void aGiveTheStoreRefusesLeavesTheEconomyLayerUntouched() throws Exception {
        final BigDecimal cap = ess.getSettings().getMaxMoney();
        final BigDecimal layerStarts = cap.subtract(new BigDecimal("50"));
        final PlayerMock capped = newPlayer("layerCapPlayer", cap);

        final RecordingLayer layer = new RecordingLayer();
        try (SelectedLayer selected = new SelectedLayer(layer)) {
            layer.set(capped, layerStarts);
            assertEquals(0, ess.getUser(capped).getMoney().compareTo(layerStarts),
                "the account reads " + ess.getUser(capped).getMoney() + " rather than the " + layerStarts + " its "
                    + "economy layer holds, so the layer is not the figure a balance change reads and this case is not "
                    + "about it");

            drainConsole();
            assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco give layerCapPlayer 100"),
                "/eco give did not dispatch to the plugin at all, so this case proves nothing");

            final BigDecimal moved = layer.getBalance(capped);
            assertEquals(0, moved.compareTo(layerStarts),
                "the economy layer holds " + moved + " rather than the " + layerStarts + " it held before '/eco give "
                    + "layerCapPlayer 100' was refused at the maximum of " + cap + ": the layer was written before the "
                    + "store could refuse, so the balance every Vault plugin and /bal read went past the cap while the "
                    + "file kept the old figure");
        }
    }

    /**
     * A balance the layer refuses must leave the store where it was and refuse the caller: the store is written
     * first so a store refusal never reaches the layer, but the layer's own "no" used to be only a warning while the
     * store kept the new figure and the caller read success. Both places therefore held different balances and the
     * caller believed the change landed.
     */
    @Test
    public void aSpendTheEconomyLayerRefusesLeavesTheStoreUnchangedAndRefusesTheCaller() throws Exception {
        final PlayerMock player = newPlayer("layerRefusePlayer", new BigDecimal("100"));
        final User user = ess.getUser(player);
        final RecordingLayer layer = new RecordingLayer();
        layer.seed(player, new BigDecimal("100"));
        layer.refuseSet();
        boolean refused = false;
        try (SelectedLayer selected = new SelectedLayer(layer)) {
            assertEquals(0, user.getMoney().compareTo(new BigDecimal("100")),
                "the account reads " + user.getMoney() + " rather than the 100 its layer holds, so this case is not "
                    + "about the layer");
            try {
                user.setMoney(new BigDecimal("40"));
            } catch (final IllegalStateException expected) {
                refused = true;
            }
            assertEquals(0, layer.getBalance(player).compareTo(new BigDecimal("100")),
                "the refusing layer moved to " + layer.getBalance(player) + " although its own set refused the write");
        }

        assertTrue(refused,
            "the economy layer refused to store 40 and setMoney returned normally: the caller believes 40 was written"
                + " while the layer still held 100, so the two stores disagree and nothing was said about it");
        assertEquals(0, user.getMoney().compareTo(new BigDecimal("100")),
            "with the layer deselected the store reads " + user.getMoney() + " rather than 100: the store kept the 40"
                + " the layer refused, so /bal and the file hold different balances");
    }

    /**
     * The last resort when the layer refuses a write and the store cannot be put back: the refusal and the WARNING
     * both have to say which figures were involved, because the two places now disagree and whoever reads the
     * console or catches the exception is the only one who can reconcile them.
     *
     * <p>The cap is lowered to 50 for the case, so the store accepts 40 and cannot restore 100: the rollback is the
     * write that refuses, which is the branch this case is about.</p>
     */
    @Test
    public void aLayerRefusalWhoseRollbackTheStoreRefusesNamesBothFigures() throws Exception {
        final PlayerMock player = newPlayer("layerRollbackPlayer", new BigDecimal("100"));
        final User user = ess.getUser(player);
        final RecordingLayer layer = new RecordingLayer();
        layer.seed(player, new BigDecimal("100"));
        layer.refuseSet();

        final List<LogRecord> records = new ArrayList<>();
        final Logger logger = Logger.getLogger(ess.getName());
        final Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        final Field capField = Settings.class.getDeclaredField("maxMoney");
        capField.setAccessible(true);
        final BigDecimal originalCap = (BigDecimal) capField.get(ess.getSettings());
        IllegalStateException refused = null;
        logger.addHandler(capture);
        capField.set(ess.getSettings(), new BigDecimal("50"));
        try (SelectedLayer selected = new SelectedLayer(layer)) {
            try {
                user.setMoney(new BigDecimal("40"));
            } catch (final IllegalStateException expected) {
                refused = expected;
            }
        } finally {
            capField.set(ess.getSettings(), originalCap);
            logger.removeHandler(capture);
        }

        assertTrue(refused != null,
            "the layer refused 40 and the store then refused the rollback to 100, yet setMoney returned normally:"
                + " the caller is told a write succeeded that neither place holds");
        final String sentence = String.valueOf(refused.getMessage());
        assertTrue(sentence.contains("40") && sentence.contains("100"),
            "the refusal reads [" + sentence + "], which does not name both the 40 that was refused and the 100 the"
                + " store could not be put back to");

        String warned = null;
        for (final LogRecord record : records) {
            if (Level.WARNING.equals(record.getLevel())
                    && String.valueOf(record.getMessage()).contains(player.getName())) {
                warned = String.valueOf(record.getMessage());
            }
        }
        assertTrue(warned != null,
            "the rollback was refused and no WARNING naming " + player.getName() + " reached the log: the two places"
                + " hold different figures and the console says nothing about it");
        assertTrue(warned.contains("40") && warned.contains("100"),
            "the WARNING reads [" + warned + "], which does not carry both the 40 that was written and the 100 the"
                + " store could not be put back to");
        assertEquals(sentence, warned,
            "the WARNING and the refusal are two separate sentences that can drift: the WARNING reads [" + warned
                + "] and the refusal reads [" + sentence + "]");
    }

    /**
     * A payment that leaves the payer's balance, cannot be credited and cannot be given back: the receiver's layer
     * refuses the credit and then refuses the payer's reversal. The payer reads that the money is lost, with the
     * amount and the receiver they named, and the receiver's balance never moves.
     */
    @Test
    public void aPaymentThatCannotBeCreditedOrReversedTellsThePayerTheMoneyIsLost() throws Exception {
        final PlayerMock payer = newPlayer("payLostPayer", new BigDecimal("100"));
        final PlayerMock receiver = newPlayer("payLostReceiver", new BigDecimal("100"));
        final User payerUser = ess.getUser(payer);
        final User receiverUser = ess.getUser(receiver);
        final RecordingLayer layer = new RecordingLayer();
        layer.seed(payer, new BigDecimal("100"));
        layer.seed(receiver, new BigDecimal("100"));
        layer.acceptOnly(1);
        try (SelectedLayer selected = new SelectedLayer(layer)) {
            drainOf(payer);
            drainOf(receiver);
            final Commandpay command = new Commandpay();
            command.setEssence(ess);
            command.run(server, payerUser, "pay", new String[]{"payLostReceiver", "40"});

            assertEquals(0, layer.getBalance(payer).compareTo(new BigDecimal("60")),
                "the payer's layer holds " + layer.getBalance(payer) + " instead of the 60 its debit left: the"
                    + " payment did not reach the state this case is about");
            assertEquals(0, layer.getBalance(receiver).compareTo(new BigDecimal("100")),
                "the receiver's layer holds " + layer.getBalance(receiver) + " rather than 100 although its credit"
                    + " was refused: the refused credit was written to the layer anyway");
        }

        assertEquals(0, receiverUser.getMoney().compareTo(new BigDecimal("100")),
            "the receiver's store reads " + receiverUser.getMoney() + " rather than 100 although its credit was"
                + " refused");
        final String said = drainOf(payer);
        assertTrue(said.contains("payLostReceiver") && said.contains("40"),
            "the payer was told [" + said.trim() + "], which does not name both the receiver and the 40 that left"
                + " their balance");
        assertTrue(said.contains("never arrived") && said.contains("could not be given back"),
            "the payer was told [" + said.trim() + "], which does not say the money left the balance, never arrived"
                + " and could not be given back, so the payer reads it as a payment that may still settle");
    }

    /**
     * {@code /eco set} refused by the player's own file leaves the Vault-backed balance alone: the store is written
     * first, so a store refusal never reaches the layer.
     */
    @Test
    public void anEcoSetTheStoreRefusesLeavesTheEconomyLayerUntouched() throws Exception {
        assertEcoRefusalLeavesLayerUntouched("layerSetRefused", new String[]{"eco", "set", "layerSetRefused", "250"});
    }

    /**
     * {@code /eco reset} refused by the player's own file leaves the Vault-backed balance alone, the same way a set
     * does.
     */
    @Test
    public void anEcoResetTheStoreRefusesLeavesTheEconomyLayerUntouched() throws Exception {
        assertEcoRefusalLeavesLayerUntouched("layerResetRefused", new String[]{"eco", "reset", "layerResetRefused"});
    }

    /**
     * Runs one {@code /eco} command against an account whose user file refuses every write and reads the layer
     * afterwards.
     *
     * @param name the account to run it against
     * @param command the command, as the pieces the dispatcher would receive
     */
    private void assertEcoRefusalLeavesLayerUntouched(final String name, final String[] command) throws Exception {
        final PlayerMock player = newPlayer(name, new BigDecimal("100"));
        final User user = ess.getUser(player);
        final RecordingLayer layer = new RecordingLayer();
        layer.seed(player, new BigDecimal("100"));
        final File file = userFile(user);
        EssenceConfiguration.flushPendingWrites();
        try {
            try (SelectedLayer selected = new SelectedLayer(layer)) {
                assertEquals(0, user.getMoney().compareTo(new BigDecimal("100")),
                    "the account reads " + user.getMoney() + " rather than the 100 its layer holds, so this case is "
                        + "not about the layer");
                replaceWithDirectory(file);
                drainConsole();
                assertTrue(server.dispatchCommand(server.getConsoleSender(), String.join(" ", command)),
                    "/" + String.join(" ", command) + " did not dispatch to the plugin at all, so this case proves "
                        + "nothing");
                final BigDecimal moved = layer.getBalance(player);
                assertEquals(0, moved.compareTo(new BigDecimal("100")),
                    "the economy layer holds " + moved + " rather than the 100 it held before '/"
                        + String.join(" ", command) + "' was refused by the player's own file: the layer was written "
                        + "ahead of a store that refused, so the balance every Vault plugin and /bal read moved while "
                        + "the file kept the old figure");
                assertTrue(names(console(), name),
                    "the sender is told nothing that names " + name + " when the store refuses the write");
            }
        } finally {
            restoreFile(file);
        }
    }

    /**
     * Selects this case's own economy layer, and puts the selection back to nothing however the case ends.
     *
     * <p>The selection is static, and the public door removes one registration of a name per call, so a list a earlier
     * class left a duplicate in answers a layer that case kept: a selection that outlives its case changes the economy
     * of every class that runs after it, which is how a case can pass while being about nothing at all.</p>
     */
    private static final class SelectedLayer implements AutoCloseable {

        private SelectedLayer(final EconomyLayer layer) {
            clearTheSelection();
            EconomyLayers.registerLayer(layer);
            EconomyLayers.onPluginEnable(ess);
            assertSame(layer, EconomyLayers.getSelectedLayer(),
                "the fixture's own layer is not the selected one, so nothing in this case is about the layer it wrote: "
                    + "the selected layer is " + EconomyLayers.getSelectedLayer());
        }

        @Override
        public void close() {
            clearTheSelection();
        }

        private static void clearTheSelection() {
            for (int attempt = 0; attempt < 4 && EconomyLayers.getSelectedLayer() != null; attempt++) {
                EconomyLayers.onPluginDisable(ess);
            }
            if (EconomyLayers.getSelectedLayer() == null) {
                return;
            }
            try {
                final Field selected = EconomyLayers.class.getDeclaredField("selectedLayer");
                selected.setAccessible(true);
                selected.set(null, null);
            } catch (final ReflectiveOperationException ex) {
                throw new IllegalStateException("the selected economy layer could not be cleared, so the next class "
                    + "would run on this case's layer", ex);
            }
        }
    }

    /** An economy layer with one balance per account, so the store's own refusal can be observed from outside it. */
    private static final class RecordingLayer implements EconomyLayer {

        private final Map<UUID, BigDecimal> balances = new HashMap<>();
        private boolean refuseSet;
        private int setsAllowed = Integer.MAX_VALUE;
        private int setsAccepted;

        /** Accepts this many sets from here on and refuses every one after them. */
        private void acceptOnly(final int sets) {
            this.setsAllowed = sets;
            this.setsAccepted = 0;
        }

        /**
         * Gives the layer a starting balance without going through {@code set}, so a layer that refuses every write
         * can still hold a figure the store must be put back to.
         */
        private void seed(final OfflinePlayer player, final BigDecimal amount) {
            this.balances.put(player.getUniqueId(), amount);
        }

        /** Makes every {@code set} answer false from here on. */
        private void refuseSet() {
            this.refuseSet = true;
        }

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
            if (this.refuseSet || this.setsAccepted >= this.setsAllowed) {
                return false;
            }
            this.setsAccepted++;
            this.balances.put(player.getUniqueId(), amount);
            return true;
        }
    }
}
