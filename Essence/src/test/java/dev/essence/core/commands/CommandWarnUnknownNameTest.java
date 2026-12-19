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
 * Covers {@code /warn list|clear} on a name no account holds: the lookup failure became an offline stub, so the operator
 * read "no warnings" about an account the server has never had. `/mute` was refused this class in the same night with
 * `playerNeverOnServer`; `/warn` builds the same stub and was not.
 *
 * <p>Driven from the console, which is exempt from the permission gates, so the case reaches the name handling whatever
 * {@code Essence.TESTING} says.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandWarnUnknownNameTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("warnUnknownWorld");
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
    public void clearingAWarningOnANameNoAccountHoldsIsRefused() {
        final Commandwarn command = new Commandwarn();
        command.setEssence(this.ess);
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, console, "warn", new String[]{"clear", "nosuchplayer"}),
                "/warn clear on a name no account holds answered about a stub, so the operator was told a player with "
                        + "no record has no warnings");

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
