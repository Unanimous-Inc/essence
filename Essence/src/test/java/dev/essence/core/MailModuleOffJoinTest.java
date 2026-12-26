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

import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.PlayerJoinEvent;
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

/**
 * Pins that switching the {@code mail} module off stops the inbox notification on join.
 *
 * <p>{@code config.yml} describes the module as "the inbox notifications" as well as {@code /mail}, but
 * {@code EssencePlayerListener.onPlayerJoin} sent {@code noNewMail} or the new-mail notice without asking the module.
 * The case writes {@code modules.mail.enabled: false}, reloads, and fires a join for a player holding
 * {@code essence.mail}: the notification must not arrive.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MailModuleOffJoinTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("mailOffWorld");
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
    public void aJoiningPlayerIsNotNotifiedAboutMailWhileTheMailModuleIsOff() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.mail.enabled", false);
        config.set("notify-no-new-mail", true);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
        this.ess.reload();

        final PlayerMock player = this.server.addPlayer("mailOffJoiner");
        player.addAttachment(this.ess, "essence.mail", true);
        this.ess.getUser(player);
        while (player.nextMessage() != null) {
            // discard whatever the first join queued before the module was switched off
        }

        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(new PlayerJoinEvent(player, ""));
        } finally {
            Essence.TESTING = true;
        }

        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        assertFalse(said.toString().contains("new mail"),
                "modules.mail.enabled is false, but the join notification was still sent: [" + said + "]");
        player.disconnect();
    }
}
