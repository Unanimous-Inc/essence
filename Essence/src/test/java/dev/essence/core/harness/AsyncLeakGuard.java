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
package dev.essence.core.harness;

import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Settles a class's async work from the test lifecycle itself, so the class that leaked work fails under its own name.
 *
 * <p>{@code MockBukkit.unmock()} throws a leaked task's exception in whichever class tears down next, so a class that
 * starts no async work reddens for a neighbour's task and carries no stack for the leak. A class that calls
 * {@link TestTeardown#settleAsyncWork} itself fails its own teardown instead - but only the classes that remember to.
 * This extension is registered for every class by autodetection (see {@code META-INF/services} and
 * {@code junit-platform.properties}), so the wait does not depend on a class opting in.</p>
 *
 * <p>The check runs at the end of each test and of each class, and only while a mock server is standing: a class that
 * never mocked one has no pool to settle, and a class that has already unmocked has no pool left to blame. The
 * failure the helper raises is re-thrown with the class named, because the summary a case reads back from a nested
 * engine run carries the message and not the test's display name.</p>
 */
public class AsyncLeakGuard implements AfterEachCallback, AfterAllCallback {

    /** The classes the guard has inspected, so a case can prove it reached a class that opts into nothing. */
    private static final Set<String> INSPECTED = ConcurrentHashMap.newKeySet();

    @Override
    public void afterEach(final ExtensionContext context) {
        this.settle(context);
    }

    @Override
    public void afterAll(final ExtensionContext context) {
        this.settle(context);
    }

    /**
     * Whether the guard has run for this class, whichever way the class was started.
     *
     * @param type the test class to ask about
     * @return true once the guard has inspected that class
     */
    static boolean inspected(final Class<?> type) {
        return INSPECTED.contains(type.getName());
    }

    private void settle(final ExtensionContext context) {
        final ServerMock server = MockBukkit.getMock();
        if (server == null) {
            return;
        }
        final String owner = context.getRequiredTestClass().getName();
        INSPECTED.add(owner);
        try {
            TestTeardown.settleAsyncWork(server);
        } catch (final AssertionError leaked) {
            throw new AssertionError(owner + " is the class that left this work behind: " + leaked.getMessage(),
                    leaked);
        }
    }
}
