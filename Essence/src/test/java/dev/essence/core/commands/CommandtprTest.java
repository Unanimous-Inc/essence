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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins that {@code /tpr} refuses a location whose configured world is not loaded instead of announcing a teleport
 * into another world, and leaves that location's entry alone while it does.
 *
 * <p>The command is where the player is told: {@code RandomTeleport} answers {@code null} for the centre and this
 * command turns that into {@code tprWorldNotLoaded}. The admin-facing log line and the in-memory default centre are
 * pinned by {@code RandomTeleportTest}.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandtprTest {

    private static final String BROKEN_GROUP = "woods";
    private static final String BROKEN_WORLD = "woodsWorld";
    private static final String TPR_YML = "locations:\n"
            + "  " + BROKEN_GROUP + ":\n"
            + "    center:\n"
            + "      world: " + BROKEN_WORLD + "\n"
            + "      world-name: " + BROKEN_WORLD + "\n"
            + "      x: 100.0\n"
            + "      y: 64.0\n"
            + "      z: 100.0\n"
            + "      yaw: 0.0\n"
            + "      pitch: 0.0\n"
            + "    min-range: 10.0\n"
            + "    max-range: 100.0\n";

    private ServerMock server;
    private Essence ess;
    private User user;
    private Commandtpr command;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.server.addSimpleWorld("tprLoadedWorld");
        this.user = this.ess.getUser(this.server.addPlayer("tprUser"));
        this.command = new Commandtpr();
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
        Files.write(this.tprFile().toPath(), TPR_YML.getBytes(StandardCharsets.UTF_8));
        this.ess.getRandomTeleport().reloadConfig();
    }

    @Test
    public void tprRefusesAGroupWhoseWorldIsNotLoaded() throws IOException {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.command.run(this.server, this.user, "tpr", new String[] {BROKEN_GROUP}));

        assertEquals("tprWorldNotLoaded", thrown.getTlKey());
        EssenceConfiguration.flushPendingWrites();
        assertEquals(TPR_YML, this.readTprFile(), "a refused teleport must not rewrite the location it refused");
    }

    private File tprFile() {
        return this.ess.getRandomTeleport().getFile();
    }

    private String readTprFile() throws IOException {
        return new String(Files.readAllBytes(this.tprFile().toPath()), StandardCharsets.UTF_8);
    }
}
