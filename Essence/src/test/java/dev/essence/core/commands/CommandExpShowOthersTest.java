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
import dev.essence.core.craftbukkit.SetExpFix;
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
 * Covers {@code /exp show <player>} without {@code essence.exp.others}: the named form fell through to the sender and
 * printed **their own** experience under the name that was typed. A well-formed reply about somebody else's account is
 * worse than a missing refusal, because an operator believes what it says.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandExpShowOthersTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("expShowWorld");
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
        final PlayerMock sender = this.server.addPlayer("expShowSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("expShowTarget");
        this.ess.getUser(target);
        SetExpFix.setTotalExperience(sender, 1000);
        this.drain(sender);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        // SHOW carries no sub-permission gate, so it reaches its branch under TESTING; only essence.exp.others is absent.
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "exp", new String[]{"show", "expShowTarget"}),
                "/exp show Somebody without essence.exp.others answered with the sender's own experience under the "
                        + "name that was typed");

        assertEquals(this.expected("noPerm", "essence.exp.others"), plain(thrown.getMessage()));
        assertNull(sender.nextMessage(),
                "the refused /exp show still printed experience, and the experience it printed was the sender's own");
    }

    /** The control: with the node the reply names the requested player. */
    @Test
    public void aNamedPlayerIsShownWithTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("expShowSender2");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("expShowTarget2");
        this.ess.getUser(target);
        SetExpFix.setTotalExperience(target, 30);
        sender.addAttachment(this.ess, "essence.exp.others", true);
        this.drain(sender);

        final Commandexp command = new Commandexp();
        command.setEssence(this.ess);

        Essence.TESTING = false;
        try {
            command.run(this.server, user, "exp", new String[]{"show", "expShowTarget2"});

            final String message = this.collect(sender);
            assertTrue(message.contains("expShowTarget2"),
                    "/exp show with essence.exp.others did not name the requested player; it answered for the sender "
                            + "instead. Messages were: " + message);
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
