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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the rule that decides whether a failure is Essence's: at least one frame in this plugin's own code, on the
 * failure itself or on something that caused it.
 *
 * <p>No server and no client is involved, so this runs as a plain unit test: the frames are written by hand, which is
 * the only way to describe a stack that was raised inside another plugin without that plugin being present.</p>
 */
public class EssenceCrashFilterTest {

    private static StackTraceElement frame(final String className) {
        return new StackTraceElement(className, "call", className.substring(className.lastIndexOf('.') + 1) + ".java", 42);
    }

    private static Throwable withFrames(final StackTraceElement... frames) {
        final Throwable failure = new IllegalStateException("probe");
        failure.setStackTrace(frames);
        return failure;
    }

    @Test
    public void aFailureWithAFrameInEssenceIsOurs() {
        final Throwable failure = withFrames(frame("org.bukkit.craftbukkit.scheduler.CraftScheduler"),
                frame("dev.essence.core.commands.Commandhome"), frame("java.lang.Thread"));

        assertTrue(EssenceCrashFilter.causedByEssence(failure),
                "a stack running through dev.essence.core.commands was refused as somebody else's crash");
    }

    @Test
    public void aFailureWhollyInsideSomeoneElseIsNotOurs() {
        final Throwable failure = withFrames(frame("com.example.otherplugin.Listener"),
                frame("org.bukkit.plugin.SimplePluginManager"), frame("java.lang.Thread"));

        assertFalse(EssenceCrashFilter.causedByEssence(failure),
                "a crash that never entered Essence's code would have been sent as Essence's");
    }

    @Test
    public void aForeignFailureCausedByAnEssenceOneIsOurs() {
        final Throwable failure = withFrames(frame("com.example.otherplugin.Listener"));
        failure.initCause(withFrames(frame("dev.essence.core.selectors.NativeSelectors")));

        assertTrue(EssenceCrashFilter.causedByEssence(failure),
                "a failure wrapping an Essence frame in its cause was refused");
    }

    @Test
    public void aFailureWithNoFramesIsNotOurs() {
        assertFalse(EssenceCrashFilter.causedByEssence(withFrames()),
                "a failure carrying no stack at all was reported as Essence's");
        assertFalse(EssenceCrashFilter.causedByEssence(null),
                "a missing failure was reported as Essence's");
    }
}
