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
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /balance <player>} without {@code essence.balance.others}: the named form fell through to the sender's
 * own balance, so an operator checking somebody else answered with their own money under a well-formed reply.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandBalanceOthersTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("balanceOthersWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aNamedPlayerIsRefusedWithoutTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("balSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("balTarget");
        this.ess.getUser(target);
        this.drain(sender);

        final Commandbalance command = new Commandbalance();
        command.setEssence(this.ess);

        // TESTING leaves every node unauthorized, which is exactly the sender a named form must not answer for.
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "balance", new String[]{"balTarget"}),
                "/balance Somebody without essence.balance.others answered with the sender's own balance, a "
                        + "well-formed figure about a different account");

        assertEquals(this.expected("noPerm", "essence.balance.others"), plain(thrown.getMessage()));
        assertNull(sender.nextMessage(),
                "the refused /balance still printed a balance, and the one it would print is the sender's own");
    }

    /** The control: with the node the reply names the requested player, not the sender. */
    @Test
    public void aNamedPlayerIsShownWithTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("balSender2");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("balTarget2");
        this.ess.getUser(target);
        sender.addAttachment(this.ess, "essence.balance.others", true);
        this.drain(sender);

        final Commandbalance command = new Commandbalance();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            command.run(this.server, user, "balance", new String[]{"balTarget2"});

            final String message = this.collect(sender);
            assertTrue(message.contains("balTarget2"),
                    "/balance with essence.balance.others did not name the requested player; it answered with the "
                            + "sender's own balance instead. Messages were: " + message);
        } finally {
            Essence.TESTING = true;
        }
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private String collect(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
