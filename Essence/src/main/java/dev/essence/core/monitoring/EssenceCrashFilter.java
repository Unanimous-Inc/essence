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

/**
 * Decides whether a failure is Essence's, which is the only kind this plugin reports.
 *
 * <p>The rule is the operator's: a crash "caused by the plugin" has at least one stack frame in this plugin's own
 * packages. A failure whose whole path runs through another plugin, the server or a shaded library is somebody else's
 * and must not leave the JVM, so it is refused here before anything is queued and refused again by the SDK's
 * {@code beforeSend} hook, which sees the frames the SDK would actually send.</p>
 */
final class EssenceCrashFilter {

    /** The prefix every class of this plugin, its addons and its shaded providers is compiled under. */
    static final String OWN_PACKAGE = "dev.essence.";

    /** A cause chain is walked at most this far: a chain that loops must not hang the reporter. */
    private static final int MAX_CAUSE_DEPTH = 10;

    private EssenceCrashFilter() {
    }

    /**
     * Whether this failure, or one of the failures that caused it, has a frame in this plugin's code.
     *
     * @param failure the failure to judge
     * @return true when Essence appears anywhere in the path that produced it
     */
    static boolean causedByEssence(final Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (hasOwnFrame(current.getStackTrace())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    static boolean hasOwnFrame(final StackTraceElement[] frames) {
        if (frames == null) {
            return false;
        }
        for (final StackTraceElement frame : frames) {
            if (frame != null && frame.getClassName() != null && frame.getClassName().startsWith(OWN_PACKAGE)) {
                return true;
            }
        }
        return false;
    }
}
