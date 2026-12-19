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
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /mute} on a name no account holds: the lookup failure became an offline stub, the stub was silenced, and
 * the sender read both "has never joined this server" and "muted" in the same breath — so the mute was stored against a
 * UUID derived from a name that never played, and a later {@code /seen} of that name reported a mute for an account the
 * server does not have.
 *
 * <p>Driven from the console, which is what makes the case reach the guard at all: {@code Essence.TESTING} answers
 * false for every node, and an operator would be exempt from {@code essence.mute.exempt} in a way a console sender is
 * not.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandMuteUnknownNameTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("muteUnknownWorld");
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
    public void aNameNoAccountHoldsIsRefusedBeforeAnythingIsMuted() {
        final Commandmute command = new Commandmute();
        command.setEssence(this.ess);
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, console, "mute", new String[]{"nosuchplayer"}),
                "/mute on a name no account holds silenced a stub, so the sender was told a player was muted and the "
                        + "store now carries a mute for an account the server does not have");

        assertEquals(this.expected("playerNeverOnServer", "nosuchplayer"), plain(thrown.getMessage()));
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
