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
 * Pins that the moderation module switch stops the timer's mute-expiry pass, and that the pass still ends a mute
 * while the module is on.
 *
 * <p>{@code EssenceTimer.run()} called {@code User#checkMuteTimeout} for every online player regardless of the
 * {@code moderation} switch, although {@code config.yml} gives the module {@code /mute} and the rest of moderation.
 * The second case keeps the guard honest: with the module on, an expired mute still ends.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModerationModuleOffTimerTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("moderationOffWorld");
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
    public void anExpiredMuteIsNotLiftedByTheTimerWhileTheModerationModuleIsOff() throws Exception {
        this.setModeration(false);

        final PlayerMock player = this.server.addPlayer("moderationOffMuted");
        final User user = this.ess.getUser(player);
        user.setMuted(true);
        user.setMuteTimeout(System.currentTimeMillis() - 60_000L);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }

        this.runTimerPass();

        assertTrue(user.isMuted(),
                "modules.moderation.enabled is false, but the timer's pass lifted an expired mute");
        player.disconnect();
    }

    @Test
    public void anExpiredMuteIsStillLiftedWhileTheModerationModuleIsOn() throws Exception {
        final PlayerMock player = this.server.addPlayer("moderationOnMuted");
        final User user = this.ess.getUser(player);
        user.setMuted(true);
        user.setMuteTimeout(System.currentTimeMillis() - 60_000L);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }

        this.runTimerPass();

        assertFalse(user.isMuted(),
                "with the moderation module on, an expired mute must still end on the timer's pass");
        player.disconnect();
    }

    private void setModeration(final boolean enabled) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.moderation.enabled", enabled);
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
