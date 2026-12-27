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
package dev.essence.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the timedranks module switch stops the timer's expiry pass, and that the pass still removes a rank whose
 * time ran out while the module is on.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TimedRanksTimerTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("ranksOffWorld");
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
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

    @AfterEach
    public void restoreConfig() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
        this.ess.reload();
    }

    @Test
    public void aFinishedRankIsNotExpiredByTheTimerWhileTheModuleIsOff() throws Exception {
        this.setTimedRanks(false);
        final PlayerMock holder = this.server.addPlayer("ranksOffHolder");
        this.ess.getTimedRanks().grant(holder.getUniqueId(), "vip", -1L, 0L);

        this.runTimerPass();

        assertFalse(this.ess.getTimedRanks().active(holder.getUniqueId(), Long.MAX_VALUE).isEmpty(),
                "modules.timedranks.enabled is false, but the timer expired a grant");
        holder.disconnect();
    }

    @Test
    public void aFinishedRankIsExpiredWhileTheModuleIsOn() throws Exception {
        final PlayerMock holder = this.server.addPlayer("ranksOnHolder");
        this.ess.getTimedRanks().grant(holder.getUniqueId(), "vip", 1L, System.currentTimeMillis() - 5000L);

        this.runTimerPass();

        assertTrue(this.ess.getTimedRanks().active(holder.getUniqueId(), System.currentTimeMillis()).isEmpty(),
                "with the timedranks module on, a finished rank must still expire on the timer's pass");
        holder.disconnect();
    }

    private void setTimedRanks(final boolean enabled) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.timedranks.enabled", enabled);
        config.save(file);
        this.ess.reload();
    }

    private void runTimerPass() {
        Essence.TESTING = false;
        try {
            new EssenceTimer(this.ess).run();
        } finally {
            Essence.TESTING = true;
        }
    }
}
