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
package dev.essence.core;

import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.commands.NoChargeException;
import dev.essence.legacy.api.MaxMoneyException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a player is told when the store refuses the write behind a balance change.
 *
 * <p>{@code takeMoney} tells the player the deduction landed after {@code setMoney} returns, and its own catch for a
 * balance the store refuses swallowed the refusal and fell through to that announcement: the player reads that money
 * was taken while the balance never moved. The refusal here is the max-money cap, which a negative amount reaches; no
 * command passes one - {@code Commandeco} refuses a leading minus - so the caller is an addon on the API.</p>
 */
public class TakeMoneyRefusalTest {

    private static ServerMock server;
    private static Essence ess;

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

    /** A deduction the store refused is not announced as taken, and the balance does not move. */
    @Test
    public void aTakeTheStoreRefusedIsNotReportedAsTaken() throws MaxMoneyException {
        final PlayerMock player = server.addPlayer("takeRefused");
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of takeRefused to land at " + userFile(user));
        user.cleanup();
        final BigDecimal capped = ess.getSettings().getMaxMoney();
        user.setMoney(capped);
        drain(player);

        user.takeMoney(BigDecimal.valueOf(-1.0D));

        assertEquals(0, capped.compareTo(user.getMoney()),
            "the balance moved for a call the store refused, so this case cannot prove what the player was told");
        final List<String> told = messages(player);
        assertFalse(told.toString().contains("has been taken from your account"),
            "the player is told '" + told.toString().trim() + "' although the balance never moved: the write was "
                + "refused for the max-money cap and the addon that called this now believes the deduction landed");
    }

    /**
     * A whisper the recipient's ignore refuses is billed to the sender anyway: the command gate charges after the
     * command returns and {@code Commandmsg} never asks what became of the message, so a whisper that reached nobody
     * costs the sender the command's price while the sender is told it was dropped.
     */
    @Test
    public void aWhisperDroppedByAnIgnoreIsNotCharged() throws Exception {
        final PlayerMock sender = server.addPlayer("chargeSender");
        final PlayerMock ignorer = server.addPlayer("chargeIgnorer");
        final User senderUser = ess.getUser(sender);
        final User ignorerUser = ess.getUser(ignorer);
        TestTeardown.awaitSettled(server, "the join flow's save of chargeSender to land at " + userFile(senderUser));
        ignorerUser.setIgnoredPlayer(senderUser, true);
        setCommandCost("msg", BigDecimal.TEN);
        senderUser.setMoney(BigDecimal.valueOf(100.0D));
        drain(sender);
        drain(ignorer);

        runMsg(senderUser, "chargeIgnorer");

        assertNull(ignorer.nextMessage(),
            "the whisper reached a player who ignores the sender, so this case cannot say what it cost");
        final List<String> told = messages(sender);
        assertTrue(told.toString().contains("That player is ignoring you"),
            "the sender is not told the whisper was dropped, so this case cannot say the price was the only lie: "
                + told.toString().trim());
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(senderUser.getMoney()),
            "the sender paid " + BigDecimal.valueOf(100.0D).subtract(senderUser.getMoney()) + " for a whisper nobody"
                + " received: the balance is " + senderUser.getMoney() + " after the recipient's ignore dropped it,"
                + " and the sender was told the whisper was not delivered");
    }

    /** Runs {@code /msg} through the charging overload every command is dispatched through, as a server would. */
    private static void runMsg(final User user, final String target) throws Exception {
        final IEssenceCommand cmd = (IEssenceCommand) Essence.class.getClassLoader()
            .loadClass("dev.essence.core.commands.Commandmsg").newInstance();
        cmd.setEssence(ess);
        try {
            cmd.run(server, user, "msg", null, new String[] {target, "hello", "there"});
        } catch (final NoChargeException declined) {
            // The command decided nothing was delivered, so it owed nothing; the balance assertion reads that.
        }
    }

    /**
     * Prices one command the way {@code command-costs} does at startup, and proves the price is the one the gate
     * will read - the shipped config leaves the section empty, so the cache is null until a server prices something.
     */
    @SuppressWarnings("unchecked")
    private static void setCommandCost(final String command, final BigDecimal cost) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(ess.getSettings());
        if (costs == null) {
            costs = new HashMap<>();
            field.set(ess.getSettings(), costs);
        }
        costs.put(command, cost);
        assertEquals(0, cost.compareTo(ess.getSettings().getCommandCost(command)),
            "the gate reads " + ess.getSettings().getCommandCost(command) + " for " + command
                + ", so this case cannot say what a dropped whisper cost");
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Empties what the fixture queued, so the case reads only what its own call sent. */
    private static void drain(final PlayerMock player) {
        while (player.nextMessage() != null) {
            continue;
        }
    }

    private static List<String> messages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            messages.add(next);
            next = player.nextMessage();
        }
        return messages;
    }
}
