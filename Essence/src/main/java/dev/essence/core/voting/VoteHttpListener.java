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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import dev.essence.core.Essence;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * The embedded vote listener: binds the host and port from {@code voting.listener} and answers
 * {@code GET /essence/vote?player=<name>&site=<site>&token=<token>} with the status the store's check returned.
 */
final class VoteHttpListener {

    /** The one path the listener answers; anything else is a 404. */
    static final String PATH = "/essence/vote";

    private final Voting voting;
    private HttpServer server;
    private ExecutorService executor;
    private String boundHost;
    private int boundPort;

    VoteHttpListener(final Voting voting) {
        this.voting = voting;
    }

    /**
     * Binds the configured host and port, or leaves the listener stopped when the bind fails.
     *
     * @return whether the listener is bound
     */
    synchronized boolean start() {
        final String host = this.voting.listenerHost();
        final int port = this.voting.listenerPort();
        if (this.server != null) {
            if (host != null && host.equals(this.boundHost) && port == this.boundPort) {
                return true;
            }
            stop();
        }
        try {
            final InetSocketAddress address = new InetSocketAddress(host, port);
            final HttpServer created = HttpServer.create(address, 0);
            created.createContext(PATH, this::handle);
            this.executor = Executors.newSingleThreadExecutor(runnable -> {
                final Thread thread = new Thread(runnable, "essence-voting");
                thread.setDaemon(true);
                return thread;
            });
            created.setExecutor(this.executor);
            created.start();
            this.server = created;
            this.boundHost = host;
            this.boundPort = port;
            return true;
        } catch (final IOException | RuntimeException failed) {
            Essence.getWrappedLogger().log(Level.WARNING, "the vote listener could not bind "
                    + host + ":" + port + ": " + failed.getMessage(), failed);
            this.stop();
            return false;
        }
    }

    /** Stops the listener and frees its port. */
    synchronized void stop() {
        if (this.server != null) {
            this.server.stop(0);
            this.server = null;
        }
        if (this.executor != null) {
            this.executor.shutdownNow();
            this.executor = null;
        }
        this.boundHost = null;
        this.boundPort = 0;
    }

    boolean isRunning() {
        return this.server != null;
    }

    int port() {
        return this.server == null ? -1 : this.server.getAddress().getPort();
    }

    private void handle(final HttpExchange exchange) throws IOException {
        try {
            if (!PATH.equals(exchange.getRequestURI().getPath())) {
                respond(exchange, 404, "not found");
                return;
            }
            final Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            final Voting.Outcome outcome = this.voting.handleVote(query.get("player"), query.get("site"),
                    query.get("token"));
            respond(exchange, outcome.getStatus(), outcome.getMessage());
        } catch (final RuntimeException failed) {
            Essence.getWrappedLogger().log(Level.WARNING, "a vote callback failed: " + failed.getMessage(), failed);
            respond(exchange, 500, "vote callback failed");
        } finally {
            exchange.close();
        }
    }

    private static void respond(final HttpExchange exchange, final int status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static Map<String, String> parseQuery(final String raw) {
        final Map<String, String> values = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return values;
        }
        for (final String pair : raw.split("&")) {
            final int split = pair.indexOf('=');
            final String key = split < 0 ? pair : pair.substring(0, split);
            final String value = split < 0 ? "" : pair.substring(split + 1);
            values.put(decode(key), decode(value));
        }
        return values;
    }

    private static String decode(final String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8.name());
        } catch (final IOException | IllegalArgumentException notDecodable) {
            return text;
        }
    }
}
