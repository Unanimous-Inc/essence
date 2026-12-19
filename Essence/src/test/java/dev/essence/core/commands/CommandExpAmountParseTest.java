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
import dev.essence.core.craftbukkit.SetExpFix;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /exp give}'s amount argument: a non-numeric amount escaped as {@code Long.parseLong}'s
 * {@link NumberFormatException} rather than the command's own argument refusal, so the dispatcher logged a WARNING
 * stack trace and filed a Sentry event for every mistyped amount.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandExpAmountParseTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("expAmountWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNonNumericAmountIsRefused() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expAmountSender");
        final User user = this.ess.getUser(sender);
        sender.addAttachment(this.ess, "essence.exp.give", true);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        // essence.exp.give has to be grantable, and Essence.TESTING answers false for every node, so the gate in front
        // of the GIVE branch can only be passed with TESTING cleared.
        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(this.server, user, "exp", new String[]{"give", "abc"}),
                    "/exp give abc threw NumberFormatException instead of the command's own argument refusal, so the "
                            + "dispatcher logged a WARNING stack trace and filed a Sentry event for a typo");
        } finally {
            Essence.TESTING = true;
        }
    }

    /** The control: a valid amount still adds experience. */
    @Test
    public void aValidAmountAddsExperience() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expAmountOkSender");
        final User user = this.ess.getUser(sender);
        SetExpFix.setTotalExperience(sender, 0);
        sender.addAttachment(this.ess, "essence.exp.give", true);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            command.run(this.server, user, "exp", new String[]{"give", "100"});
            assertTrue(SetExpFix.getTotalExperience(sender) > 0,
                    "/exp give 100 added no experience: the numeric-argument refusal swallowed a valid amount");
        } finally {
            Essence.TESTING = true;
        }
    }
}
