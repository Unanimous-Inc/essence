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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A kit whose payout carries money pays it through {@code Trade#pay}, whose credit is a write to the player's data file.
 * When that write is refused, the {@code IllegalStateException} travels out of {@code Kit#expandItems} and the command's
 * own catch-all answers it as an internal error - "something went wrong, report it" - rather than as the refusal it is,
 * naming the write that failed.
 *
 * <p>What the player is owed is the same sentence the rest of the file gives a refused stamp
 * ({@code errorWithMessage} carrying the store's own message), no money, no items, and no claim used up, so the kit can
 * be taken again once the file takes writes. The disk is refused by standing a directory where the player's data file
 * goes, the way {@code UserDataIgnoreWriteTest} does it.</p>
 */
public class KitMoneyPayoutRefusedTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitPayoutWorld");
    }

    @AfterAll
    public static void tearDown() {
        // TESTING stays set across the unmock: Essence#onDisable asks a provider for the server state unless TESTING
        // short-circuits it, and the provider is gone by then.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aMoneyPayoutTheFileRefusesIsAnsweredAsTheRefusalItIs() throws Exception {
        final PlayerMock player = server.addPlayer("kitPayoutRefused");
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of kitPayoutRefused to land");
        ess.getKits().addKit("cashday", Collections.singletonList("$500"), 0L);
        player.addAttachment(ess, "essence.kit", true);
        player.addAttachment(ess, "essence.kits.cashday", true);
        user.setMoney(BigDecimal.valueOf(1000));
        final BigDecimal before = user.getMoney();
        final File file = userFile(user);
        final boolean testing = Essence.TESTING;
        replaceWithDirectory(file);
        Essence.TESTING = false;
        try {
            server.dispatchCommand(player, "kit cashday");
        } finally {
            Essence.TESTING = testing;
            restoreFile(file);
            ess.getKits().removeKitIfPresent("cashday");
        }

        final String said = String.join(" | ", messages(player));
        assertTrue(said.contains("could not be written"), "the player was not told which write refused the payout;"
                + " what reached them was: " + said);
        assertEquals(0, user.getMoney().compareTo(before), "the balance was " + before + " before the claim and is "
                + user.getMoney() + " after it: a refused payout moved money instead of leaving the kit all or nothing");
        assertEquals(0L, user.getKitTimestamp("cashday"), "the refused claim used up the cooldown, so the kit cannot be"
                + " taken again once the file takes writes");
    }

    private static List<String> messages(final PlayerMock player) {
        final List<String> said = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            said.add(next);
            next = player.nextMessage();
        }
        assertFalse(said.isEmpty(), "the command answered the player nothing at all");
        return said;
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Stands a directory where the player's data file goes, so every write to it is refused. */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
    }
}
