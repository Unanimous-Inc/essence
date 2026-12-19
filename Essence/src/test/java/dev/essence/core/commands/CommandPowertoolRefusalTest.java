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
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /powertool} answers "attached" and the tool fires that command on every click until the next restart, so the
 * answer is a claim about a state. A refusal that prints <em>attached</em> and then an error is still the phantom: the
 * player believes the tool is on until they click.
 *
 * <p>The store now refuses a write it cannot keep (#442), and this case pins the other half — that no message claiming
 * the state is sent before the state is durable. The sender records the keys it was told, so the case can assert what
 * was never said as well as what was.</p>
 */
public class CommandPowertoolRefusalTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("powertoolRefusalWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aRefusedAttachDoesNotClaimTheToolWasAttached() throws Exception {
        final PlayerMock player = server.addPlayer("powertoolRefusedClaim");
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save to land at " + userFile(user));
        user.cleanup();
        // The enable flag has its own write, and this case is about the attach: let it land first so the refusal below
        // is the attach's.
        user.setPowerToolsEnabled(true);
        assertTrue(user.arePowerToolsEnabled(), "the fixture could not enable power tools, so nothing here is the attach");

        final File file = userFile(user);
        replaceWithDirectory(file);
        final RecordingSource sender = new RecordingSource(ess, server.getConsoleSender());
        String refusal = "none";
        try {
            final Commandpowertool tool = new Commandpowertool();
            tool.setEssence(ess);
            tool.powertool(sender, user, new ItemStack(Material.DIAMOND_SWORD), "/op {player}");
        } catch (final TranslatableException refused) {
            refusal = refused.getTlKey();
        } finally {
            restoreFile(file);
        }

        assertFalse(sender.keys.contains("powerToolAttach"),
                "the player was told the command was attached before the write that would keep it was refused: they "
                        + "believe the tool is on until they click. They were told " + sender.keys);
        assertEquals("errorWithMessage", refusal,
                "the refused attach was not answered with the refusal the command already uses for a store that will "
                        + "not take the write; the sender was told " + sender.keys);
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
