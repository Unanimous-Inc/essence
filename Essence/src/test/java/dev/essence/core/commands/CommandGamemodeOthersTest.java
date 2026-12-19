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
import org.bukkit.GameMode;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /gamemode <mode> <player>} without {@code essence.gamemode.others}: the named form is only taken on the
 * guarded branch, so the name fell through to the sender and the mode was applied to the player who typed it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandGamemodeOthersTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("gamemodeOthersWorld");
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
        final PlayerMock sender = this.server.addPlayer("gmSender");
        sender.setGameMode(GameMode.SURVIVAL);
        final User user = this.ess.getUser(sender);
        final PlayerMock target = this.server.addPlayer("gmTarget");
        target.setGameMode(GameMode.SURVIVAL);
        this.ess.getUser(target);

        final Commandgamemode command = new Commandgamemode();
        command.setEssence(this.ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, user, "gamemode", new String[]{"creative", "gmTarget"}),
                "/gamemode creative Somebody without essence.gamemode.others changed the sender's own mode and left "
                        + "the named player alone");

        assertEquals(this.expected("noPerm", "essence.gamemode.others"), plain(thrown.getMessage()));
        assertEquals(GameMode.SURVIVAL, sender.getGameMode(),
                "a refused /gamemode changed the sender, who is not the player the command was about");
        assertEquals(GameMode.SURVIVAL, target.getGameMode(), "a refused /gamemode changed the named player anyway");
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
