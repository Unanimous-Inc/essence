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
package dev.essence.core.statusapi;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.ServerSocket;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the status API sampling schedule against a config reload: changing {@code statusapi.sample-seconds} restarts the
 * sampling task at the new period instead of keeping the one it was started with. A separate class keeps the samples
 * this case records out of the sparkline assertions in {@link StatusApiModuleTest}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class StatusApiSamplingReloadTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void changingSampleSecondsOnReloadReschedulesTheSamplingTask() throws Exception {
        final int port = this.freePort();
        this.writeConfig(port, 1);
        this.ess.reload();
        this.server.getScheduler().performTicks(20L);
        final int before = this.sampleCount();
        assertEquals(1, before, "the one-second sampling period did not record one TPS sample");

        this.writeConfig(port, 5);
        this.ess.reload();
        this.server.getScheduler().performTicks(21L);
        assertEquals(before, this.sampleCount(),
                "the sparkline kept sampling on the old one-second period after reload set five seconds");
    }

    private void writeConfig(final int port, final int sampleSeconds) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.statusapi.enabled", true);
        config.set("statusapi.host", "127.0.0.1");
        config.set("statusapi.port", port);
        config.set("statusapi.sample-seconds", sampleSeconds);
        config.set("statusapi.token", "");
        config.save(file);
    }

    private int sampleCount() throws Exception {
        final Field field = StatusApi.class.getDeclaredField("sparkline");
        field.setAccessible(true);
        final Sparkline sparkline = (Sparkline) field.get(this.ess.getStatusApi());
        return sparkline.samples().size();
    }

    private int freePort() throws IOException {
        try (ServerSocket probe = new ServerSocket(0)) {
            return probe.getLocalPort();
        }
    }
}
