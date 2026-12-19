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
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /essence version} without {@code essence.version}: the node returned without a word, so a player who was
 * refused saw exactly nothing and had no way to tell a permission problem from a broken command.
 *
 * <p>Driven through the dispatcher with only {@code essence.essence} attached, because that parent node is what
 * {@code /essence} asks for before any node is read — the version node's own check is what decides the outcome.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandVersionNodeTest {

    /** The node that only allows using the command at all. */
    private static final String PARENT_NODE = "essence.essence";

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("versionNodeWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerWithoutTheVersionNodeIsToldWhichNode() {
        final PlayerMock player = this.server.addPlayer("versionViewer");
        this.ess.getUser(player);
        final PermissionAttachment attachment = player.addAttachment(this.ess, PARENT_NODE, true);
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            this.server.dispatchCommand(player, "essence version");
        } finally {
            Essence.TESTING = testing;
            attachment.remove();
        }

        final String said = this.drain(player);
        assertTrue(said.contains(this.expected("noPerm", "essence.version")),
                "/essence version without essence.version answered nothing at all, which is indistinguishable from a "
                        + "broken command. It said: " + said);
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return plain(builder.toString());
    }
}
