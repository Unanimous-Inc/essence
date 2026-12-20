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
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the refusals {@code /settpr} owes an admin who mistypes: a sub-command it does not know is a usage error rather
 * than a success message, and a world name that is not a loaded world is refused instead of being written into
 * {@code tpr.yml}, which is how a group that {@code /tpr} can never use gets created.
 *
 * <p>Each case compares the file before and after, so "nothing was written" is pinned as an unchanged file rather
 * than as a message that may or may not accompany a write.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandsettprTest {

    private static final String WORLD = "settprWorld";
    private static final String GROUP_YML = "locations:\n"
            + "  plains:\n"
            + "    center:\n"
            + "      world: " + WORLD + "\n"
            + "      world-name: " + WORLD + "\n"
            + "      x: 0.0\n"
            + "      y: 64.0\n"
            + "      z: 0.0\n"
            + "      yaw: 0.0\n"
            + "      pitch: 0.0\n";

    private ServerMock server;
    private Essence ess;
    private User user;
    private Commandsettpr command;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        final World world = this.server.addSimpleWorld(WORLD);
        final PlayerMock player = this.server.addPlayer("settprUser");
        player.teleport(new Location(world, 8.0, 64.0, 8.0));
        this.user = this.ess.getUser(player);
        this.command = new Commandsettpr();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTprYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        Files.write(this.tprFile().toPath(), GROUP_YML.getBytes(StandardCharsets.UTF_8));
        this.ess.getRandomTeleport().reloadConfig();
    }

    @Test
    public void unknownSubCommandIsAUsageError() throws IOException {
        final String before = this.readTprFile();

        assertThrows(NotEnoughArgumentsException.class, () -> this.settpr(WORLD, "nonsense", "5"));

        EssenceConfiguration.flushPendingWrites();
        assertEquals(before, this.readTprFile(), "an unknown sub-command must not touch tpr.yml");
    }

    @Test
    public void unknownSubCommandWithoutAValueIsAUsageError() throws IOException {
        final String before = this.readTprFile();

        assertThrows(NotEnoughArgumentsException.class, () -> this.settpr(WORLD, "nonsense"));

        EssenceConfiguration.flushPendingWrites();
        assertEquals(before, this.readTprFile(), "an unknown sub-command must not touch tpr.yml");
    }

    @Test
    public void unknownWorldIsRefused() throws IOException {
        final String before = this.readTprFile();

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.settpr("nowhere", "center"));
        assertEquals("invalidWorld", thrown.getTlKey());

        EssenceConfiguration.flushPendingWrites();
        assertEquals(before, this.readTprFile(), "a group for a world that does not exist must not be written");
    }

    @Test
    public void knownWorldAndSubCommandStillWrite() throws Exception {
        this.settpr(WORLD, "minrange", "12");
        EssenceConfiguration.flushPendingWrites();
        this.ess.getRandomTeleport().reloadConfig();

        assertEquals(12.0d, this.ess.getRandomTeleport().getMinRange(WORLD), 0.0d);
    }

    private void settpr(final String... args) throws Exception {
        this.command.run(this.server, this.user, "settpr", args);
    }

    private File tprFile() {
        return this.ess.getRandomTeleport().getFile();
    }

    private String readTprFile() throws IOException {
        return new String(Files.readAllBytes(this.tprFile().toPath()), StandardCharsets.UTF_8);
    }
}
