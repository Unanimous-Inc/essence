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
import dev.essence.core.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins what {@code /eco give|take|set} makes of the amount argument: a typo is a usage error, a decimal still
 * applies, and the {@code max-money} clamp stays where it is.
 *
 * <p>{@link dev.essence.core.AmountArgumentTest} pins the same reading for {@code /sell} and
 * {@link dev.essence.core.PayCommandTest} for {@code /pay}. This class is the economy command's own copy: the
 * amount used to be read with {@code NumberUtil.parseStringToBDecimal}, so {@code 1.2.3} credited 1.2 and
 * dropped the rest of the argument.</p>
 *
 * <p>Every case is driven from the console, because {@code Essence.TESTING} denies every node a player holds;
 * the console sender is the same source an admin uses for {@code /eco}.</p>
 *
 * <p>The plugin is loaded once for the class, as in {@link CommandkitresetTest}, because a per-test MockBukkit
 * load costs more memory than the CI worker has.</p>
 */
public class CommandecoTest {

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
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        drainMessages(player);
        return user;
    }

    private static void eco(final String... args) throws Exception {
        final Commandeco command = new Commandeco();
        command.setEssence(ess);
        command.run(server, new CommandSource(ess, server.getConsoleSender()), "eco", args);
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
    }

    @Test
    public void aGiveOfAMalformedAmountIsRefusedWithoutMovingAnyBalance() throws Exception {
        final User receiver = newUser("steve1");
        final User bystander = newUser("alex1");
        receiver.setMoney(new BigDecimal("25"));
        bystander.setMoney(new BigDecimal("40"));

        assertThrows(NotEnoughArgumentsException.class, () -> eco("give", receiver.getName(), "1.2.3"),
                "NumberFormat.parse stops at the second dot and returns 1.2, which the command used to credit while "
                        + "dropping the rest of the argument; the strict parse refuses the whole argument instead");
        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("25")),
                "the receiver is not credited the 1.2 the lenient parse read out of the typo");
        assertEquals(0, bystander.getMoney().compareTo(new BigDecimal("40")), "no other balance moves either");
    }

    @Test
    public void aTakeOfAMalformedAmountIsRefused() throws Exception {
        final User target = newUser("steve2");
        target.setMoney(new BigDecimal("25"));

        assertThrows(NotEnoughArgumentsException.class, () -> eco("take", target.getName(), "1.2.3"),
                "the take branch reads its amount through the same parse, so the typo reaches the usage line");
        assertEquals(0, target.getMoney().compareTo(new BigDecimal("25")),
                "the target keeps all 25 rather than losing the 1.2 the prefix read");
    }

    @Test
    public void aSetOfAMalformedAmountIsRefused() throws Exception {
        final User target = newUser("steve3");
        target.setMoney(new BigDecimal("25"));

        assertThrows(NotEnoughArgumentsException.class, () -> eco("set", target.getName(), "1.2.3"),
                "the set branch would otherwise write the balance down to 1.2, which is a far bigger change than the "
                        + "typo suggests");
        assertEquals(0, target.getMoney().compareTo(new BigDecimal("25")), "the balance stays at 25");
    }

    @Test
    public void aDecimalAmountIsStillCredited() throws Exception {
        final User receiver = newUser("steve4");
        receiver.setMoney(new BigDecimal("10"));

        eco("give", receiver.getName(), "2.5");

        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("12.5")),
                "money is decimal in this economy, so the stricter parse has to keep accepting a single separator; "
                        + "refusing every dot would turn this red");
    }

    @Test
    public void aSetPastTheMaximumClampsToTheMaximum() throws Exception {
        final User target = newUser("steve5");
        final BigDecimal max = ess.getSettings().getMaxMoney();

        eco("set", target.getName(), max.add(BigDecimal.ONE).toPlainString());

        assertEquals(0, target.getMoney().compareTo(max),
                "Commandeco clamps the set to max-money before writing it, so an amount above the limit lands on it "
                        + "instead of raising MaxMoneyException out of the command");
    }
}
