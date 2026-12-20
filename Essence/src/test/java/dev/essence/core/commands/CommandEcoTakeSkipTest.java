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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.utils.NumberUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /eco take} tells the sender when the selector holds a player the floor protects.
 *
 * <p>The take path refuses a player whose balance would fall below {@code min-money} and answers the sender with
 * {@code minimumBalanceError}, whose only argument is the floor. With one name in the selector that is enough; with a
 * selector that matched several players, the same operator reads the same sentence once and cannot tell which of them
 * was left alone, while the rest of the selector was debited in the same run.</p>
 */
public class CommandEcoTakeSkipTest {

    private static final BigDecimal AMOUNT = new BigDecimal("100");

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

    /** One selector, two players, one take that the floor refuses: the refusal names the player it refused. */
    @Test
    public void aTakeSkippedForTheFloorNamesThePlayerItSkipped() throws Exception {
        final BigDecimal floor = ess.getSettings().getMinMoney();
        final PlayerMock rich = server.addPlayer("richTake");
        final PlayerMock poor = server.addPlayer("poorTake");
        final User richUser = ess.getUser(rich);
        final User poorUser = ess.getUser(poor);
        richUser.setMoney(new BigDecimal("5000"));
        poorUser.setMoney(floor.add(BigDecimal.TEN));
        drain(rich);
        drain(poor);
        drainConsole();

        final Commandeco command = new Commandeco();
        command.setEssence(ess);
        command.run(server, new CommandSource(ess, server.getConsoleSender()), "eco",
            new String[]{"take", "*", AMOUNT.toPlainString()});

        assertEquals(0, new BigDecimal("4900").compareTo(richUser.getMoney()),
            "the take never reached the player who could afford it, so this case proves nothing");
        assertEquals(0, floor.add(BigDecimal.TEN).compareTo(poorUser.getMoney()),
            "the player the floor should have protected was debited anyway, so the sentence is about nothing");
        final String told = console();
        final String floorText = NumberUtil.displayCurrency(floor, ess);
        assertTrue(told.contains("poorTake") && told.contains(floorText),
            "the operator reads '" + told.trim() + "': the selector named two players and poorTake was the one left "
                + "alone, because " + AMOUNT.toPlainString() + " would take their balance under the " + floorText
                + " floor - the sentence names neither the player it skipped nor which of the two it belongs to");
    }

    private static void drain(final PlayerMock player) {
        while (player.nextMessage() != null) {
            continue;
        }
    }

    /** Empties what the plugin announced at load, so the case reads only what its own command sent. */
    private static void drainConsole() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        while (target.nextMessage() != null) {
            continue;
        }
    }

    private static String console() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        final StringBuilder all = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            all.append(next).append(" | ");
            next = target.nextMessage();
        }
        return all.toString();
    }
}
