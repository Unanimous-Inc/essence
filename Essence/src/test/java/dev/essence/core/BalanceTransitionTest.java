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

import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the two bounds a balance is written against in {@link UserData#setMoney(BigDecimal, boolean)}:
 * a write above {@code max-money} throws, a write below {@code min-money} is clamped, and a write of
 * the same value is still a write.
 *
 * <p>The default config makes both bounds real numbers of different signs ({@code max-money} is
 * 10,000,000,000,000 and {@code min-money} is -10,000); the plugin reads them at load, so the assertions
 * use {@code ess.getSettings()} rather than repeating the constants.</p>
 *
 * <p>{@link UserTest} pins that a set, a take and a give compose arithmetically. This class pins what
 * happens at the edges, where the arithmetic would otherwise carry a balance out of range, and what the
 * caller is told about it.</p>
 *
 * <p>The plugin is loaded once for the class, as in {@link dev.essence.core.commands.CommandWeatherTest},
 * because a per-test MockBukkit load costs more memory than the CI worker has.</p>
 */
public class BalanceTransitionTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void restorePermissionOverride() {
        Essence.TESTING = true;
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static User newUser(final String name) {
        return ess.getUser(server.addPlayer(name));
    }

    /** Records the new balance of every balance event, in order. */
    public static class BalanceRecorder implements Listener {
        private final List<BigDecimal> seen = new ArrayList<>();

        @EventHandler(priority = EventPriority.MONITOR)
        public void onBalanceUpdate(final UserBalanceUpdateEvent event) {
            seen.add(event.getNewBalance());
        }
    }

    private static BalanceRecorder recordBalances() {
        final BalanceRecorder recorder = new BalanceRecorder();
        server.getPluginManager().registerEvents(recorder, ess);
        return recorder;
    }

    @Test
    public void givingPastTheMaximumThrowsAndKeepsTheBalance() throws Exception {
        final User user = newUser("rich");
        final BigDecimal max = ess.getSettings().getMaxMoney();
        user.setMoney(max);

        assertThrows(MaxMoneyException.class, () -> user.giveMoney(BigDecimal.ONE),
                "UserData.setMoney throws on the write when it is above max-money rather than clamping it, and "
                        + "giveMoney has to carry that out to its caller; dropping the 'throwError' branch turns this red");
        assertEquals(0, user.getMoney().compareTo(max),
                "the refused write happens before the money field is assigned, so the balance stays at the maximum");
    }

    @Test
    public void takingBelowTheMinimumClampsToTheMinimum() throws Exception {
        final User user = newUser("debtor2");
        final BigDecimal min = ess.getSettings().getMinMoney();
        user.setMoney(min.add(new BigDecimal("10")));

        user.takeMoney(new BigDecimal("50"));

        assertEquals(0, user.getMoney().compareTo(min),
                "fifty taken from ten over the floor lands on the floor, not below it: UserData.setMoney clamps with "
                        + "'if (money.compareTo(minMoney) < 0) money = minMoney', and removing that clamp turns this red");
    }

    @Test
    public void settingBelowTheMinimumClampsWithoutThrowing() throws Exception {
        final User user = newUser("debtor3");
        final BigDecimal min = ess.getSettings().getMinMoney();
        final BigDecimal max = ess.getSettings().getMaxMoney();

        assertThrows(MaxMoneyException.class, () -> user.setMoney(max.add(BigDecimal.ONE)),
                "only the maximum has an error path: a write above it throws instead of being clamped");
        user.setMoney(new BigDecimal("-20000"));

        assertEquals(0, user.getMoney().compareTo(min),
                "a write below min-money is clamped to it silently, so '-20000' on the default config is -10000 and not "
                        + "an exception; a clamp added to the max branch in place of the throw turns the first assertion red");
    }

    @Test
    public void zeroValueTransfersAreNotTransitions() throws Exception {
        final User user = newUser("idle");
        final BalanceRecorder recorder = recordBalances();

        user.giveMoney(BigDecimal.ZERO);
        user.takeMoney(BigDecimal.ZERO);

        assertTrue(recorder.seen.isEmpty(),
                "giveMoney and takeMoney return before touching the balance when the value is zero, so neither reaches "
                        + "User.setMoney or fires a balance event; deleting the 'value.signum() == 0' early return turns this red");
        assertEquals(0, user.getMoney().compareTo(ess.getSettings().getStartingBalance()),
                "the balance is where it started");
    }

    @Test
    public void writingTheSameBalanceTwiceFiresTheEventForEachWrite() throws Exception {
        final User user = newUser("writer");
        final BalanceRecorder recorder = recordBalances();

        user.setMoney(new BigDecimal("50"));
        user.setMoney(new BigDecimal("50"));

        assertEquals(2, recorder.seen.size(),
                "User.setMoney fires UserBalanceUpdateEvent on every call, without the equality guard updateMoneyCache "
                        + "applies before it writes, so a repeated write is a second balance transition");
        assertEquals(0, recorder.seen.get(1).compareTo(new BigDecimal("50")),
                "the second event reports the balance it was given, not a delta");
        assertEquals(0, user.getMoney().compareTo(new BigDecimal("50")),
                "the balance ends at the value that was written");
    }

    @Test
    public void canAffordHoldsTheBalanceAtZeroUntilTheLoanNodeIsHeld() throws Exception {
        final PlayerMock player = server.addPlayer("borrower");
        final User user = ess.getUser(player);
        user.setMoney(new BigDecimal("5"));

        assertFalse(user.canAfford(new BigDecimal("10")),
                "without essence.eco.loan canAfford requires a non-negative remainder, even though min-money is negative; "
                        + "dropping the permcheck branch turns this red");
        assertTrue(user.canAfford(new BigDecimal("5")),
                "the exact balance is affordable");
        assertTrue(user.canAfford(BigDecimal.ZERO),
                "a zero cost is affordable without consulting the balance");

        Essence.TESTING = false;
        player.addAttachment(ess, "essence.eco.loan", true);
        assertTrue(user.canAfford(new BigDecimal("10")),
                "with the loan node the floor becomes min-money, so a balance of five can cover ten");
        assertEquals(0, user.getMoney().compareTo(new BigDecimal("5")),
                "canAfford answers the question and never moves the balance itself");
    }
}
