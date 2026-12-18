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
package dev.essence.core.monitoring;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * What is wrong with a DSN before it is handed to the SDK, or nothing when it has the shape a DSN has.
 *
 * <p>Sentry's own parser is package-private and its refusal goes to a logger that prints to {@code System.out}, so the
 * shape is checked here and the operator gets one line of ours instead. The DSN itself is never part of the reason:
 * it carries the project key.</p>
 */
final class DsnCheck {

    private DsnCheck() {
    }

    /**
     * The reason a DSN cannot be used.
     *
     * @param dsn the configured value
     * @return a few words naming what is wrong, or null when the DSN is usable
     */
    static String problemWith(final String dsn) {
        final URI uri;
        try {
            uri = new URI(dsn);
        } catch (final URISyntaxException invalid) {
            return "it is not a URL";
        }
        final String scheme = uri.getScheme();
        if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            return "its scheme is not http or https";
        }
        if (uri.getRawUserInfo() == null || uri.getRawUserInfo().isEmpty()) {
            return "it carries no key";
        }
        final String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return "it ends without a project id";
        }
        return null;
    }
}
