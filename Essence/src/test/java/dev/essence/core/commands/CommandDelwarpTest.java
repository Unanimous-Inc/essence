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
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@code /delwarp}'s reply: warp identity is the spelling the store holds, so deleting {@code MARKET} removes
 * the warp stored as {@code market} and must say so with the name the store and {@code /warps} use, not the moderator's
 * capitals.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandDelwarpTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("delwarpTestWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void replyNamesTheSpellingTheStoreHeld() throws Exception {
        this.ess.getWarps().setWarp("market", new Location(this.world, 0.5, 64.0, 0.5));
        assertTrue(new HashSet<>(this.ess.getWarps().getList()).contains("market"),
                "the fixture did not store a warp named market");

        final PlayerMock player = this.server.addPlayer("delwarpSender");
        this.ess.getUser(player);
        this.drain(player);

        final Commanddelwarp command = new Commanddelwarp();
        command.setEssence(this.ess);
        command.run(this.server, new CommandSource(this.ess, player), "delwarp", new String[]{"MARKET"});

        final String said = this.drain(player);
        assertTrue(said.contains(this.expected("deleteWarp", "market")),
                "/delwarp MARKET removed the warp stored as market but did not say so with the stored name. It said: "
                        + said);
        assertFalse(said.contains("MARKET"),
                "/delwarp echoed the spelling the moderator typed, which no listing and no permission node uses. It "
                        + "said: " + said);
        assertFalse(new HashSet<>(this.ess.getWarps().getList()).contains("market"),
                "/delwarp MARKET left the warp in the store");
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
