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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a command that failed tells the player, rather than the exact wording it uses: a denial
 * names the permission node, an argument that never parsed shows the usage line, and anything else
 * sends the player to the console instead of echoing raw Java.
 */
public class FailureMessageTest {

    private static final String USAGE_FAILURE = "<x> <y> <z>";

    private ServerMock server;
    private Essence ess;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.player = this.server.addPlayer("testPlayer");
        this.ess.getUser(this.player);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    public void deniedPermissionNamesTheNode() {
        assertTrue(this.server.dispatchCommand(this.player, "tppos 1 2 3"));

        final String message = this.player.nextMessage();
        assertTrue(message.contains("essence.tppos"), message);
    }

    @Test
    public void unparsedArgumentShowsTheUsageLine() {
        this.ess.showError(new CommandSource(this.ess, this.player), new NumberFormatException("For input string: \"abc\""), "tppos");

        final String message = this.player.nextMessage();
        assertEquals(this.server.getPluginCommand("tppos").getUsage().replace("<command>", "tppos"), message);
        assertTrue(message.contains(USAGE_FAILURE), message);
        assertFalse(message.contains("For input string"), message);
    }

    @Test
    public void unexpectedFailurePointsAtTheConsole() {
        final String technical = "boom";
        final List<LogRecord> records = new ArrayList<>();
        final Logger logger = Logger.getLogger(this.ess.getName());
        final Handler handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            this.ess.showError(new CommandSource(this.ess, this.player), new IllegalStateException(technical), "tppos");
        } finally {
            logger.removeHandler(handler);
        }

        final String message = this.player.nextMessage();
        assertFalse(message.contains(technical), message);
        assertTrue(message.contains("/ess dump"), message);

        LogRecord logged = null;
        for (final LogRecord record : records) {
            if (record.getThrown() != null && record.getLevel().intValue() >= Level.WARNING.intValue()) {
                logged = record;
            }
        }
        assertNotNull(logged, "the stack trace must still reach the console");
        assertEquals(technical, logged.getThrown().getMessage());
    }
}
