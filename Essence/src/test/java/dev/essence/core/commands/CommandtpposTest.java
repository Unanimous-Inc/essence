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
import dev.essence.core.I18n;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the input validation of {@code /tppos}: an argument that cannot name a world and a coordinate that is not a
 * number must come back as a message, not as an exception the command dispatcher turns into "an internal error".
 *
 * <p>A numeric fourth argument is read as a world <em>index</em> by {@code Essence#getWorld}, so a number larger than
 * the loaded world count resolves to nothing and belongs to the same case as a misspelled name. {@code NaN} parses
 * successfully and compares false against every bound, so it has to be rejected explicitly.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code MenuManagerTest}: enabling Essence registers the whole
 * command and permission set, and repeating that per test method exhausts the test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandtpposTest {

    private ServerMock server;
    private Essence ess;
    private Commandtppos command;
    private User user;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.server.addSimpleWorld("tpposWorld");
        this.command = new Commandtppos();
        this.command.setEssence(this.ess);
        this.user = this.ess.getUser(this.server.addPlayer("tpposUser"));
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void unknownWorldNameIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer("10", "64", "10", "nowhere"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void unresolvedWorldIndexIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer("1", "2", "3", "4"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void unknownWorldNameBehindYawAndPitchIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer("10", "64", "10", "0", "0", "nowhere"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void nanOnTheXAxisIsRejected() {
        assertCoordinatesRejected("NaN", "64", "10");
    }

    @Test
    public void nanOnTheYAxisIsRejected() {
        assertCoordinatesRejected("10", "NaN", "10");
    }

    @Test
    public void nanOnTheZAxisIsRejected() {
        assertCoordinatesRejected("10", "64", "NaN");
    }

    @Test
    public void nanAgainstRelativeAxesIsRejected() {
        assertCoordinatesRejected("NaN", "~", "~");
    }

    @Test
    public void consoleUnknownWorldNameIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole("1", "2", "3", "nowhere"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void consoleUnresolvedWorldIndexIsReportedAsInvalidWorld() {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole("1", "2", "3", "4"));
        assertEquals("invalidWorld", thrown.getTlKey());
    }

    @Test
    public void consoleNanIsRejected() {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.runAsConsole("NaN", "2", "3"));
        assertEquals(I18n.tlLiteral("teleportInvalidLocation"), thrown.getMessage());
    }

    private void assertCoordinatesRejected(final String x, final String y, final String z) {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> this.runAsPlayer(x, y, z));
        assertEquals(I18n.tlLiteral("teleportInvalidLocation"), thrown.getMessage());
    }

    private void runAsPlayer(final String... args) throws Exception {
        this.command.run(this.server, this.user, "tppos", args);
    }

    private void runAsConsole(final String... args) throws Exception {
        final String[] full = new String[args.length + 1];
        full[0] = this.user.getName();
        System.arraycopy(args, 0, full, 1, args.length);
        this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tppos", full);
    }
}
