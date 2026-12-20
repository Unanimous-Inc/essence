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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@code /kitreset} clears a player's use time for one kit, and the two commands that answer a refused user write
 * ({@code /mute}, {@code /jail}) turn the store's {@code IllegalStateException} into the sentence the admin reads.
 * {@code Commandkitreset} did not: it called {@code setKitTimestamp} bare, so the exception reached the dispatcher,
 * whose {@code showError} answers a non-translatable throw with "An internal error occurred" and files a Sentry
 * report. The reset itself is honest — {@code setKitTimestamp} puts the old time back — but the admin is told a
 * crash happened rather than that this player's cooldown is the one thing that did not change, and will re-run a
 * command that cannot work or report a bug that does not exist.
 *
 * <p>The disk is refused by standing a directory where the user file goes, the same refusal the other command cases
 * use: the file is a directory before the command starts, so nothing races the write.</p>
 */
public class CommandkitresetRefusalTest {

    private static final String KIT = "kitrefusedkit";
    private static final long PRIMED = 4096L;

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitresetRefusalWorld");
        ess.getKits().addKit(KIT, Arrays.asList("stone 1"), 0L);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayersOwnKitResetTheFileRefusesIsAnswered() throws Throwable {
        final User user = newUser("kitresetRefused");
        user.setKitTimestamp(KIT, PRIMED);
        assertEquals(PRIMED, user.getKitTimestamp(KIT),
                "the fixture's kit use time never reached the store, so this case proves nothing");

        final RecordingSource sender = new RecordingSource(ess, user.getBase());
        final File file = userFile(user);
        replaceWithDirectory(file);
        try {
            assertAnswered("a player's own /kitreset", sender,
                    () -> command().run(server, user, "kitreset", new String[]{KIT}));
        } finally {
            restoreFile(file);
        }

        assertEquals(PRIMED, user.getKitTimestamp(KIT),
                "the store is serving a kit reset the file refused, so the cooldown is gone from memory and back at "
                        + "the next start: answered " + sender.keys);
        assertFalse(sender.keys.contains("kitReset"),
                "the player was told their kit was reset by a write the file refused: answered " + sender.keys);
    }

    @Test
    public void aKitResetOfAnotherPlayerTheFileRefusesIsAnswered() throws Throwable {
        final PlayerMock target = server.addPlayer("kitresetTargetRefused");
        final User user = ess.getUser(target);
        TestTeardown.awaitSettled(server, "the join flow's save of " + target.getName() + " to land at "
                + userFile(user));
        user.cleanup();
        user.setKitTimestamp(KIT, PRIMED);
        assertEquals(PRIMED, user.getKitTimestamp(KIT),
                "the fixture's kit use time never reached the store, so this case proves nothing");

        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());
        final File file = userFile(user);
        replaceWithDirectory(file);
        try {
            assertAnswered("a console /kitreset of another player", sender,
                    () -> command().run(server, sender, "kitreset", new String[]{KIT, target.getName()}));
        } finally {
            restoreFile(file);
        }

        assertEquals(PRIMED, user.getKitTimestamp(KIT),
                "the store is serving a kit reset the file refused, so " + target.getName() + " keeps a cooldown in "
                        + "the file that the console was told nothing about: answered " + sender.keys);
        assertFalse(sender.keys.contains("kitResetOther"),
                "the console was told the kit was reset by a write the file refused: answered " + sender.keys);
    }

    /**
     * Runs a refused reset and insists the sender was answered with the refusal: the message names the kit, and it
     * arrives as a translatable the dispatcher renders, never as a bare runtime exception whose answer is "an
     * internal error occurred".
     */
    private static void assertAnswered(final String what, final RecordingSource sender, final Executable run)
            throws Throwable {
        try {
            run.execute();
            fail(what + " was neither refused nor answered, so the admin reads nothing and the cooldown that did not "
                    + "move is invisible: answered " + sender.keys);
        } catch (final IllegalStateException bare) {
            fail(what + " was raised as a bare " + bare.getClass().getName() + ", which the dispatcher answers with "
                    + "'An internal error occurred' and a Sentry report: nobody at the keyboard learns that the kit '"
                    + KIT + "' was not reset and the cooldown stands. It said: " + bare.getMessage());
        } catch (final TranslatableException answered) {
            assertEquals("errorWithMessage", answered.getTlKey(),
                    what + " was answered with a key the dispatcher renders for no refusal: " + answered.getTlKey()
                            + ", said " + answered.getMessage());
            assertTrue(answered.getMessage().contains(KIT),
                    what + " was answered without naming the kit that was not reset: " + answered.getMessage());
        }
    }

    private static Commandkitreset command() {
        final Commandkitreset command = new Commandkitreset();
        command.setEssence(ess);
        return command;
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + name + " to land at " + userFile(user));
        user.cleanup();
        return user;
    }

    /**
     * A sender that keeps the keys it was told rather than the rendered text, so a case can assert what was said and,
     * as importantly, what was never said.
     */
    private static final class RecordingSource extends CommandSource {

        private final List<String> keys = new ArrayList<>();

        private RecordingSource(final Essence ess, final CommandSender base) {
            super(ess, base);
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.keys.add(tlKey);
        }

        @Override
        public void sendMessage(final String message) {
            this.keys.add(message);
        }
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
