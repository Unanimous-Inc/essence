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
package dev.essence.core.xmpp;

import dev.essence.core.Essence;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /setxmpp} tells a player when the address cannot be written.
 *
 * <p>{@code UserManager#setUser} writes through {@link dev.essence.core.config.EssenceConfiguration#save()}, which hands
 * the bytes to a write queue that only logs a refusal, and then calls {@code reloadConfig()}, which re-reads the file:
 * so a refused write leaves the store exactly as it was and {@code Commandsetxmpp} still answers "XMPP address set to
 * …". The player walks away believing the address is linked while {@code getUserByAddress} keeps answering null — which
 * is the state the incoming-message path then reports as an unlinked address.</p>
 *
 * <p>The file refusal is a real one: the addon's data folder is made unwritable, so the write the queued save attempts
 * fails on disk. Nothing about the store is stubbed. {@code Essence.TESTING} is cleared around the dispatch because the
 * TESTING override makes every authorization fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SetxmppRefusedWriteTest {

    private static final String ADDRESS = "stranger@example.org";

    private Essence ess;
    private ServerMock server;
    private File dataFolder;

    @BeforeAll
    public void loadServerAndPlugins() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        final EssenceXMPP addon = MockBukkit.load(EssenceXMPP.class);
        this.dataFolder = addon.getDataFolder();
    }

    @AfterAll
    public void unloadServerAndPlugins() {
        if (this.dataFolder != null) {
            this.dataFolder.setWritable(true);
        }
        Essence.TESTING = true;
        try {
            XmppTestTeardown.settleAsyncWork(this.server);
        } finally {
            // Unmock even when the settle fails: a class that leaked work has to fail for itself, and an
            // unmock skipped here leaves the mock standing so the next class dies on "Already mocking" and
            // blames a class that did nothing wrong.
            MockBukkit.unmock();
        }
        Essence.TESTING = false;
    }

    @Test
    public void aRefusedWriteIsNotAnnouncedAsALink() {
        final PlayerMock player = this.server.addPlayer("xmppRefusedWrite");
        this.ess.getUser(player);
        player.addAttachment(this.ess, "essence.setxmpp", true);

        assertTrue(this.dataFolder.setWritable(false),
                "the harness could not make the addon's data folder unwritable, so the write below would succeed and"
                        + " this case would prove nothing about a refusal");

        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, "setxmpp " + ADDRESS);
        } finally {
            Essence.TESTING = testing;
            this.dataFolder.setWritable(true);
        }

        final String said = ChatColor.stripColor(messages(player));
        assertFalse(said.contains("XMPP address set to"),
                "the player was told the address was set while the file refused the write: UserManager#setUser hands"
                        + " the bytes to a queue that only logs, then reloads the file, so the store does not hold the"
                        + " address and every incoming message from it is still answered as unlinked. The player was"
                        + " told: [" + said + "]");
        assertNull(EssenceXMPP.getInstance().getAddress(player),
                "the store holds an address the write refused, so the announcement above is not the defect under test"
                        + " and this case cannot be read as one");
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
}
