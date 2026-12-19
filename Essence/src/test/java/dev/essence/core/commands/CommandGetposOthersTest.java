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
import org.bukkit.Location;
import org.bukkit.World;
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
 * Covers {@code /getpos <player>} without {@code essence.getpos.others}: the command printed the **sender's** own
 * coordinates under the name the moderator typed. That is worse than a missing refusal, because the answer is
 * well-formed, plausible and about somebody else — an operator checking a grief report believes what it says.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandGetposOthersTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("getposOthersWorld");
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
    public void aNamedPlayerIsRefusedWithoutTheOthersNode() throws Exception {
        final PlayerMock sender = this.server.addPlayer("gpSender");
        sender.teleport(new Location(this.world, 10.5, 64.0, 10.5));
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("gpTarget");
        target.teleport(new Location(this.world, 200.5, 64.0, 200.5));
        this.ess.getUser(target);
        this.drain(sender);

        final Commandgetpos command = new Commandgetpos();
        command.setEssence(this.ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "getpos", new String[]{"gpTarget"}),
                "/getpos Somebody without essence.getpos.others answered with the sender's own coordinates under the "
                        + "name that was typed, which is a wrong answer rather than a refusal");

        assertEquals(this.expected("noPerm", "essence.getpos.others"), plain(thrown.getMessage()));
        assertNull(sender.nextMessage(),
                "the refused /getpos still printed coordinates, and the ones it would have printed are the sender's");
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /** The text without its colour codes, so a comparison covers wording rather than formatting. */
    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
