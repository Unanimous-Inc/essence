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
package dev.essence.core;

import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the random-teleport conversion is not marked done when {@code tpr.yml} refused the write.
 *
 * <p>{@code EssenceUpgrade#updateRandomTeleport:202-235} rewrites the legacy top-level {@code center}, {@code min-range}
 * and {@code max-range} into a {@code locations.<world>} entry, saves, and then stamps {@code updateRandomTeleport} in
 * {@code upgrades-done.yml} whatever the disk did. A refused write therefore leaves the old keys in place and the flag
 * set, so the conversion never runs again and no world ever gets its location.</p>
 *
 * <p>The disk is refused by replacing {@code tpr.yml} with a directory, which the write cannot land on while the
 * upgrade marker in the same folder still writes; nothing here stubs a save.</p>
 */
public class RandomTeleportUpgradeStampTest {

    private static ServerMock server;
    private static Essence ess;
    private static Method updateRandomTeleport;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        server.addSimpleWorld("upgradeTprWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        updateRandomTeleport = EssenceUpgrade.class.getDeclaredMethod("updateRandomTeleport");
        updateRandomTeleport.setAccessible(true);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeLegacyConfig() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File tpr = ess.getRandomTeleport().getFile();
        deleteTree(tpr);
        final String legacy = "center:\n"
                + "  world: upgradeTprWorld\n"
                + "  world-name: upgradeTprWorld\n"
                + "  x: 100.0\n"
                + "  y: 64.0\n"
                + "  z: 100.0\n"
                + "  yaw: 0.0\n"
                + "  pitch: 0.0\n"
                + "min-range: 10.0\n"
                + "max-range: 100.0\n";
        Files.write(tpr.toPath(), legacy.getBytes(StandardCharsets.UTF_8));
        ess.getRandomTeleport().reloadConfig();

        final File done = new File(ess.getDataFolder(), "upgrades-done.yml");
        deleteTree(done);
        Files.write(done.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void aConversionWhoseFileRefusedIsNotMarkedDone() throws Exception {
        final File tpr = ess.getRandomTeleport().getFile();
        assertTrue(tpr.delete(), "tpr.yml could not be replaced, so no write is refused below");
        assertTrue(tpr.mkdir(), "tpr.yml could not be made a directory, so no write is refused below");

        new EssenceUpgrade(ess);
        updateRandomTeleport.invoke(newUpgrade());
        EssenceConfiguration.flushPendingWrites();

        assertFalse(readMarker().contains("updateRandomTeleport"),
                "the conversion is marked done although tpr.yml refused the write: EssenceUpgrade#updateRandomTeleport"
                        + " stamps updateRandomTeleport whatever the disk did, so the legacy center is still unconverted"
                        + " in the file and the conversion never runs again. upgrades-done.yml held: " + readMarker());
    }

    @Test
    public void aConversionWhoseFileAcceptedIsMarkedDone() throws Exception {
        updateRandomTeleport.invoke(newUpgrade());
        EssenceConfiguration.flushPendingWrites();

        assertTrue(readMarker().contains("updateRandomTeleport"),
                "a conversion whose write landed did not mark itself done, so this migration would run on every"
                        + " start. upgrades-done.yml held: " + readMarker());
        assertTrue(new String(Files.readAllBytes(ess.getRandomTeleport().getFile().toPath()), StandardCharsets.UTF_8)
                        .contains("locations"),
                "the converted file does not hold a locations section, so the marker above proves nothing");
    }

    private static EssenceUpgrade newUpgrade() {
        return new EssenceUpgrade(ess);
    }

    private static String readMarker() throws IOException {
        final File done = new File(ess.getDataFolder(), "upgrades-done.yml");
        return new String(Files.readAllBytes(done.toPath()), StandardCharsets.UTF_8);
    }

    private static void deleteTree(final File file) {
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (final File child : children) {
                    deleteTree(child);
                }
            }
        }
        file.delete();
    }
}
