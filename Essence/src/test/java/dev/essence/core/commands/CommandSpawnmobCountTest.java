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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /spawnmob}'s count argument bound: a count below one is not validated before the spawn loop, so
 * {@code /spawnmob zombie -3} runs {@code for (i = 0; i < mobCount; i++)} zero times and then reports
 * <em>"-3 zombie spawned"</em> — a spawn the command never made. The count must be refused with the usage line
 * before the write.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandSpawnmobCountTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("spawnmobCountWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNegativeCountIsRefused() throws Exception {
        this.runRefused("-3");
    }

    @Test
    public void aZeroCountIsRefused() throws Exception {
        this.runRefused("0");
    }

    private void runRefused(final String count) throws Exception {
        final PlayerMock sender = this.server.addPlayer("smCount" + (count.startsWith("-") ? "Neg" : "Zero"));
        final User user = this.ess.getUser(sender);
        sender.addAttachment(this.ess, "essence.spawnmob.zombie", true);

        final Commandspawnmob command = new Commandspawnmob();
        command.setEssence(this.ess);

        // Essence.TESTING answers false for every node, so the mob permission only resolves with it cleared.
        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(this.server, user, "spawnmob", new String[]{"zombie", count}),
                    "/spawnmob zombie " + count + " reported a spawn it never made instead of refusing a count "
                            + "below one");
        } finally {
            Essence.TESTING = true;
        }
    }
}
