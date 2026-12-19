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
import org.bukkit.Location;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /tppos}'s numeric arguments: a coordinate that is not a number escaped as
 * {@code Double.parseDouble}'s {@link NumberFormatException} rather than the command's own argument refusal, so the
 * dispatcher logged a WARNING stack trace and filed a Sentry event for every mistyped {@code /tppos}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandTpposParseTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("tpposParseWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNonNumericCoordinateIsRefused() throws Exception {
        final PlayerMock sender = this.server.addPlayer("tpposXSender");
        final User user = this.ess.getUser(sender);
        final Commandtppos command = new Commandtppos();
        command.setEssence(this.ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(this.server, user, "tppos", new String[]{"abc", "64", "10"}),
                "/tppos abc 64 10 threw NumberFormatException instead of the command's own argument refusal, so the "
                        + "dispatcher logged a WARNING stack trace and filed a Sentry event for a typo");
    }

    @Test
    public void aNonNumericYawIsRefused() throws Exception {
        final PlayerMock sender = this.server.addPlayer("tpposYawSender");
        final User user = this.ess.getUser(sender);
        final Commandtppos command = new Commandtppos();
        command.setEssence(this.ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(this.server, user, "tppos", new String[]{"10", "64", "10", "abc", "0"}),
                "/tppos 10 64 10 abc 0 threw NumberFormatException for a non-numeric yaw instead of the command's "
                        + "own argument refusal");
    }

    /** The control: valid coordinates still reach the teleport rather than being caught by the new refusal. */
    @Test
    public void validCoordinatesStillReachTheTeleport() throws Exception {
        final PlayerMock sender = this.server.addPlayer("tpposOkSender");
        sender.teleport(new Location(sender.getWorld(), 0.5, 64.0, 0.5));
        final User user = this.ess.getUser(sender);
        final Commandtppos command = new Commandtppos();
        command.setEssence(this.ess);

        assertThrows(NoChargeException.class,
                () -> command.run(this.server, user, "tppos", new String[]{"10", "64", "10"}),
                "/tppos 10 64 10 no longer reaches the teleport: the numeric-argument refusal swallowed valid input");
    }
}
