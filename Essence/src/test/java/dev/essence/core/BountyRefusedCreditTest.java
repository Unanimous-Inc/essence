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

import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import java.io.File;
import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A bounty is claimed from {@code bounties.yml} and then credited to the killer. {@link Bounties#claim} writes the
 * file before it stops serving the pool, so a refused claim hands nothing over — but the credit that follows is a
 * second write to a different file, and {@link BountyListener} called {@code setMoney} bare. A killer whose user file
 * refuses the write therefore took the pool out of {@code bounties.yml} with nothing to show for it: the money left
 * the economy with nobody holding it, the {@code IllegalStateException} escaped into the death event, and the killer
 * was told nothing.
 *
 * <p>The listening path is not a command: there is no sender to answer and no dispatcher to render the store's
 * sentence, so the refusal has to be handled where it happens — put the pool back, name both players in the log, and
 * answer the killer. The disk is refused by standing a directory where the killer's user file goes; the bounty store
 * keeps its own file, so the claim itself still works and the fixture can prove it was undone.</p>
 */
public class BountyRefusedCreditTest {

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

    @Test
    public void aBountyTheKillersFileRefusesToCreditStaysPosted() throws Exception {
        final PlayerMock killer = server.addPlayer("bountyRefusedKiller");
        final User killerUser = ess.getUser(killer);
        drain(killer);
        killerUser.setMoney(BigDecimal.ZERO);
        ess.getBounties().add("bountyRefusedDead", new BigDecimal("5000"));
        assertEquals(0, ess.getBounties().get("bountyRefusedDead").compareTo(new BigDecimal("5000")),
                "the fixture's pool never reached the store, so this case proves nothing");

        final File file = userFile(killerUser);
        replaceWithDirectory(file);
        try {
            new BountyListener(ess).onPlayerDeath(deathOf(killer, "bountyRefusedDead"));
        } catch (final IllegalStateException propagated) {
            // Today the refusal escapes into the death event. The assertions below are what this case is about, so the
            // throw is caught rather than allowed to turn the red into an error.
        } finally {
            restoreFile(file);
        }

        assertEquals(0, ess.getBounties().get("bountyRefusedDead").compareTo(new BigDecimal("5000")),
                "the bounty on bountyRefusedDead was taken out of bounties.yml and never credited, so the money left "
                        + "the economy with nobody holding it: the pool reads "
                        + ess.getBounties().get("bountyRefusedDead") + " after a claim the killer's file refused");
        assertEquals(0, killerUser.getMoney().compareTo(BigDecimal.ZERO),
                "the store is serving a bounty the killer's file refused, so the balance is gone at the next start");
        assertTrue(!drain(killer).isEmpty(),
                "the killer was told nothing about a bounty their file refused to credit, so they believe a reward "
                        + "they never received was paid");
    }

    private static PlayerDeathEvent deathOf(final PlayerMock killer, final String deadName) {
        final PlayerDeathEvent event = Mockito.mock(PlayerDeathEvent.class);
        final Player dead = Mockito.mock(Player.class);
        Mockito.when(event.getEntity()).thenReturn(dead);
        Mockito.when(dead.getName()).thenReturn(deadName);
        Mockito.when(dead.getUniqueId()).thenReturn(UUID.randomUUID());
        Mockito.when(dead.getKiller()).thenReturn(killer);
        return event;
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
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
