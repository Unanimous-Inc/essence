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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the status API module: {@code modules.statusapi.enabled} opens a loopback HTTP listener that answers
 * {@code /status} with TPS, online count, max players and uptime, {@code /players} with the names and their count,
 * and {@code /status/sparkline} with the recorded TPS samples oldest first; a configured bearer token refuses every
 * route without it; and with the module off no listener is opened on a public bind.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class StatusApiModuleTest {

    private ServerMock server;
    private Essence ess;
    private String shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = this.readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        for (final PlayerMock player : new java.util.ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        this.restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void statusJsonCarriesTpsOnlineMaxPlayersAndUptime() throws Exception {
        this.writeStatusConfig("127.0.0.1", this.freePort(), "", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertTrue(api.isRunning(), "modules.statusapi.enabled did not start the listener");
        this.server.addPlayer("status_one");
        this.server.addPlayer("status_two");

        final HttpReply reply = this.get(api.getBoundPort(), "/status", null);
        assertEquals(200, reply.status(), "GET /status was not answered 200: [" + reply.body() + "]");
        assertTrue(reply.body().startsWith("{") && reply.body().endsWith("}"),
                "GET /status did not answer one JSON object: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"tps\":"),
                "GET /status did not carry a tps field: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"online\":2"),
                "GET /status did not name the two online players: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"maxPlayers\":" + this.server.getMaxPlayers()),
                "GET /status did not carry the server maximum: [" + reply.body() + "]");
        assertTrue(reply.body().matches(".*\"uptimeSeconds\":[0-9]+.*"),
                "GET /status did not carry a whole uptime in seconds: [" + reply.body() + "]");
    }

    @Test
    public void playersListsTheOnlineNamesAndTheirCount() throws Exception {
        this.writeStatusConfig("127.0.0.1", this.freePort(), "", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        this.server.addPlayer("status_alice");
        this.server.addPlayer("status_bob");

        final HttpReply reply = this.get(api.getBoundPort(), "/players", null);
        assertEquals(200, reply.status(), "GET /players was not answered 200: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"count\":2"),
                "GET /players did not count both players: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"status_alice\"") && reply.body().contains("\"status_bob\""),
                "GET /players did not list both names: [" + reply.body() + "]");
    }

    @Test
    public void aConfiguredBearerTokenRefusesEveryRouteWithoutIt() throws Exception {
        this.writeStatusConfig("127.0.0.1", this.freePort(), "s3cret-token", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertTrue(api.isRunning(), "the listener did not start with a token configured");

        final HttpReply missing = this.get(api.getBoundPort(), "/status", null);
        assertEquals(401, missing.status(), "GET /status without a token was not refused: [" + missing.body() + "]");
        assertTrue(missing.body().contains("unauthorized"),
                "the refusal did not say the request was unauthorized: [" + missing.body() + "]");
        final HttpReply wrong = this.get(api.getBoundPort(), "/players", "Bearer not-the-token");
        assertEquals(401, wrong.status(), "GET /players with a wrong token was not refused: [" + wrong.body() + "]");
        final HttpReply right = this.get(api.getBoundPort(), "/status", "Bearer s3cret-token");
        assertEquals(200, right.status(), "GET /status with the right token was refused: [" + right.body() + "]");
    }

    @Test
    public void sparklineReturnsTheRecordedSamplesOldestFirst() throws Exception {
        this.writeStatusConfig("127.0.0.1", this.freePort(), "", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertTrue(api.isRunning(), "the listener did not start");

        api.recordTpsSample(19.5D);
        api.recordTpsSample(12.25D);
        api.recordTpsSample(20.0D);
        final HttpReply reply = this.get(api.getBoundPort(), "/status/sparkline", null);
        assertEquals(200, reply.status(), "GET /status/sparkline was not answered 200: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"samples\":[19.50,12.25,20.00]"),
                "GET /status/sparkline did not return the samples oldest first: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"capacity\":60"),
                "GET /status/sparkline did not name the ring buffer capacity: [" + reply.body() + "]");
    }

    @Test
    public void moduleOffDoesNotOpenThePublicBind() throws Exception {
        final int port = this.freePort();
        this.writeStatusConfig("0.0.0.0", port, "", false);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertFalse(api.isRunning(), "the listener started although modules.statusapi.enabled is false");

        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress("0.0.0.0", port));
            assertTrue(probe.isBound(), "the probe bind did not take the port the module left alone");
        }
    }

    @Test
    public void switchingTheModuleOffOnReloadStopsTheListenerAndBackOnRestartsIt() throws Exception {
        final int firstPort = this.freePort();
        this.writeStatusConfig("127.0.0.1", firstPort, "", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertTrue(api.isRunning(), "the listener did not start on reload");
        assertEquals(200, this.get(api.getBoundPort(), "/status", null).status(), "the started listener did not answer");

        this.writeStatusConfig("127.0.0.1", firstPort, "", false);
        this.ess.reload();
        assertFalse(this.ess.getStatusApi().isRunning(), "a reload with the module off left the listener running");

        final int secondPort = this.freePort();
        this.writeStatusConfig("127.0.0.1", secondPort, "", true);
        this.ess.reload();
        final StatusApi restarted = this.ess.getStatusApi();
        assertTrue(restarted.isRunning(), "a reload with the module back on did not restart the listener");
        assertEquals(secondPort, restarted.getBoundPort(), "the restarted listener did not take the new port");
        assertEquals(200, this.get(secondPort, "/status", null).status(), "the restarted listener did not answer");
    }

    @Test
    public void aConfigFileReloadRebindsTheListenerOnTheNewPort() throws Exception {
        final int firstPort = this.freePort();
        final int secondPort = this.freePort();
        this.writeStatusConfig("127.0.0.1", firstPort, "", true);
        this.ess.reload();
        assertTrue(this.ess.getStatusApi().isRunning(), "the listener did not start on the first reload");

        this.writeStatusConfig("127.0.0.1", secondPort, "", true);
        this.reloadConfigFile();
        assertEquals(secondPort, this.ess.getStatusApi().getBoundPort(),
                "a config.yml reload did not rebind the status listener on the new port");
    }

    @Test
    public void changingSampleSecondsOnReloadReschedulesTheSamplingTask() throws Exception {
        final int port = this.freePort();
        this.writeStatusConfig("127.0.0.1", port, "", true);
        this.writeSampleSeconds(1);
        this.ess.reload();
        this.server.getScheduler().performTicks(20L);
        final int before = this.sampleCount(port);
        assertTrue(before >= 1, "the one-second sampling period recorded no TPS sample");

        this.writeSampleSeconds(5);
        this.ess.reload();
        this.server.getScheduler().performTicks(21L);
        assertEquals(before, this.sampleCount(port),
                "the sparkline kept sampling on the old one-second period after reload set five seconds");
    }

    @Test
    public void unknownPathsAnswer404AndNonGetMethodsAnswer405() throws Exception {
        this.writeStatusConfig("127.0.0.1", this.freePort(), "", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertTrue(api.isRunning(), "the listener did not start");

        final HttpReply missing = this.get(api.getBoundPort(), "/does-not-exist", null);
        assertEquals(404, missing.status(), "an unknown path was not answered 404: [" + missing.body() + "]");
        assertTrue(missing.body().contains("not found"),
                "the 404 body did not say the path was not found: [" + missing.body() + "]");
        final HttpReply post = this.request(api.getBoundPort(), "POST /status HTTP/1.1", null);
        assertEquals(405, post.status(), "a POST to /status was not answered 405: [" + post.body() + "]");
    }

    @Test
    public void aReloadWithASmallerCapacityKeepsTheNewestSamples() throws Exception {
        this.writeStatusConfig("127.0.0.1", this.freePort(), "", true);
        this.ess.reload();
        final StatusApi api = this.ess.getStatusApi();
        assertTrue(api.isRunning(), "the listener did not start");
        for (final double sample : new double[] {18.0D, 17.5D, 16.0D, 15.25D, 19.0D}) {
            api.recordTpsSample(sample);
        }

        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("statusapi.sparkline-capacity", 3);
        config.save(file);
        this.ess.reload();
        final StatusApi reloaded = this.ess.getStatusApi();
        assertTrue(reloaded.isRunning(), "the listener did not restart on the reload");
        final HttpReply reply = this.get(reloaded.getBoundPort(), "/status/sparkline", null);
        assertEquals(200, reply.status(), "GET /status/sparkline was not answered 200: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"capacity\":3"),
                "the reloaded capacity was not applied: [" + reply.body() + "]");
        assertTrue(reply.body().contains("\"samples\":[16.00,15.25,19.00]"),
                "the reloaded ring buffer did not keep the newest samples: [" + reply.body() + "]");
    }

    private HttpReply get(final int port, final String path, final String authorization) throws IOException {
        return this.request(port, "GET " + path + " HTTP/1.1", authorization);
    }

    private HttpReply request(final int port, final String requestLine, final String authorization)
            throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(3000);
            final OutputStream out = socket.getOutputStream();
            final StringBuilder request = new StringBuilder();
            request.append(requestLine).append("\r\n");
            request.append("Host: 127.0.0.1\r\n");
            if (authorization != null) {
                request.append("Authorization: ").append(authorization).append("\r\n");
            }
            request.append("Connection: close\r\n\r\n");
            out.write(request.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();

            final InputStream in = socket.getInputStream();
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            final byte[] chunk = new byte[1024];
            int read = in.read(chunk);
            while (read != -1) {
                buffer.write(chunk, 0, read);
                read = in.read(chunk);
            }
            final String raw = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            final int split = raw.indexOf("\r\n\r\n");
            final String head = split < 0 ? raw : raw.substring(0, split);
            final String body = split < 0 ? "" : raw.substring(split + 4);
            final String[] statusLine = head.split("\r\n")[0].split(" ");
            final int status = statusLine.length > 1 ? Integer.parseInt(statusLine[1]) : -1;
            return new HttpReply(status, body);
        }
    }

    private int freePort() throws IOException {
        try (ServerSocket probe = new ServerSocket(0)) {
            return probe.getLocalPort();
        }
    }

    private void reloadConfigFile() {
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(1L);
    }

    private void writeSampleSeconds(final int seconds) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("statusapi.sample-seconds", seconds);
        config.save(file);
    }

    private int sampleCount(final int port) throws Exception {
        final HttpReply reply = this.get(port, "/status/sparkline", null);
        assertEquals(200, reply.status(), "GET /status/sparkline was not answered 200: [" + reply.body() + "]");
        final String prefix = "\"samples\":[";
        final int start = reply.body().indexOf(prefix);
        assertTrue(start >= 0, "the sparkline body carried no samples array: [" + reply.body() + "]");
        final int end = reply.body().indexOf(']', start);
        final String inside = reply.body().substring(start + prefix.length(), end).trim();
        return inside.isEmpty() ? 0 : inside.split(",").length;
    }

    private void writeStatusConfig(final String host, final int port, final String token, final boolean enabled)
            throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.statusapi.enabled", enabled);
        config.set("statusapi.host", host);
        config.set("statusapi.port", port);
        config.set("statusapi.token", token);
        config.save(file);
    }

    private String readConfigFile() {
        try {
            return new String(Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath()),
                    StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(),
                    this.shippedConfig.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private static final class HttpReply {

        private final int status;
        private final String body;

        HttpReply(final int status, final String body) {
            this.status = status;
            this.body = body;
        }

        int status() {
            return this.status;
        }

        String body() {
            return this.body;
        }
    }
}
