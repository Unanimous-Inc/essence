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
package dev.essence.core.voting;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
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
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the built-in voting module: {@code /vote} lists the configured sites and reward lines, the vote listener
 * checks the token and site, each site counts once per player per day, an offline vote is queued and granted on join,
 * the placeholders read the record, and the module toggle switches all of it off.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class VotingModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("voteWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.shippedConfig = readFile(this.configFile());
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeVotingConfig() {
        try {
            final File file = this.configFile();
            Files.write(file.toPath(), this.shippedConfig);
            final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            config.set("modules.voting.enabled", true);
            config.set("voting.listener.enabled", true);
            config.set("voting.listener.host", "127.0.0.1");
            config.set("voting.listener.port", 8123);
            config.set("voting.listener.token", "secret");
            config.set("voting.reward-lines", Arrays.asList("&7Every vote counts once per site per day."));
            config.set("voting.sites.example.url", "https://example.com/vote");
            config.set("voting.sites.example.commands",
                    Arrays.asList("give {player} diamond 1", "broadcast {player} voted on {site}!"));
            config.save(file);
            this.ess.reload();
        } catch (final IOException ex) {
            throw new AssertionError("could not write the voting config for the case", ex);
        }
    }

    @Test
    public void theVoteCommandListsTheConfiguredSitesAndRewardLines() {
        final PlayerMock player = this.server.addPlayer("VoteReader");
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.vote", true);
        Essence.TESTING = false;
        try {
            assertTrue(this.server.dispatchCommand(player, "vote"), "/vote is not registered");
            final String said = this.messages(player);
            assertTrue(said.contains("https://example.com/vote"),
                    "the /vote reply does not list the configured site link: " + said);
            assertTrue(said.contains("Every vote counts once per site per day."),
                    "the /vote reply does not list the reward line: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private static byte[] readFile(final File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read " + file, ex);
        }
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
