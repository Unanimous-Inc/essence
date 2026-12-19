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

import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Pins that a player reads one {@code Error:} prefix, whichever of the three ways a command answers a refusal.
 *
 * <p>{@link Essence#showError} renders the exception's own key into text and then sends {@code errorWithMessage}
 * around it. The three shapes a command uses are:</p>
 *
 * <ol>
 *   <li>throw a {@code TranslatableException} whose key <em>is</em> {@code errorWithMessage} - the family the sweep
 *       opened: {@code /powertool}, {@code /ignore}, {@code /bounty}, {@code /mute}, {@code /pay}, {@code /setwarp},
 *       {@code /setworth}, {@code /nick} and others. The key already renders the prefix, so wrapping it printed
 *       "Error: Error: …" - what a field run recorded for {@code /powertool} and {@code /ignore};</li>
 *   <li>call {@code sendTl("errorWithMessage", …)} directly - {@code /fly}, {@code /god}, {@code /delhome} - one
 *       prefix already, and this must not change;</li>
 *   <li>throw a {@code TranslatableException} with a plain key - {@code /unlimited}'s permission refusal - which
 *       {@code showError} renders and prefixes once, and this must not change either.</li>
 * </ol>
 *
 * <p>The case is the three shapes rather than a list of commands: a list of names goes stale the moment a command is
 * renamed, and the shapes do not. Only the first flips; the other two are here so that a fix which made the first one
 * right by changing the others fails.</p>
 */
public class ErrorPrefixOnceTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("errorPrefixWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aThrownErrorWithMessageKeyIsPrefixedOnce() {
        final PlayerMock player = server.addPlayer("errorPrefixThrown");
        final CommandSource sender = new CommandSource(ess, player);
        final TranslatableException refused = new TranslatableException(new IllegalStateException("the file refused it"),
                "errorWithMessage", "the ignore list of errorPrefixThrown could not be written: the file refused it");

        ess.showError(sender, refused, "ignore");

        final String line = player.nextMessage();
        assertNotNull(line, "the player was told nothing at all about the refusal");
        assertEquals(1, countOf(line, "Error:"),
                "the player read the refusal with the prefix applied twice, so /ignore and /powertool answer "
                        + "\"Error: Error: …\": the key the caller threw with is the prefix showError adds, and it was "
                        + "rendered before being wrapped. The player read: " + line);
    }

    @Test
    public void aDirectErrorWithMessageIsStillPrefixedOnce() {
        final PlayerMock player = server.addPlayer("errorPrefixDirect");
        final CommandSource sender = new CommandSource(ess, player);

        sender.sendTl("errorWithMessage", "fly mode of errorPrefixDirect could not be written: the file refused it");

        final String line = player.nextMessage();
        assertNotNull(line, "the player was told nothing at all about the refusal");
        assertEquals(1, countOf(line, "Error:"),
                "answering a refusal by sending errorWithMessage directly is one prefix and has to stay one: "
                        + line);
    }

    @Test
    public void aThrownPlainKeyIsStillPrefixedOnce() {
        final PlayerMock player = server.addPlayer("errorPrefixPlain");
        final CommandSource sender = new CommandSource(ess, player);

        ess.showError(sender, new TranslatableException("noPerm", "essence.unlimited.others"), "unlimited");

        final String line = player.nextMessage();
        assertNotNull(line, "the player was told nothing at all about the refusal");
        assertEquals(1, countOf(line, "Error:"),
                "a plain key is rendered and then prefixed once by showError; that has to stay one: " + line);
    }

    private static int countOf(final String text, final String needle) {
        int count = 0;
        int from = text.indexOf(needle);
        while (from >= 0) {
            count++;
            from = text.indexOf(needle, from + needle.length());
        }
        return count;
    }
}
