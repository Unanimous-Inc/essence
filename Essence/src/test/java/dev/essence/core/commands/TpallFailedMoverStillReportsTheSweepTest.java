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
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpall}'s outcome sentence is sent even when a mover's teleport future completes exceptionally.
 *
 * <p>{@code Commandtpall#recount} chains the summary with {@code CompletableFuture.allOf(...).thenRun(...)}, so a
 * single exceptionally completed mover future skips the summary for the whole sweep: the operator who asked for the
 * move is never told how many players moved or were refused.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpallFailedMoverStillReportsTheSweepTest {

    private Essence ess;
    private ServerMock server;
    private World failingWorld;
    private Commandtpall command;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final FailingChunkWorld world = new FailingChunkWorld("tpallFailWorld");
        this.server.addWorld(world);
        this.failingWorld = world;
        this.command = new Commandtpall();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aMoverWhoseChunkLoadFailedIsStillCountedInTheSummary() throws Exception {
        final PlayerMock target = this.online("tpallFailTarget");
        final PlayerMock mover = this.online("tpallFailMover");
        this.drainConsole();

        this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tpall",
                new String[] {target.getName()});

        final String said = this.consoleUntil("were refused");
        assertTrue(said.contains("were refused and did not happen"),
                "a mover's chunk load failed and the sweep's summary never reached the console, so the operator cannot"
                        + " tell what happened to " + mover.getName() + " or to anyone else: [" + said + "]");
        assertTrue(said.contains(mover.getName()),
                "the summary that reached the console did not name the player whose move failed: [" + said + "]");
    }

    private PlayerMock online(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.failingWorld, 12.5, 64.0, 12.5));
        this.created.add(player);
        return player;
    }

    private String consoleUntil(final String wanted) throws InterruptedException {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder said = new StringBuilder();
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            String message = console.nextMessage();
            while (message != null) {
                said.append(message.replaceAll("\u00a7.", "")).append('\n');
                message = console.nextMessage();
            }
            if (said.toString().contains(wanted)) {
                return said.toString();
            }
            Thread.sleep(20L);
        }
        return said.toString();
    }

    private void drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        while (console.nextMessage() != null) {
            // discard messages from earlier cases
        }
    }

    /** A mock world whose chunk load fails, so the teleport future completes exceptionally. */
    private static final class FailingChunkWorld extends WorldMock {
        FailingChunkWorld(final String name) {
            super(WorldCreator.name(name));
        }

        @Override
        public CompletableFuture<org.bukkit.Chunk> getChunkAtAsync(final int x, final int z, final boolean shouldGenerate, final boolean urgent) {
            final CompletableFuture<org.bukkit.Chunk> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalStateException("chunk load refused"));
            return failed;
        }
    }
}
