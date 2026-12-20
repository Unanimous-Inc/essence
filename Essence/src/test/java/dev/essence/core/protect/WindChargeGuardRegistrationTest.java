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
package dev.essence.core.protect;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins which server versions reach the wind-charge guard.
 *
 * <p>{@code protect.prevent.windcharge-explosion} is enforced by one listener over {@code EntityExplodeEvent}, and
 * {@code Protect#registerListeners} decides whether that listener is installed by comparing the running server
 * version. The comparison is the thing a case can prove: the harness runs one version, so each case writes the
 * version into the cache {@link VersionUtil#getServerBukkitVersion} answers from, registers a fresh
 * {@link Protect}, and counts the guard in {@code EntityExplodeEvent}'s handler list.</p>
 *
 * <p>What a case cannot prove from here is that a real 1.20.6 server hands a wind charge to
 * {@code EntityExplodeEvent}; if it does not, a lowered gate installs a listener that never fires and the setting
 * buys nothing on those versions. The assertion is the registration, and the body of the pull request says so.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WindChargeGuardRegistrationTest {

    private ServerMock server;
    private Essence ess;
    private VersionUtil.BukkitVersion realVersion;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        // Fills the cache with the version the harness reports, which every case restores afterwards.
        this.realVersion = VersionUtil.getServerBukkitVersion();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        this.pinVersion(this.realVersion);
        this.unregisterWindChargeGuards();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreServerVersion() {
        this.pinVersion(this.realVersion);
        this.unregisterWindChargeGuards();
    }

    @Test
    public void aServerOn1206RegistersTheWindChargeGuard() {
        this.unregisterWindChargeGuards();
        this.pinVersion(VersionUtil.BukkitVersion.fromString("1.20.6-R0.1-SNAPSHOT"));

        new Protect(this.ess).registerListeners(this.server.getPluginManager());

        assertTrue(this.windChargeGuards() > 0,
                "a 1.20.6 server installed no wind-charge guard: if Protect#registerListeners keeps"
                        + " EssenceProtectEntityListener_1_21_3_R1 behind isHigherThanOrEqualTo(v1_21_3_R01), then"
                        + " protect.prevent.windcharge-explosion closes nothing on 1.20.5 to 1.21.2 - versions"
                        + " VersionUtil lists as supported - and a server owner who turned the setting on reads no"
                        + " warning about it");
    }

    @Test
    public void aServerOn1212RegistersTheWindChargeGuard() {
        this.unregisterWindChargeGuards();
        this.pinVersion(VersionUtil.BukkitVersion.fromString("1.21.2-R0.1-SNAPSHOT"));

        new Protect(this.ess).registerListeners(this.server.getPluginManager());

        assertTrue(this.windChargeGuards() > 0,
                "a 1.21.2 server installed no wind-charge guard: the gate sits on 1.21.3 while every API the"
                        + " listener needs exists at 1.21.2, so the setting is dead for the two patch releases before"
                        + " the gate as well as for the whole 1.20.5 to 1.21 range");
    }

    @Test
    public void aServerOn1144AddsNoWindChargeGuard() {
        this.unregisterWindChargeGuards();
        this.pinVersion(VersionUtil.BukkitVersion.fromString("1.14.4-R0.1-SNAPSHOT"));

        new Protect(this.ess).registerListeners(this.server.getPluginManager());

        assertEquals(0, this.windChargeGuards(),
                "a 1.14.4 server installed the wind-charge guard: org.bukkit.entity.WindCharge does not exist before"
                        + " 1.20.5 and the listener class imports it, so a gate lowered past that floor would fail to"
                        + " load the class on a legacy server instead of protecting it");
    }

    /** Pins the version {@code Protect#registerListeners} compares against, and which every case restores. */
    private void pinVersion(final VersionUtil.BukkitVersion version) {
        try {
            final Field field = VersionUtil.class.getDeclaredField("serverVersion");
            field.setAccessible(true);
            field.set(null, version);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("VersionUtil no longer caches the running server version in a serverVersion field, so a server version cannot be pinned for this case", ex);
        }
    }

    /** The wind-charge guards currently installed on {@code EntityExplodeEvent}. */
    private int windChargeGuards() {
        return this.windChargeListeners().size();
    }

    /** Removes the wind-charge guards, so a case starts from the handler list it describes. */
    private void unregisterWindChargeGuards() {
        for (final RegisteredListener registered : this.windChargeListeners()) {
            HandlerList.unregisterAll(registered.getListener());
        }
    }

    private List<RegisteredListener> windChargeListeners() {
        final List<RegisteredListener> found = new ArrayList<>();
        for (final RegisteredListener registered : EntityExplodeEvent.getHandlerList().getRegisteredListeners()) {
            if (registered.getListener() instanceof EssenceProtectEntityListener_1_21_3_R1) {
                found.add(registered);
            }
        }
        return found;
    }
}
