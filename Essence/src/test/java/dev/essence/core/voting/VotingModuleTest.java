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
import dev.essence.core.placeholders.PlaceholderSupport;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.PlayerJoinEvent;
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
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the built-in vote listener: the token and site checks, the day limit per site, the offline queue and its
 * grant on join, a refused write leaving the record and queue alone, the HTTP listener bound while the module is on,
 * the /vote command and the voting placeholders, and the module toggle switching all of it off.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class VotingModuleTest {

    private static final int FREE_PORT = freePort();

    private ServerMock server;
    private Essence ess;
    private Voting voting;
    private final List<String> commands = new ArrayList<>();
    private final List<PermissionAttachment> attachments = new ArrayList<>();
    private static final List<LogRecord> LOGS = new ArrayList<>();
    private Logger logger;
    private Handler handler;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("voteWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.voting = this.ess.getVoting();
        this.shippedConfig = readFile(configFile());
        this.voting.setCommandRunner(this.commands::add);
        this.logger = Logger.getLogger("Essence");
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                LOGS.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        this.handler.setLevel(Level.ALL);
        this.logger.addHandler(this.handler);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        if (this.logger != null && this.handler != null) {
            this.logger.removeHandler(this.handler);
        }
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetVotingState() throws Exception {
        this.commands.clear();
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        final File votes = new File(this.ess.getDataFolder(), "votes.yml");
        votes.delete();
        this.voting.reloadConfig();
        this.writeConfig(true, FREE_PORT, "secret");
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void aWrongTokenOrUnknownSiteGrantsNothing() {
        final PlayerMock steve = this.server.addPlayer("VoteSteve");

        final Voting.Outcome forbidden = this.voting.handleVote("VoteSteve", "example", "wrong");
        assertEquals(403, forbidden.getStatus(), "a wrong token was not refused with 403");
        assertFalse(forbidden.isGranted(), "a wrong token still granted the vote");

        final Voting.Outcome unknown = this.voting.handleVote("VoteSteve", "nowhere", "secret");
        assertEquals(404, unknown.getStatus(), "an unknown site was not answered 404");
        assertFalse(unknown.isGranted(), "an unknown site still granted the vote");

        assertTrue(this.commands.isEmpty(), "a refused callback still ran a reward command: " + this.commands);
        assertEquals(0, this.voting.get(steve.getUniqueId()).getTotal(), "a refused callback still counted a vote");
    }

    @Test
    public void aVoteGrantsOncePerSitePerDayAndTheNextSiteAgain() {
        final PlayerMock steve = this.server.addPlayer("VoteDaily");

        final Voting.Outcome first = this.voting.handleVote("VoteDaily", "example", "secret");
        assertEquals(200, first.getStatus(), "a valid vote was not answered 200");
        assertTrue(first.isGranted(), "a valid vote did not grant its reward");
        assertEquals(Arrays.asList("give VoteDaily diamond 1", "broadcast VoteDaily voted on example!"),
                this.commands, "the vote did not run the site's reward commands in order");
        assertEquals(1, this.voting.get(steve.getUniqueId()).getTotal(), "the vote was not counted");
        assertEquals(1, this.voting.get(steve.getUniqueId()).getStreak(), "the first vote did not start a streak");

        final Voting.Outcome second = this.voting.handleVote("VoteDaily", "example", "secret");
        assertFalse(second.isGranted(), "a second vote on the same site the same day was granted again");
        assertEquals(2, this.commands.size(), "the second vote the same day ran the reward again");
        assertEquals(1, this.voting.get(steve.getUniqueId()).getTotal(), "the second vote the same day was counted");
    }

    @Test
    public void anOfflineVoteIsQueuedAndGrantedOnJoin() {
        final PlayerMock alice = this.server.addPlayer("VoteAlice");
        final java.util.UUID id = alice.getUniqueId();
        alice.disconnect();

        final Voting.Outcome queued = this.voting.handleVote("VoteAlice", "example", "secret");
        assertTrue(queued.isGranted(), "an offline vote was not recorded as a vote");
        assertEquals(1, this.voting.get(id).getTotal(), "the offline vote was not counted");
        assertEquals(Arrays.asList("example"), this.voting.pendingFor(id), "the offline reward was not queued");
        assertTrue(this.commands.isEmpty(), "an offline vote ran the reward before the player joined");

        this.server.getPluginManager().callEvent(new PlayerJoinEvent(alice, "joined"));
        assertEquals(Arrays.asList("give VoteAlice diamond 1", "broadcast VoteAlice voted on example!"),
                this.commands, "the queued vote did not run its reward when the player joined");
        assertTrue(this.voting.pendingFor(id).isEmpty(), "the queued reward was not cleared after it ran");
    }

    @Test
    public void aRefusedVotesWriteLeavesTheRecordAndQueueAlone() throws Exception {
        final PlayerMock bob = this.server.addPlayer("VoteBob");
        final File votes = new File(this.ess.getDataFolder(), "votes.yml");
        if (!votes.exists()) {
            Files.write(votes.toPath(), "players: {}\n".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(votes.setWritable(false), "could not make votes.yml read-only for the refusal case");
        try {
            final Voting.Outcome refused = this.voting.handleVote("VoteBob", "example", "secret");
            assertEquals(500, refused.getStatus(), "a refused write was not answered 500");
            assertFalse(refused.isGranted(), "a refused write still granted the vote");
            assertEquals(0, this.voting.get(bob.getUniqueId()).getTotal(),
                    "a refused write still counted the vote");
            assertTrue(this.voting.pendingFor(bob.getUniqueId()).isEmpty(),
                    "a refused write still queued the reward");
            assertTrue(this.commands.isEmpty(), "a refused write still ran a reward command");
        } finally {
            votes.setWritable(true);
        }
    }

    @Test
    public void theHttpListenerAnswersTheStatusesAndCountsTheVote() throws Exception {
        assertTrue(this.voting.isListenerRunning(), "the listener did not bind while the voting module is on");
        this.server.addPlayer("HttpVoter");
        assertEquals(403, get("/essence/vote?player=HttpVoter&site=example&token=wrong"));
        assertEquals(404, get("/essence/vote?player=HttpVoter&site=missing&token=secret"));
        assertEquals(200, get("/essence/vote?player=HttpVoter&site=example&token=secret"));
        assertEquals(200, get("/essence/vote?player=HttpVoter&site=example&token=secret"));
        this.server.getScheduler().performTicks(2L);
        assertEquals(2, this.commands.size(),
                "the HTTP vote did not run the site's two reward commands exactly once: " + this.commands);
    }

    @Test
    public void theVoteCommandListsSitesAndTopAndResetsAPlayer() {
        final PlayerMock steve = this.server.addPlayer("VoteCommand");
        final PermissionAttachment attachment = steve.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.vote", true);
        attachment.setPermission("essence.vote.admin", true);
        this.attachments.add(attachment);
        Essence.TESTING = false;
        try {
            this.voting.handleVote("VoteCommand", "example", "secret");
            assertTrue(this.server.dispatchCommand(steve, "vote"));
            final String listed = this.messages(steve);
            assertTrue(listed.contains("https://example.com/vote"),
                    "the /vote reply does not list the configured site link: " + listed);
            assertTrue(listed.contains("Every vote counts once per site per day."),
                    "the /vote reply does not list the reward line: " + listed);

            assertTrue(this.server.dispatchCommand(steve, "vote top"));
            assertTrue(this.messages(steve).contains("VoteCommand"), "the /vote top reply does not list the voter");

            assertTrue(this.server.dispatchCommand(steve, "vote reset VoteCommand"));
            assertEquals(0, this.voting.get(steve.getUniqueId()).getTotal(), "/vote reset did not clear the record");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theVotingPlaceholdersReportTheTotalAndStreak() {
        final PlayerMock steve = this.server.addPlayer("VotePlaceholder");
        this.voting.handleVote("VotePlaceholder", "example", "secret");
        assertEquals("1", PlaceholderSupport.voting(this.ess, steve, "votes_total"));
        assertEquals("1", PlaceholderSupport.voting(this.ess, steve, "votes_streak"));
    }

    @Test
    public void theModuleToggleStopsTheListenerAndTheCommand() {
        this.writeConfig(false, FREE_PORT, "secret");
        assertFalse(this.voting.isListenerRunning(), "the listener stayed bound with the voting module off");
        final PlayerMock steve = this.server.addPlayer("VoteOff");
        final PermissionAttachment attachment = steve.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.vote", true);
        this.attachments.add(attachment);
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(steve, "vote");
            final String said = this.messages(steve);
            assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("disabled"),
                    "a disabled voting module still answered /vote: " + said);
            assertEquals("0", PlaceholderSupport.voting(this.ess, steve, "votes_total"),
                    "the voting placeholder did not read zero while the module is off");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aReloadAppliesANewListenerPortWithoutARestart() {
        final int secondPort = freePort();
        this.writeConfigFile(true, secondPort, "127.0.0.1", "secret");
        this.reloadConfigFile();
        assertTrue(this.voting.isListenerRunning(), "a config.yml reload stopped the voting listener");
        assertEquals(secondPort, this.voting.listenerBoundPort(),
                "a config.yml reload did not rebind the voting listener on the new port");

        final int thirdPort = freePort();
        this.writeConfigFile(true, thirdPort, "127.0.0.1", "secret");
        this.ess.reload();
        assertTrue(this.voting.isListenerRunning(), "a full reload stopped the voting listener");
        assertEquals(thirdPort, this.voting.listenerBoundPort(),
                "a full reload did not rebind the voting listener on the new port");
    }

    @Test
    public void theShippedConfigShipsTheListenerClosed() {
        final YamlConfiguration shipped = YamlConfiguration.loadConfiguration(
                new StringReader(new String(this.shippedConfig, StandardCharsets.UTF_8)));
        assertFalse(shipped.getBoolean("modules.voting.enabled"), "modules.voting.enabled ships off");
        assertFalse(shipped.getBoolean("voting.listener.enabled"), "voting.listener.enabled ships off");
        assertEquals("127.0.0.1", shipped.getString("voting.listener.host"),
                "the shipped listener host is not loopback");
        assertEquals("", shipped.getString("voting.listener.token"), "the shipped listener token is not empty");
    }

    @Test
    public void aPublicHostWithAPlaceholderTokenBindsNothingAndSaysWhy() {
        LOGS.clear();
        this.writeConfig(true, FREE_PORT, "0.0.0.0", "change-me");
        assertFalse(this.voting.isListenerRunning(),
                "the listener bound to a public host with a placeholder token");
        final StringBuilder logged = new StringBuilder();
        for (final LogRecord record : LOGS) {
            logged.append(record.getMessage()).append('\n');
        }
        assertTrue(logged.toString().contains("stays down"),
                "the refusal to bind did not log a reason: " + logged);

        this.writeConfig(true, FREE_PORT, "0.0.0.0", "a-real-secret-token");
        assertTrue(this.voting.isListenerRunning(), "a public host with a real token did not bind");
        this.writeConfig(false, FREE_PORT, "0.0.0.0", "a-real-secret-token");
        assertFalse(this.voting.isListenerRunning(), "the listener stayed bound after the module was switched off");
    }

    private void writeConfig(final boolean moduleOn, final int port, final String host, final String token) {
        this.writeConfigFile(moduleOn, port, host, token);
        this.ess.reload();
    }

    private void writeConfigFile(final boolean moduleOn, final int port, final String host, final String token) {
        try {
            final File file = configFile();
            Files.write(file.toPath(), this.shippedConfig);
            final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            config.set("modules.voting.enabled", moduleOn);
            config.set("voting.listener.enabled", true);
            config.set("voting.listener.host", host);
            config.set("voting.listener.port", port);
            config.set("voting.listener.token", token);
            config.set("voting.reward-lines", Arrays.asList("&7Every vote counts once per site per day."));
            config.set("voting.sites.example.url", "https://example.com/vote");
            config.set("voting.sites.example.commands",
                    Arrays.asList("give {player} diamond 1", "broadcast {player} voted on {site}!"));
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write the voting config for the case", ex);
        }
    }

    private void reloadConfigFile() {
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(1L);
    }

    private void writeConfig(final boolean moduleOn, final int port, final String token) {
        this.writeConfig(moduleOn, port, "127.0.0.1", token);
    }

    private static int get(final String path) throws IOException {
        final URL url = new URL("http://127.0.0.1:" + FREE_PORT + path);
        final HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        try {
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (final IOException ex) {
            throw new AssertionError("could not find a free port for the vote listener case", ex);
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
