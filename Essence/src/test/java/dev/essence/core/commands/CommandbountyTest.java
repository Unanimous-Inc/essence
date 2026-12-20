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

import dev.essence.core.Bounties;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins what {@code /bounty <player> <amount>} makes of the amount argument, which is money leaving the sender's
 * balance and entering a pool the plugin holds: a typo must be refused rather than read as its prefix, and a
 * well-formed decimal or integer must post exactly the amount typed.
 *
 * <p>{@code Commandbounty#parseAmount} used to call {@code NumberUtil.parseStringToBDecimal}, the lenient form, so
 * {@code /bounty alex 1.2.3} took {@code 1.2} and dropped the rest of the argument — a bounty on an amount the sender
 * never typed. It now calls {@code parseStringToBDecimalStrict}, the same helper {@code /pay} and {@code /eco} use,
 * and reports a refused parse the way they do: a {@link NotEnoughArgumentsException}, which the dispatcher renders as
 * the command's description and usage line rather than an error message about positivity.
 *
 * <p>Every assertion names the production line whose revert turns it red.
 */
public class CommandbountyTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        drainMessages(player);
        return user;
    }

    private static void bounty(final User sender, final String... args) throws Exception {
        final Commandbounty command = new Commandbounty();
        command.setEssence(ess);
        command.run(server, sender, "bounty", args);
    }

    private static BigDecimal poolFor(final String target) {
        for (final Bounties.Entry entry : ess.getBounties().top()) {
            if (entry.getTarget().equalsIgnoreCase(target)) {
                return entry.getTotal();
            }
        }
        return null;
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
    }

    @Test
    public void aTrailingThirdComponentIsRefusedRatherThanTruncated() throws Exception {
        final User sender = newUser("steve1");
        final User target = newUser("alex1");
        sender.setMoney(new BigDecimal("100"));

        assertThrows(NotEnoughArgumentsException.class, () -> bounty(sender, target.getName(), "1.2.3"),
                "Commandbounty#parseAmount calls NumberUtil.parseStringToBDecimalStrict, which refuses a parse that"
                        + " stops before the end of the argument; reverting that call to parseStringToBDecimal lets"
                        + " NumberFormat read '1.2' and drop '.3', so nothing is thrown and this assertion goes red");

        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")),
                "the amount is parsed before user.setMoney, so a refused typo never debits the sender; moving the"
                        + " parse below the debit turns this red");
        assertNull(poolFor(target.getName()),
                "Bounties#add runs after the parse, so a refused amount creates no pool; a rewrite that posts the"
                        + " amount first and validates later turns this red");
    }

    /**
     * A post whose write the disk refuses must not take the sender's money. Before this, the snapshot was served
     * and the write was handed to a queue that only logs, so the sender was debited, told the bounty was placed, and
     * {@code bounties.yml} held nothing to pay a killer from after the next start.
     *
     * <p>The refusal is the disk's, not a stub: the plugin's data folder is made read-only for the post and put back
     * afterwards.</p>
     */
    @Test
    public void aPostWhoseFileWriteIsRefusedTakesNoMoneyAndPostsNoPool() throws Exception {
        final User sender = newUser("steveWrite");
        final User target = newUser("alexWrite");
        sender.setMoney(new BigDecimal("100"));

        final File folder = ess.getDataFolder();
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(folder.toPath());
        try {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            assertThrows(TranslatableException.class, () -> bounty(sender, target.getName(), "10"),
                    "a post whose bounties.yml could not be written answered as though the bounty had been placed");
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), original);
        }

        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")),
                "a post the disk refused took the sender's 10 anyway, with no pool written to pay it back from");
        assertNull(poolFor(target.getName()),
                "a post the disk refused left a pool the store serves even though bounties.yml does not hold it");
    }

    @Test
    public void aSingleDecimalPostsExactlyTheAmountTyped() throws Exception {
        final User sender = newUser("steve2");
        final User target = newUser("alex2");
        sender.setMoney(new BigDecimal("100"));

        bounty(sender, target.getName(), "1.2");

        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("98.8")),
                "one decimal point is a whole number to the strict parse, so it must survive it; a rewrite that"
                        + " refused every argument containing '.' would leave the balance at 100 and turn this red");
        assertNotNull(poolFor(target.getName()), "the pool is created for the accepted amount");
        assertEquals(0, poolFor(target.getName()).compareTo(new BigDecimal("1.2")),
                "the pool holds 1.2 and not 1 nor 12; Bounties#add receives the parsed amount, so a rewrite that"
                        + " rescaled it would turn this red");
    }

    @Test
    public void aPlainIntegerPostsExactlyTheAmountTyped() throws Exception {
        final User sender = newUser("steve3");
        final User target = newUser("alex3");
        sender.setMoney(new BigDecimal("100"));

        bounty(sender, target.getName(), "5");

        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("95")),
                "a bare integer is the form the usage line shows, so the strict parse must not touch it; a rewrite"
                        + " that demanded a decimal point would turn this red");
        assertEquals(0, poolFor(target.getName()).compareTo(new BigDecimal("5")),
                "the pool holds the whole 5 that was typed");
    }
}
