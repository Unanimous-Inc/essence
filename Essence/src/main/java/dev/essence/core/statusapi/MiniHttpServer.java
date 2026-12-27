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

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * The small HTTP/1.1 listener behind the status API: one acceptor thread accepts connections, a bounded pool reads a
 * request and writes the handler's JSON answer, and every connection closes after one exchange.
 *
 * <p>The JDK's own HTTP server lives under {@code com.sun.net.httpserver}, which this codebase does not import, so
 * the few lines a read-only JSON endpoint needs are kept here instead.</p>
 */
final class MiniHttpServer {

    private static final int MAX_REQUEST_LINE = 4096;
    private static final int MAX_HEADERS = 64;
    private static final int SOCKET_TIMEOUT_MILLIS = 5000;

    /**
     * Answers one parsed request.
     */
    interface Handler {

        /**
         * Computes the answer for one request.
         *
         * @param request the parsed request
         * @return the answer to write back
         */
        Response handle(Request request);
    }

    /** One parsed HTTP request: method, path without its query string, and lower-cased header names. */
    static final class Request {

        private final String method;
        private final String path;
        private final Map<String, String> headers;

        Request(final String method, final String path, final Map<String, String> headers) {
            this.method = method;
            this.path = path;
            this.headers = headers;
        }

        String method() {
            return this.method;
        }

        String path() {
            return this.path;
        }

        /**
         * The value of a request header, looked up case-insensitively.
         *
         * @param name the header name
         * @return the value, or null when the header was not sent
         */
        String header(final String name) {
            return this.headers.get(name.toLowerCase(Locale.ROOT));
        }
    }

    /** One response: a status code and a JSON body. */
    static final class Response {

        private final int status;
        private final String body;

        private Response(final int status, final String body) {
            this.status = status;
            this.body = body;
        }

        static Response json(final int status, final String body) {
            return new Response(status, body);
        }

        int status() {
            return this.status;
        }

        String body() {
            return this.body;
        }
    }

    private final String host;
    private final int requestedPort;
    private final Handler handler;
    private final AtomicInteger threadCount = new AtomicInteger();
    private volatile ServerSocket serverSocket;
    private volatile Thread acceptor;
    private volatile ExecutorService workers;
    private volatile boolean running;

    MiniHttpServer(final String host, final int port, final Handler handler) {
        this.host = host;
        this.requestedPort = port;
        this.handler = handler;
    }

    /**
     * Binds the socket and starts accepting; the caller decides whether the bind failure is fatal.
     *
     * @throws IOException when the host or port cannot be bound; the message names the address
     */
    void start() throws IOException {
        final ServerSocket socket = new ServerSocket();
        try {
            socket.bind(new InetSocketAddress(InetAddress.getByName(this.host), this.requestedPort));
        } catch (final IOException ex) {
            socket.close();
            throw new IOException(this.host + ":" + this.requestedPort + ": " + ex.getMessage(), ex);
        }
        this.serverSocket = socket;
        this.running = true;
        this.workers = Executors.newFixedThreadPool(2, runnable -> {
            final Thread thread = new Thread(runnable, "Essence-StatusApi-worker-" + this.threadCount.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        final Thread accept = new Thread(this::acceptLoop, "Essence-StatusApi");
        accept.setDaemon(true);
        this.acceptor = accept;
        accept.start();
    }

    /**
     * Stops accepting, closes the socket and drops the worker threads; safe to call more than once.
     */
    void stop() {
        this.running = false;
        final ServerSocket socket = this.serverSocket;
        this.serverSocket = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (final IOException ignored) {
                // Closing is best-effort; the socket is dropped either way.
            }
        }
        final ExecutorService pool = this.workers;
        this.workers = null;
        if (pool != null) {
            pool.shutdownNow();
            try {
                pool.awaitTermination(1L, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        final Thread accept = this.acceptor;
        this.acceptor = null;
        if (accept != null && accept != Thread.currentThread()) {
            accept.interrupt();
        }
    }

    /**
     * Whether the acceptor is bound and serving.
     *
     * @return true while the socket is open
     */
    boolean isRunning() {
        final ServerSocket socket = this.serverSocket;
        return this.running && socket != null && !socket.isClosed();
    }

    /**
     * The port actually bound, which differs from the configured one when the config asked for 0.
     *
     * @return the bound port, or -1 when the listener is not bound
     */
    int boundPort() {
        final ServerSocket socket = this.serverSocket;
        return socket == null ? -1 : socket.getLocalPort();
    }

    private void acceptLoop() {
        while (this.running) {
            final ServerSocket socket = this.serverSocket;
            if (socket == null) {
                return;
            }
            try {
                final Socket client = socket.accept();
                final ExecutorService pool = this.workers;
                if (pool == null) {
                    closeQuietly(client);
                } else {
                    pool.execute(() -> serve(client));
                }
            } catch (final SocketException closed) {
                if (!this.running) {
                    return;
                }
                // A refused connection (reset, out of descriptors) is not fatal; keep the listener up.
            } catch (final IOException broken) {
                if (this.running) {
                    EssenceLogger.warn("statusapi accept failed: " + broken.getMessage());
                }
            }
        }
    }

    private void serve(final Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(SOCKET_TIMEOUT_MILLIS);
            final Request request = readRequest(socket.getInputStream());
            final Response response;
            if (request == null) {
                response = Response.json(400, "{\"error\":\"bad request\"}");
            } else {
                try {
                    response = this.handler.handle(request);
                } catch (final RuntimeException ex) {
                    EssenceLogger.log(Level.WARNING, "statusapi handler failed: " + ex.getMessage(), ex);
                    write(socket.getOutputStream(), Response.json(500, "{\"error\":\"internal error\"}"));
                    return;
                }
            }
            write(socket.getOutputStream(), response);
        } catch (final IOException dropped) {
            // The client hung up or timed out; there is nobody left to answer.
        }
    }

    private static Request readRequest(final InputStream rawIn) throws IOException {
        final BufferedInputStream in = new BufferedInputStream(rawIn);
        final String requestLine = readLine(in, MAX_REQUEST_LINE);
        if (requestLine == null || requestLine.isEmpty()) {
            return null;
        }
        final String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            return null;
        }
        final String target = parts[1];
        final int queryStart = target.indexOf('?');
        final String path = queryStart < 0 ? target : target.substring(0, queryStart);
        final Map<String, String> headers = new HashMap<>();
        for (int i = 0; i < MAX_HEADERS; i++) {
            final String line = readLine(in, MAX_REQUEST_LINE);
            if (line == null || line.isEmpty()) {
                break;
            }
            final int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
            }
        }
        return new Request(parts[0], path, headers);
    }

    private static String readLine(final InputStream in, final int limit) throws IOException {
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int read = in.read();
        while (read != -1 && read != '\n') {
            if (buffer.size() >= limit) {
                return null;
            }
            if (read != '\r') {
                buffer.write(read);
            }
            read = in.read();
        }
        if (read == -1 && buffer.size() == 0) {
            return null;
        }
        return new String(buffer.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static void write(final OutputStream out, final Response response) throws IOException {
        final byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
        final StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(response.status()).append(' ').append(phrase(response.status())).append("\r\n");
        head.append("Content-Type: application/json; charset=utf-8\r\n");
        head.append("Content-Length: ").append(body.length).append("\r\n");
        head.append("Cache-Control: no-store\r\n");
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String phrase(final int status) {
        switch (status) {
            case 200:
                return "OK";
            case 400:
                return "Bad Request";
            case 401:
                return "Unauthorized";
            case 404:
                return "Not Found";
            case 405:
                return "Method Not Allowed";
            case 500:
                return "Internal Server Error";
            default:
                return "Status";
        }
    }

    private static void closeQuietly(final Socket socket) {
        try {
            socket.close();
        } catch (final IOException ignored) {
            // Nothing to do with a socket already being dropped.
        }
    }

    /**
     * The small logging seam the server writes its refusals through, kept beside the server so the class does not
     * reach into the plugin's logger types and the tests can read the lines on the console.
     */
    static final class EssenceLogger {

        private EssenceLogger() {
        }

        static void warn(final String message) {
            java.util.logging.Logger.getLogger("Essence").warning(message);
        }

        static void log(final Level level, final String message, final Throwable thrown) {
            java.util.logging.Logger.getLogger("Essence").log(level, message, thrown);
        }
    }
}
