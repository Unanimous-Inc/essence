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
import dev.essence.core.craftbukkit.SetExpFix;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /exp}'s completion from the console fills the two arguments the command reads there.
 *
 * <p>{@code Commandexp} reads {@code /exp give <player> <amount>}: {@code args[1]} is the player the change applies to
 * and {@code args[2]} is the amount that {@code setExp} parses as a number, or as a level when it ends in {@code l}. A
 * console has no user of its own, so it cannot leave the player out the way a player can. The {@code CommandSource}
 * completion offers the two positions the wrong way round - nothing at all where the player goes, and player names
 * where the amount goes - so a console operator who completes either one is led into the command's own
 * {@code NotEnoughArgumentsException} and reads the usage lines with the experience unchanged.
 *
 * <p>Each case drives the completion the way the server does, through {@code Essence#onTabComplete} with the real
 * console sender and the real {@code PluginCommand}, and the second case then runs the value it was offered through
 * the dispatcher, so the refusal it reports is the command's rather than the case's assumption.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ExpConsoleCompletionTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("expConsoleCompletionWorld");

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

    @Test
    public void thePlayerIsCompletedWhereThePlayerGoes() {
        this.server.addPlayer("expPlayerPositionVictim");
        final List<String> offered = this.completions("give", "exp");
        assertTrue(offered.contains("expPlayerPositionVictim"),
            "/exp offered nothing for the argument the command reads as the player: Commandexp reads args[1] as the"
                + " player for give/set/take, and its CommandSource completion answers only a number there (or an"
                + " empty list), so a console operator completing /exp give is offered nothing to name and has to"
                + " type the player blind. Offered: " + offered);
    }

    @Test
    public void theAmountIsCompletedWhereTheAmountGoes() {
        final PlayerMock victim = this.server.addPlayer("expAmountPositionVictim");
        SetExpFix.setTotalExperience(victim, 120);
        final int before = SetExpFix.getTotalExperience(victim);
        assertTrue(before > 0, "the fixture could not level the victim, so an unchanged total would prove nothing");

        final List<String> offered = this.completions("give", "expAmountPositionVictim", "");
        assertTrue(!offered.isEmpty(),
            "/exp offered nothing at all for the argument after the player, so this case cannot show what a row"
                + " there fills");

        final String picked = offered.get(0);
        this.server.dispatchCommand(this.server.getConsoleSender(), "exp give expAmountPositionVictim " + picked);
        final int after = SetExpFix.getTotalExperience(victim);

        assertTrue(offered.stream().allMatch(ExpConsoleCompletionTest::isAmount),
            "/exp offered player names where the command reads an amount: Commandexp reads args[1] as the player and"
                + " args[2] as the amount setExp parses as a number or a level, so its CommandSource completion"
                + " offers the two positions the wrong way round. A console operator completing"
                + " /exp give expAmountPositionVictim is offered " + offered + ", picks " + picked + ", and the"
                + " command answers its usage lines with the experience still at " + after + " instead of the"
                + " " + before + " it started on plus the amount picked.");
        assertEquals(before + Integer.parseInt(picked), after,
            "the amount /exp offered did not apply: it offered " + offered + " and /exp give picked " + picked
                + ", which left the experience at " + after);
    }

    private List<String> completions(final String... args) {
        final CommandSender console = this.server.getConsoleSender();
        final PluginCommand command = this.server.getPluginCommand("exp");
        assertNotNull(command, "plugin.yml no longer declares /exp, so this case cannot complete it");
        final List<String> completions = this.ess.onTabComplete(console, command, "exp", args);
        assertNotNull(completions, "/exp returned null completions instead of a list");
        return completions;
    }

    private static boolean isAmount(final String suggestion) {
        return suggestion.matches("\\d+l?");
    }
}
