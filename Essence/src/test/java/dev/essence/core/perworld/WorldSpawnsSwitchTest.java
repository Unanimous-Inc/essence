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
package dev.essence.core.perworld;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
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
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the {@code spawn-on-join} and {@code spawn-on-respawn} switches in {@code perworld.yml}: both default to true
 * and a reload serves what the file holds.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldSpawnsSwitchTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shipped;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("perworldSwitchWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        try {
            this.shipped = Files.readAllBytes(new File(this.ess.getDataFolder(), "perworld.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped perworld.yml", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @BeforeEach
    public void restoreShippedFile() throws IOException {
        final File file = new File(this.ess.getDataFolder(), "perworld.yml");
        Files.write(file.toPath(), this.shipped);
        this.reload();
    }

    @Test
    public void bothSwitchesDefaultToTrue() {
        assertTrue(this.ess.getWorldSpawns().isSpawnOnJoin(), "spawn-on-join is not true by default");
        assertTrue(this.ess.getWorldSpawns().isSpawnOnRespawn(), "spawn-on-respawn is not true by default");
    }

    @Test
    public void aReloadServesTheSwitchesTheFileHolds() throws IOException {
        this.write("spawn-on-join: false\nspawn-on-respawn: false\nspawns: {}\n");

        assertFalse(this.ess.getWorldSpawns().isSpawnOnJoin(), "perworld.yml's spawn-on-join: false was not served");
        assertFalse(this.ess.getWorldSpawns().isSpawnOnRespawn(),
                "perworld.yml's spawn-on-respawn: false was not served");

        this.write("spawn-on-join: true\nspawn-on-respawn: true\nspawns: {}\n");

        assertTrue(this.ess.getWorldSpawns().isSpawnOnJoin(), "turning spawn-on-join back on was not served");
        assertTrue(this.ess.getWorldSpawns().isSpawnOnRespawn(), "turning spawn-on-respawn back on was not served");
    }

    private void write(final String body) throws IOException {
        Files.write(new File(this.ess.getDataFolder(), "perworld.yml").toPath(),
                body.getBytes(StandardCharsets.UTF_8));
        this.reload();
    }

    private void reload() {
        this.ess.getConfigReload().reload(Collections.singletonList("perworld.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }
}
