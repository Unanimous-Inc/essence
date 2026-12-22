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
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.events.AfkStatusChangeEvent;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /afk} never tells a player another plugin refused a change that nothing refused.
 *
 * <p>{@code Commandafk} decided that by comparing {@code isAfk()} before the toggle with what the toggle returned
 * after it. The join flow clears the away flag from the asynchronous pool while it books the join as activity
 * ({@code EssencePlayerListener}'s {@code delayedJoin} → {@code User#updateActivity}), so a join landing between
 * those two reads made a successful {@code /afk} answer {@code cancelledByAPlugin} — a sentence naming a refusal
 * that never happened — and leave the player not away. The player was told their command did nothing when it did.</p>
 *
 * <p>The second writer is scripted rather than raced: the clear is injected from the player's list-name write, which
 * {@code User#setAfk} makes after it stores the new flag and before the caller reads the status back, so the join's
 * interleaving is deterministic. The case asserts the injection fired, so a fixture that stops reaching that window
 * fails instead of passing quietly.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AfkJoinClearIsNotARefusalTest {

    private Essence ess;
    private ServerMock server;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("afkJoinWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void restoreConfig() throws Exception {
        this.writeConfigKey("afk-list-name", "none");
    }

    /**
     * A join that clears the away flag between the command's read and its answer must not turn a change that happened
     * into "another plugin refused it".
     *
     * @throws Exception when the fixture itself fails: the case fails on its own assertions otherwise
     */
    @Test
    public void anAfkTheJoinFlowClearedMidToggleIsNotReportedAsRefused() throws Exception {
        this.writeConfigKey("afk-list-name", "{PLAYER} [AFK]");
        assertTrue(this.ess.getSettings().isAfkListName(),
                "the case needs the list-name write to stand where the join's clear lands, so afk-list-name has to be"
                        + " set to something other than none");

        final ClearsAfkOnListName player = new ClearsAfkOnListName(this.server, "afkClearedMidToggle");
        this.server.addPlayer(player);
        final User user = this.ess.getUser(player);
        TestTeardown.awaitSettled(this.server, "the join flow of " + player.getName());
        player.addAttachment(this.ess, "essence.afk", true);
        player.arm(this.ess);

        this.dispatch(player, "afk");

        assertTrue(player.injected(),
                "the fixture never reached the window: nothing cleared the away flag between the command's read and"
                        + " its answer, so this case cannot say what the player was told");
        final String said = messages(player);
        assertFalse(said.contains("another plugin refused it"),
                "the player was told a plugin refused their /afk, and nothing refused it: the away flag was cleared"
                        + " by the join flow's own activity bookkeeping between the command's read and its answer, so a"
                        + " change that happened was reported as a refusal. What the player read: [" + said + "]");
        assertTrue(said.contains("You are now AFK"),
                "a change that happened was answered with something other than its announcement: [" + said + "]");
        assertFalse(user.isAfk(),
                "the fixture's own clear no longer takes effect, so the case proves nothing about a state that moved"
                        + " under the command");
    }

    private void dispatch(final PlayerMock player, final String commandName, final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(player, command, commandName, args);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private void writeConfigKey(final String key, final String value) throws Exception {
        final File file = this.ess.getSettings().getConfigFile();
        final String original = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        save(file, original.replaceAll("(?m)^" + key + ":.*$", key + ": \"" + value + "\""));
        this.ess.getSettings().reloadConfig();
    }

    private static void save(final File file, final String text) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        EssenceConfiguration.flushPendingWrites();
    }

    /**
     * A player whose list-name write stands where the join flow's away clear lands: {@code User#setAfk} stores the new
     * flag, then writes the list name, and the caller reads the status back only after that.
     */
    private static final class ClearsAfkOnListName extends PlayerMock {

        private Essence ess;
        private boolean armed;
        private boolean injected;

        ClearsAfkOnListName(final ServerMock server, final String name) {
            super(server, name);
        }

        void arm(final Essence ess) {
            this.ess = ess;
            this.armed = true;
        }

        boolean injected() {
            return this.injected;
        }

        @Override
        public void setPlayerListName(final String name) {
            super.setPlayerListName(name);
            if (this.armed && !this.injected) {
                this.injected = true;
                this.ess.getUser(this).setAfk(false, AfkStatusChangeEvent.Cause.JOIN);
            }
        }
    }
}
