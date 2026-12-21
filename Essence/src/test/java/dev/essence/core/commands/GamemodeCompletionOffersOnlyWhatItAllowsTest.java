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
import dev.essence.core.TestTeardown;
import org.bukkit.GameMode;
import org.bukkit.command.PluginCommand;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /gamemode} completes only the modes its own refusal check allows.
 *
 * <p>{@code Commandgamemode#isProhibitedChange} lets a sender set a mode only when they hold
 * {@code essence.gamemode.all} or {@code essence.gamemode.<mode>} — that is the node {@code plugin.yml} sells as "Allows
 * the bearer to change to one gamemode". Tab completion answers the whole {@code STANDARD_OPTIONS} list to everyone who
 * can run the command, so a player holding only one mode's node is offered the other three and then told
 * {@code cantGamemode} when they pick one: a row that cannot work, in the one place where a suggestion is a promise.
 *
 * <p>The case drives the completion the way the server does — {@code Essence#onTabComplete}, which builds a real
 * {@code User} from the real sender and the same {@code PluginCommand} — and then runs the offered value through the
 * dispatcher, so the refusal it quotes is the command's, not the case's assumption. {@code Essence.TESTING} is cleared
 * around both, because the TESTING override makes every authorization fail.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GamemodeCompletionOffersOnlyWhatItAllowsTest {

    private ServerMock server;
    private Essence ess;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("gamemodeCompletionWorld");

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void clearTesting() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void onlyTheModesTheSenderMaySetAreOffered() {
        final PlayerMock player = this.server.addPlayer("gamemodeMiner");
        player.setGameMode(GameMode.SURVIVAL);
        this.attachments.add(player.addAttachment(this.ess, "essence.gamemode", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.gamemode.survival", true));

        final List<String> offered = this.completions(player);
        assertTrue(offered.contains("survival"), "the sender holds essence.gamemode.survival and the completion did not"
                + " offer it, so this case cannot show which rows are offered: " + offered);

        this.dispatch(player, "creative");
        assertEquals(GameMode.SURVIVAL, player.getGameMode(),
                "the sender does not hold essence.gamemode.creative yet /gamemode creative changed their mode, so the"
                        + " value this case calls refused is not refused");
        final String said = this.messages(player);
        assertTrue(said.contains("permission to change to gamemode creative"),
                "the sender does not hold essence.gamemode.creative and /gamemode creative did not tell them so, so"
                        + " this case cannot show what a player who picks that row is told. Said: [" + said + "]");

        assertFalse(offered.contains("creative"), "/gamemode offered this sender a mode the command then refuses:"
                + " Commandgamemode#getTabCompleteOptions answers the whole STANDARD_OPTIONS list to everyone who can run"
                + " the command, while isProhibitedChange allows only essence.gamemode.all or essence.gamemode.<mode>."
                + " A player holding only essence.gamemode.survival tab-completes to [creative, survival, adventure,"
                + " spectator, toggle], picks creative, and is told they may not change to it. Offered: " + offered);
    }

    private List<String> completions(final PlayerMock player) {
        final PluginCommand command = this.server.getPluginCommand("gamemode");
        assertNotNull(command, "plugin.yml no longer declares /gamemode, so these cases cannot complete it");
        final List<String> completions = this.ess.onTabComplete(player, command, "gamemode", new String[] {""});
        assertNotNull(completions, "/gamemode returned null completions instead of a list");
        return completions;
    }

    private void dispatch(final PlayerMock player, final String mode) {
        this.server.dispatchCommand(player, "gamemode " + mode);
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(org.bukkit.ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
