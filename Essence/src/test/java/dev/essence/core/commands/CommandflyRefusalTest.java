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
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /fly} answers "fly mode enabled" the moment the store takes the setting, and the setting is a permission the
 * player keeps across a restart. {@code setFlyModeEnabled} ended with {@code config.save()}, the queued write that only
 * logs a refusal, and {@code togglePlayer} applied the flight state <em>before</em> asking the store to keep it.
 *
 * <p>So a refused write left the player flying on a session their file knows nothing about, and told them fly mode was
 * on — the phantom in its worst shape, because the next start revokes nothing and the player believes the setting is
 * theirs. The disk is refused by standing a directory where the user file goes, never by stubbing the save.</p>
 */
public class CommandflyRefusalTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("flyRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aFlyModeTheFileRefusesIsNotServed() {
        final User user = newUser("flyRefused");
        final PlayerMock player = (PlayerMock) user.getBase();
        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());
        final File file = userFile(user);
        replaceWithDirectory(file);
        try {
            fly().togglePlayer(sender, user, Boolean.TRUE);
        } finally {
            restoreFile(file);
        }

        assertFalse(user.isFlyModeEnabled(),
                "the store is serving a fly mode the file refused, so the next start takes flight away from a player it "
                        + "told was flying: answered " + sender.keys);
        assertFalse(player.getAllowFlight(),
                "the player was left with flight on a session their file knows nothing about, and was told fly mode was "
                        + "enabled: answered " + sender.keys);
        assertTrue(sender.keys.contains("errorWithMessage"),
                "the refused fly mode was never answered, so nobody at the keyboard learned the setting was not kept: "
                        + "answered " + sender.keys);
        assertFalse(sender.keys.contains("flyMode"),
                "the player was told fly mode was enabled by a write the file refused: answered " + sender.keys);
    }

    @Test
    public void aFlyModeOffTheFileRefusesLeavesFlightOn() {
        final User user = newUser("flyOffRefused");
        final PlayerMock player = (PlayerMock) user.getBase();
        user.setFlyModeEnabled(true);
        player.setAllowFlight(true);
        assertTrue(user.isFlyModeEnabled() && player.getAllowFlight(),
                "the fixture's flight did not reach the store and the player, so this case proves nothing");

        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());
        final File file = userFile(user);
        replaceWithDirectory(file);
        try {
            fly().togglePlayer(sender, user, Boolean.FALSE);
        } finally {
            restoreFile(file);
        }

        assertTrue(user.isFlyModeEnabled(),
                "the store released a fly mode the file refused, so the player lands now and takes off again at the "
                        + "next start: answered " + sender.keys);
        assertTrue(player.getAllowFlight(),
                "the player was landed by a write the file refused, so a session that started with flight does not have "
                        + "it and their file still says it should: answered " + sender.keys);
        assertTrue(sender.keys.contains("errorWithMessage"),
                "the refused fly mode was never answered, so nobody at the keyboard learned the setting was not kept: "
                        + "answered " + sender.keys);
        assertFalse(sender.keys.contains("flyMode"),
                "the player was told fly mode was disabled by a write the file refused: answered " + sender.keys);
    }

    private static Commandfly fly() {
        final Commandfly command = new Commandfly();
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
