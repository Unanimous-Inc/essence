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
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Covers {@code /spawnmob}'s count argument: a non-numeric count escaped as {@code Integer.parseInt}'s
 * {@link NumberFormatException} rather than the command's own argument refusal, so the dispatcher logged a WARNING
 * stack trace and filed a Sentry event for every mistyped count.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandSpawnmobParseTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("spawnmobParseWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNonNumericCountIsRefused() throws Exception {
        final PlayerMock sender = this.server.addPlayer("spawnmobSender");
        final User user = this.ess.getUser(sender);
        final Commandspawnmob command = new Commandspawnmob();
        command.setEssence(this.ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(this.server, user, "spawnmob", new String[]{"zombie", "abc"}),
                "/spawnmob zombie abc threw NumberFormatException instead of the command's own argument refusal, so "
                        + "the dispatcher logged a WARNING stack trace and filed a Sentry event for a typo");
    }

    /** The control: a valid count is not turned into a refusal by the new catch. */
    @Test
    public void aValidCountIsNotRefused() throws Exception {
        final PlayerMock sender = this.server.addPlayer("spawnmobOkSender");
        final User user = this.ess.getUser(sender);
        final Commandspawnmob command = new Commandspawnmob();
        command.setEssence(this.ess);

        try {
            command.run(this.server, user, "spawnmob", new String[]{"zombie", "2"});
        } catch (final NumberFormatException ex) {
            fail("/spawnmob zombie 2 threw NumberFormatException for a valid count: " + ex);
        } catch (final Exception other) {
            // A refusal for another reason (spawn limit, mob data) is not what this control is about.
        }
    }
}
