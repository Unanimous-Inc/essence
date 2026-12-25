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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * {@code /essence cleanup <days> [money] [homes]} read the homes threshold through
 * {@code NumberUtil.isInt(args[2]) ? Integer.parseInt(args[2]) : 0}, so a word where the homes threshold belongs ran
 * with {@code homes <= 0} and the sender was told the run had started: the figure they typed was dropped in silence.
 *
 * <p>The money threshold in the same command already refuses a word with {@code invalidNumber}, so the homes threshold
 * answers alike, and the run is never announced.</p>
 */
public class CleanupHomesThresholdTest {

    private static ServerMock server;
    private static Essence ess;
    private static CleanupCommand cleanup;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("cleanupHomesThresholdWorld");
        cleanup = new CleanupCommand();
        attachEssence();
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static void attachEssence() {
        try {
            final Field field = EssenceTreeNode.class.getDeclaredField("ess");
            field.setAccessible(true);
            field.set(cleanup, ess);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("EssenceTreeNode no longer holds its essence in an 'ess' field, so the cleanup "
                    + "sub-command cannot be driven from a test", ex);
        }
    }

    @Test
    public void aHomesThresholdThatIsNotANumberIsRefusedBeforeTheRunIsAnnounced() throws Exception {
        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());

        String refusal = "none";
        try {
            cleanup.run(sender, "essence", new String[] {"30", "0", "abc"});
        } catch (final TranslatableException refused) {
            refusal = refused.getTlKey();
        }
        TestTeardown.settleAsyncWork(server);

        assertEquals("invalidNumber", refusal,
                "the sender typed abc as the homes threshold and the run was not refused: the sweep went ahead with a "
                        + "threshold of 0 and the sender was told " + sender.keys);
        assertFalse(sender.keys.contains("cleaning"),
                "the sender was told 'cleaning' for a homes threshold the command could not read, so a refused run "
                        + "still reads as a run in progress: they were told " + sender.keys);
    }

    /** A sender that keeps the keys it was told rather than the rendered text. */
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
}
