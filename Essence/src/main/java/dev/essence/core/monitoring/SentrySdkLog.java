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

import io.sentry.ILogger;
import io.sentry.SentryLevel;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Sends the SDK's own diagnostics to the plugin's logger, and nowhere else.
 *
 * <p>The SDK's default logger writes to {@code System.out}, where an operator cannot filter it. Only warnings and
 * errors are passed on, they arrive at WARNING because a failed delivery is not the plugin failing, and a thrown
 * object is never attached: the brief is one line with the reason, not a stack dump.</p>
 */
final class SentrySdkLog implements ILogger {

    private final Logger logger;

    SentrySdkLog(final Logger logger) {
        this.logger = logger;
    }

    @Override
    public void log(final SentryLevel level, final String message, final Object... args) {
        this.log(level, (Throwable) null, message, args);
    }

    @Override
    public void log(final SentryLevel level, final String message, final Throwable throwable) {
        this.log(level, throwable, message);
    }

    @Override
    public void log(final SentryLevel level, final Throwable throwable, final String message, final Object... args) {
        if (!this.isEnabled(level)) {
            return;
        }
        this.logger.log(Level.WARNING, format(message, args));
    }

    @Override
    public boolean isEnabled(final SentryLevel level) {
        return level != null && level.ordinal() >= SentryLevel.WARNING.ordinal();
    }

    private static String format(final String message, final Object[] args) {
        if (message == null || args == null || args.length == 0) {
            return message;
        }
        try {
            return String.format(message, args);
        } catch (final RuntimeException malformed) {
            return message;
        }
    }
}
