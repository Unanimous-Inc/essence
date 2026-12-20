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
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /powertool} answers from the console when the player or item is missing, and the
 * player branch that still attaches a command to the held item.
 *
 * <p>The console form takes a player and an item before the command, so a console invocation with
 * fewer than three arguments has to answer with the console usage. The guard that does so throws a
 * {@link NotEnoughArgumentsException} carrying the {@code powerToolConsoleUsage} line, which the
 * dispatcher renders as usage text; a bare {@code Exception} here reached the console as "That
 * command failed before it could start" plus a stack trace, for what is only a typo.</p>
 */
public class CommandpowertoolTest {

    /** The opening sentence of the {@code internalError} message. */
    private static final String INTERNAL_ERROR_PROSE = "That command failed before it could start";

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // an entity added while the server holds no world lands in a location whose world is null
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);

        // attaching a powertool saves userdata; without the folder, that write fails the plugin.
        final File userdata = new File(ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void consoleWithoutArgumentsAnswersWithTheConsoleUsage() {
        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> runAsConsole());
        assertEquals(I18n.tlLiteral("powerToolConsoleUsage", "powertool"), thrown.getMessage());
    }

    @Test
    public void consoleWithAPlayerButNoItemAnswersWithTheConsoleUsage() {
        final PlayerMock player = addPlayer("powertoolConsoleTarget");

        final NotEnoughArgumentsException thrown = assertThrows(NotEnoughArgumentsException.class,
                () -> runAsConsole(player.getName()));
        assertEquals(I18n.tlLiteral("powerToolConsoleUsage", "powertool"), thrown.getMessage());
    }

    @Test
    public void consoleWithoutArgumentsNeverReachesTheInternalError() {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "powertool"), "the console reaches /powertool");

        final String said = drain(console);
        assertTrue(said.contains("From the console, name the player and the item first"), said);
        assertFalse(said.contains(INTERNAL_ERROR_PROSE), "a missing argument is not a plugin fault: " + said);
    }

    @Test
    public void playerWithAnEmptyHandIsToldTheItemCannotCarryACommand() {
        final PlayerMock player = addPlayer("powertoolEmptyHandTarget");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> runAsPlayer(player, "say", "hello"));
        assertEquals("powerToolAir", thrown.getTlKey());
    }

    /**
     * A tool with no powertool assigned has no {@code r:} entry to offer.
     * {@code User#getPowertool(ItemStack)} answers null for such a tool and the completer iterated it; the guard
     * this case pins keeps the fixed options coming.
     *
     * <p>This case is green at the head before the guard as well: the completer's own
     * {@code catch (Exception ignored)} swallowed the {@link NullPointerException}, so the only difference the
     * guard makes is that no exception is thrown at all. It is here so a later narrowing of that catch cannot turn
     * a keystroke into a command error unnoticed.</p>
     */
    @Test
    public void aToolWithNoPowertoolCompletesWithTheFixedOptionsOnly() {
        final PlayerMock player = addPlayer("powertoolTabTarget");
        player.getInventory().setItemInMainHand(new ItemStack(Material.STONE));
        final User user = ess.getUser(player);

        final List<String> options = command().getTabCompleteOptions(server, user, "powertool", new String[]{"r"});

        assertEquals(Arrays.asList("d:", "c:", "l:"), options,
                "a plain tool's /powertool completion did not offer exactly the fixed options: an unassigned tool "
                        + "used to be iterated as a null list, and the options after it were lost to the catch");
    }

    @Test
    public void playerWithAnItemAttachesTheCommand() throws Exception {
        final PlayerMock player = addPlayer("powertoolAttachTarget");
        final ItemStack stone = new ItemStack(Material.STONE);
        player.getInventory().setItemInMainHand(stone);
        drain(player);

        runAsPlayer(player, "say", "hello");

        final User user = ess.getUser(player);
        assertEquals(1, user.getPowertool(stone).size(), "the command must be attached to the held item");
        assertEquals("say hello", user.getPowertool(stone).get(0));
        assertTrue(drain(player).contains("command assigned to"), "the sender is told what was attached");
    }

    private static PlayerMock addPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player);
        return player;
    }

    private static Commandpowertool command() {
        final Commandpowertool command = new Commandpowertool();
        command.setEssence(ess);
        return command;
    }

    private static void runAsConsole(final String... args) throws Exception {
        command().run(server, new CommandSource(ess, server.getConsoleSender()), "powertool", args);
    }

    private static void runAsPlayer(final PlayerMock player, final String... args) throws Exception {
        final User user = ess.getUser(player);
        command().run(server, user, "powertool", args);
    }

    private static String drain(final MessageTarget target) {
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = target.nextMessage();
        }
        return said.toString();
    }
}
