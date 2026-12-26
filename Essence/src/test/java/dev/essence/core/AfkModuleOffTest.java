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
import java.lang.reflect.Field;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins that switching the {@code afk} module off stops the automatic away status.
 *
 * <p>{@code config.yml} describes the module as "{@code /afk and the automatic away status}", but
 * {@code EssenceTimer.run()} called {@code User#checkActivity()} on every pass regardless of the switch, so an idle
 * player was still marked away - and still kicked once {@code auto-afk-timeout} passed - with the module off.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AfkModuleOffTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("afkOffWorld");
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
    public void anIdlePlayerIsNotMarkedAwayWhileTheAfkModuleIsOff() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.afk.enabled", false);
        config.set("auto-afk", 30);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
        this.ess.reload();

        final PlayerMock player = this.server.addPlayer("afkOffIdle");
        player.addAttachment(this.ess, "essence.afk.auto", true);
        final User user = this.ess.getUser(player);
        this.lastActivity(user, System.currentTimeMillis() - 600_000L);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }

        Essence.TESTING = false;
        try {
            new EssenceTimer(this.ess).run();
        } finally {
            Essence.TESTING = true;
        }

        assertFalse(user.isAfk(),
                "modules.afk.enabled is false, but the timer's activity pass marked an idle player away");
        player.disconnect();
    }

    private void lastActivity(final User user, final long when) throws Exception {
        final Field field = User.class.getDeclaredField("lastActivity");
        field.setAccessible(true);
        field.setLong(user, when);
    }
}
