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
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tree} does when the player is not looking at a block.
 *
 * <p>{@code LocationUtil.getTarget} is the one place the six block-targeting commands resolve "the
 * block you are looking at" ({@code /tree}, {@code /bigtree}, {@code /jump}, {@code /spawner},
 * {@code /antioch} and {@code /spawnmob}), so the sky case is answered here once: the player is told they
 * are not looking at a block, and no plugin-fault warning is logged, because a player who looks up is
 * asking for something impossible rather than hitting a broken plugin.</p>
 *
 * <p>MockBukkit does not implement the ray trace at all ({@code getTargetBlock} throws
 * {@code UnimplementedOperationException}), so {@link SkyAimingPlayer} stands in for the state a real
 * server reports when the trace reaches nothing: a null target. The permission is granted explicitly and
 * {@code Essence.TESTING} is cleared around the dispatch, because the TESTING override makes every
 * authorization fail and the command would never reach {@code getTarget}.</p>
 */
public class CommandtreeTest {

    private static final String TREE_NODE = "essence.tree";

    private static Essence ess;
    private static ServerMock server;

    private final List<LogRecord> records = new ArrayList<>();
    private Handler handler;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("treeWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void captureLog() {
        this.records.clear();
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                CommandtreeTest.this.records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger.getLogger(ess.getName()).addHandler(this.handler);
    }

    @AfterEach
    public void releaseLog() {
        Logger.getLogger(ess.getName()).removeHandler(this.handler);
    }

    @Test
    public void treeAimedAtOpenSkyAsksForABlockInsteadOfFailingInternally() {
        final PlayerMock player = new SkyAimingPlayer(server, "skyTreePlayer");
        server.addPlayer(player);
        ess.getUser(player);
        player.addAttachment(ess, TREE_NODE, true);

        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            assertTrue(server.dispatchCommand(player, "tree birch"),
                    "/tree must reach its command body, not be refused before it runs");
        } finally {
            Essence.TESTING = testing;
        }

        final String said = ChatColor.stripColor(messages(player));
        assertTrue(said.contains(plain(I18n.tlLiteral("noBlockInSight"))),
                "/tree aimed at open sky has to tell the player they are not looking at a block, got [" + said + "]");
        assertFalse(said.contains(plain(I18n.tlLiteral("internalError"))),
                "/tree aimed at open sky is a normal refusal, not a plugin fault, got [" + said + "]");
        for (final LogRecord record : this.records) {
            assertTrue(record.getLevel().intValue() < Level.WARNING.intValue(),
                    "/tree aimed at open sky must not log a plugin fault, logged instead: " + record.getMessage());
        }
    }

    private static String plain(final String miniMessage) {
        return ChatColor.stripColor(ess.getAdventureFacet().miniToLegacy(miniMessage));
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /**
     * A player whose ray trace reaches nothing, which is what a real server reports from open sky.
     */
    private static final class SkyAimingPlayer extends PlayerMock {
        private SkyAimingPlayer(final ServerMock server, final String name) {
            super(server, name);
        }

        @Override
        public Block getTargetBlock(final Set<Material> transparent, final int maxDistance) {
            return null;
        }
    }
}
