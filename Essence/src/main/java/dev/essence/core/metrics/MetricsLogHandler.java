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
package dev.essence.core.metrics;

import java.util.Locale;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/**
 * Counts SEVERE log records without ever retaining their text.
 *
 * <p>Only the level, the logger name and the exception's class name are
 * inspected, and only a category counter is kept.</p>
 */
public final class MetricsLogHandler extends Handler {

    private final MetricsRegistry registry;

    /**
     * Creates a handler that feeds a registry.
     *
     * @param registry the registry to increment
     */
    public MetricsLogHandler(final MetricsRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void publish(final LogRecord record) {
        if (record == null || !this.isLoggable(record) || record.getLevel().intValue() < Level.SEVERE.intValue()) {
            return;
        }
        this.registry.increment(MetricsCatalog.KEY_ERRORS_TOTAL);
        this.registry.increment(MetricsCatalog.ERROR_CATEGORY_PREFIX + category(record));
    }

    private static String category(final LogRecord record) {
        final StringBuilder source = new StringBuilder();
        if (record.getLoggerName() != null) {
            source.append(record.getLoggerName());
        }
        if (record.getThrown() != null) {
            source.append(' ').append(record.getThrown().getClass().getName());
        }
        final String name = source.toString().toLowerCase(Locale.ENGLISH);
        if (containsAny(name, "storage", "config", "yaml", "sql", "file", "userdata")) {
            return "storage";
        }
        if (containsAny(name, "command", "commande")) {
            return "commands";
        }
        if (containsAny(name, "economy", "vault", "balance")) {
            return "economy";
        }
        if (containsAny(name, "chat", "discord", "xmpp", "mail")) {
            return "chat";
        }
        if (containsAny(name, "hook", "placeholder", "luckperms", "provider")) {
            return "hooks";
        }
        return "other";
    }

    private static boolean containsAny(final String value, final String... needles) {
        for (final String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void flush() {
        // Nothing is buffered.
    }

    @Override
    public void close() {
        // Nothing to release.
    }
}
