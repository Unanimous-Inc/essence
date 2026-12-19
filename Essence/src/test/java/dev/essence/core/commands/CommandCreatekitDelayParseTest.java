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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /createkit}'s delay argument: a non-numeric delay escaped as {@code Long.parseLong}'s
 * {@link NumberFormatException} rather than the command's own argument refusal, so the dispatcher logged a WARNING
 * stack trace and filed a Sentry event for every typo.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandCreatekitDelayParseTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("createkitParseWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNonNumericDelayIsRefused() {
        final PlayerMock sender = this.server.addPlayer("createkitParseSender");
        final User user = this.ess.getUser(sender);

        final Commandcreatekit command = new Commandcreatekit();
        command.setEssence(this.ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(this.server, user, "createkit", new String[]{"auditParseKit", "abc"}),
                "/createkit auditParseKit abc threw NumberFormatException instead of the command's own argument "
                        + "refusal, so the dispatcher logged a WARNING stack trace and filed a Sentry event for a typo");
    }

    /** The control: a valid numeric delay still creates the kit. */
    @Test
    public void aValidDelayCreatesTheKit() throws Exception {
        final PlayerMock sender = this.server.addPlayer("createkitParseOkSender");
        final User user = this.ess.getUser(sender);

        final Commandcreatekit command = new Commandcreatekit();
        command.setEssence(this.ess);

        command.run(this.server, user, "createkit", new String[]{"auditOkKit", "60"});

        assertTrue(this.ess.getKits().getKitKeys().contains("auditokkit"),
                "/createkit auditOkKit 60 created no kit: the numeric-argument refusal swallowed a valid delay");
    }
}
