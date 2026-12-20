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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /xmppspy} tells the operator when the spy flag cannot be written.
 *
 * <p>{@code UserManager#setUser} now answers whether the file holds what it was handed, but {@code /xmppspy} does not
 * ask: {@code EssenceXMPP#toggleSpy} computes the new flag, hands it to the store and returns it regardless, so a
 * refused write leaves the store as it was while the operator is told "XMPP Spy enabled". The operator believes a
 * player's XMPP traffic is being copied to them and nothing is.</p>
 *
 * <p>The file refusal is a real one: the addon's data folder is made unwritable, so the write fails on disk. Nothing
 * about the store is stubbed, and the case pins both halves - the reply the operator was given, and what the store
 * holds afterwards.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SetxmppSpyRefusedWriteTest {

    private static final String ADDRESS = "spied@example.org";

    private Essence ess;
    private ServerMock server;
    private File dataFolder;

    @BeforeAll
    public void loadServerAndPlugins() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppSpyWorld");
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
    public void aRefusedWriteIsNotAnnouncedAsEnabled() {
        final PlayerMock target = this.server.addPlayer("xmppSpyTarget");
        this.ess.getUser(target);
        final PlayerMock operator = this.server.addPlayer("xmppSpyOperator");
        this.ess.getUser(operator);
        operator.addAttachment(this.ess, "essence.xmppspy", true);

        assertTrue(EssenceXMPP.getInstance().linkAddress(target, ADDRESS),
                "the harness could not link the address this case spies on, so the refusal below would be about the"
                        + " link rather than the spy flag");
        assertFalse(EssenceXMPP.getInstance().getSpyUsers().contains(ADDRESS),
                "the spy flag starts on, so a reply of \"enabled\" below would not be a change this case can read");

        assertTrue(this.dataFolder.setWritable(false),
                "the harness could not make the addon's data folder unwritable, so the write below would succeed and"
                        + " this case would prove nothing about a refusal");

        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(operator, "xmppspy " + target.getName());
        } finally {
            Essence.TESTING = testing;
            this.dataFolder.setWritable(true);
        }

        final String said = ChatColor.stripColor(messages(operator));
        assertFalse(said.contains("XMPP Spy enabled"),
                "the operator was told spy was enabled while the file refused the write: EssenceXMPP#toggleSpy hands"
                        + " the flag to the store and returns it whatever the store answered, so no XMPP traffic is"
                        + " copied to the operator and nothing says so. The operator was told: [" + said + "]");
        assertFalse(EssenceXMPP.getInstance().getSpyUsers().contains(ADDRESS),
                "the store holds a spy flag the write refused, so this case cannot be read as one about a refusal");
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
