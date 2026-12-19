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

/**
 * Covers the named form of {@code tpacancel}: with no request outstanding towards the name given it used to say nothing
 * at all, while the no-argument form refuses with a sentence. A command that answers nothing reads as a command that
 * worked.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandTpacancelTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("tpacancelTestWorld");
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
    public void aNameWithNoRequestOutstandingIsRefused() {
        final PlayerMock sender = this.server.addPlayer("tpacancelSender");
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("tpacancelTarget");
        target.setDisplayName("tpacancelTarget");
        this.ess.getUser(target);

        final Commandtpacancel command = new Commandtpacancel();
        command.setEssence(this.ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "tpacancel", new String[]{"tpacancelTarget"}),
                "/tpacancel Somebody with nothing outstanding said nothing at all, which reads as a cancelled request");

        assertEquals(this.expected("noPendingRequestWith", target.getName()), plain(thrown.getMessage()));
        assertNull(sender.nextMessage(), "the refused /tpacancel still wrote a line to the sender");
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }
}
