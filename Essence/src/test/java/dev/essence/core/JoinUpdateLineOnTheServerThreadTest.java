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

import dev.essence.core.updatecheck.UpdateChecker;
import net.kyori.adventure.audience.MessageType;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the update notice a player is shown on join is written on the server thread.
 *
 * <p>{@code EssencePlayerListener} hands the whole join body to {@code runTaskAsynchronously}, and the update lines in
 * that body are written to the joining player's connection from the pool thread that ran it. A connection belongs to
 * the primary thread: the same defect {@code /seen <ip>} and {@code /essence version} carried.</p>
 *
 * <p>The joining player is authorized for the update check and nothing else, and holds no mail, so the notice is the
 * only line that flow sends — the case counts it, so it cannot pass on another line's thread.</p>
 */
public class JoinUpdateLineOnTheServerThreadTest {

    private ServerMock server;
    private Essence ess;
    private RecordingPlayer player;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("joinUpdateWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** The update notice a joining player is shown comes from the server thread. */
    @Test
    public void theJoinUpdateLineIsSentOnTheServerThread() throws Throwable {
        final String serverThread = Thread.currentThread().getName();

        // Essence builds its update checker only outside test mode, and the join flow reads it on its worker: a null
        // there throws before anything is sent, and the case would be observing a missing collaborator. Update
        // checking is off so the checker answers without a request.
        final Field checkerField = Essence.class.getDeclaredField("updateChecker");
        checkerField.setAccessible(true);
        final Object previousChecker = checkerField.get(this.ess);
        final Settings settings = (Settings) this.ess.getSettings();
        final boolean wasEnabled = settings.isUpdateCheckEnabled();
        try {
            checkerField.set(this.ess, new UpdateChecker(this.ess));
            settings.getConfig().setProperty("update-check", false);

            this.player = new RecordingPlayer(this.server, "Joiner", serverThread);
            this.player.addAttachment(this.ess, "essence.updatecheck", true);

            // Permission gates answer false for every node while test mode is set, so the node this case needs is
            // granted and read with test mode cleared.
            Essence.TESTING = false;
            this.server.addPlayer(this.player);

            TestTeardown.awaitState(this.server, "the join flow to show the update notice",
                    () -> this.player.count() >= 1);

            assertTrue(this.player.count() >= 1,
                    "the join flow said nothing at all to the player, so this case has no line whose thread it can "
                            + "judge: every line it sent was " + this.player.everything());
            assertTrue(this.player.offThread().isEmpty(),
                    "the join flow sent " + this.player.offThread() + " from a thread other than the server thread '"
                            + serverThread + "': the fetch is what needs a worker, and the notice is written to the "
                            + "joining player's connection, which belongs to the thread that owns it");
        } finally {
            settings.getConfig().setProperty("update-check", wasEnabled);
            checkerField.set(this.ess, previousChecker);
            Essence.TESTING = true;
        }
    }

    /**
     * A player that records the thread every line is sent from, so the case can tell which thread wrote it.
     */
    private static final class RecordingPlayer extends PlayerMock {

        private final List<String> everything = Collections.synchronizedList(new ArrayList<>());
        private final List<String> offThread = Collections.synchronizedList(new ArrayList<>());
        private final String serverThread;

        RecordingPlayer(final ServerMock server, final String name, final String serverThread) {
            super(server, name);
            this.serverThread = serverThread;
        }

        @Override
        public void sendMessage(final Identity identity, final Component message, final MessageType type) {
            this.record(message.toString());
            super.sendMessage(identity, message, type);
        }

        @Override
        public void sendMessage(final String message) {
            this.record(message);
            super.sendMessage(message);
        }

        private void record(final String line) {
            this.everything.add(line);
            if (!this.serverThread.equals(Thread.currentThread().getName())) {
                this.offThread.add(line + " on " + Thread.currentThread().getName());
            }
        }

        private int count() {
            return this.everything.size();
        }

        private List<String> everything() {
            return new ArrayList<>(this.everything);
        }

        private List<String> offThread() {
            return new ArrayList<>(this.offThread);
        }
    }
}
