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
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /kitreset} finds a kit however its name is typed.
 *
 * <p>{@code kits.yml} is normally written with a capitalised key ({@code Starter:}) while {@code Kits} stores the key
 * lowercased, so the lookup has to normalise the argument the same way {@code /kit} does. The timestamp is read back
 * from the same key {@code /kit} writes, which is what an admin actually checks after a reset.</p>
 */
public class CommandkitresetTest {

    private static final long USED_AT = 1600000000000L;

    private static ServerMock server;
    private static Essence ess;
    private static Commandkitreset command;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        writeKitsYml();
        ess.getKits().reloadConfig();
        assertTrue(ess.getKits().getKitKeys().contains("starter"), "kits.yml was not loaded with a lowercased starter key");
        command = new Commandkitreset();
        command.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    /** The kit name is spelled the way a server owner writes it, not the way {@code Kits} keys it. */
    private static void writeKitsYml() throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  Starter:\n"
            + "    delay: 3600\n"
            + "    items:\n"
            + "    - stone\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        return ess.getUser(player);
    }

    @Test
    public void resetsTheCooldownHoweverTheKitNameIsCased() throws Exception {
        final String[] spellings = {"Starter", "starter", "STARTER"};
        for (int i = 0; i < spellings.length; i++) {
            final User user = newUser("resetter" + i);
            user.setKitTimestamp("starter", USED_AT);
            assertEquals(USED_AT, user.getKitTimestamp("starter"), "the cooldown under test was not set");

            command.run(server, user, "kitreset", new String[]{spellings[i]});

            assertEquals(0L, user.getKitTimestamp("starter"), "/kitreset " + spellings[i] + " left the cooldown in place");
        }
    }

    @Test
    public void consoleResetsAnotherPlayersCooldownHoweverTheKitNameIsCased() throws Exception {
        final PlayerMock target = server.addPlayer("Target");
        final User targetUser = ess.getUser(target);
        targetUser.setKitTimestamp("starter", USED_AT);

        command.run(server, new CommandSource(ess, server.getConsoleSender()), "kitreset",
            new String[]{"STARTER", target.getName()});

        assertEquals(0L, targetUser.getKitTimestamp("starter"), "the console form left the cooldown in place");
    }

    @Test
    public void aKitThatDoesNotExistIsStillReportedAsNotFound() {
        final User user = newUser("unknownkit");

        final TranslatableException failure = assertThrows(TranslatableException.class,
            () -> command.run(server, user, "kitreset", new String[]{"Missing"}));

        assertEquals("kitNotFound", failure.getTlKey());
    }
}
