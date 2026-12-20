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
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * {@code /warp <page>} reads the page as a number and clamps it only at the top ({@code page > maxPages}). A page below
 * the first — the {@code 0} a player types, which matches the digits branch — computes a negative offset and calls
 * {@code subList} with it, so the player gets an internal {@code IndexOutOfBoundsException} instead of page 1. The fix
 * clamps the page into {@code [1, maxPages]}; this case pins the bottom of that range.
 */
public class CommandWarpPageTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        world = server.addSimpleWorld("warpPageWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetWarps() throws Exception {
        for (final String name : new ArrayList<>(ess.getWarps().getList())) {
            ess.getWarps().removeWarp(name);
        }
        ess.getWarps().reloadConfig();
        // One warp is enough: with a single warp maxPages is 1, so a page of 0 still drives the negative offset.
        ess.getWarps().setWarp("market", new Location(world, 10.5, 64.0, -30.5));
    }

    private static Commandwarp command() {
        final Commandwarp command = new Commandwarp();
        command.setEssence(ess);
        return command;
    }

    /** Drives {@code /warp <page>} from the console; a command that has replied ends by throwing NoChargeException. */
    private static void listPage(final String page) throws Exception {
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        try {
            command().run(server, console, "warp", new String[]{page});
        } catch (final NoChargeException replied) {
            // the normal end of a command that has already answered
        }
    }

    @Test
    public void aZeroPageShowsWarpsInsteadOfThrowing() {
        assertDoesNotThrow(() -> listPage("0"),
                "typing /warp 0 threw an internal IndexOutOfBoundsException instead of showing the first page of warps");
    }

    /** The control: a valid page still lists the warps without an error. */
    @Test
    public void aValidPageListsTheWarps() {
        assertDoesNotThrow(() -> listPage("1"),
                "a valid page must list the warps");
    }
}
