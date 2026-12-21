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
package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.ISettings;
import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins which of the two keys that answer "where does a freed prisoner go" actually decides it.
 *
 * <p>{@code Settings#_getTeleportWhenFreePolicy} asks {@code teleport-back-when-freed-from-jail} <em>first</em> and only
 * falls back to the documented {@code teleport-when-freed}. The first is a boolean that can say {@code back} or
 * {@code off}; the documented one accepts {@code back}, {@code spawn} and {@code off}. So a server that has the boolean
 * anywhere in its file has {@code spawn} taken away from it, and an operator who edits the documented key on the line
 * {@code config.yml} shows them sees no effect at all — a hidden switch silently beating a documented one, which is
 * worse than a missing switch.</p>
 *
 * <p>Each case writes the shipped config with the combination it is about and reloads, so the answer is the one a
 * server would run with rather than one a fixture computed.</p>
 */
public class TeleportWhenFreedPrecedenceTest {

    private static final String DOCUMENTED = "teleport-when-freed: back";
    private static final String LEGACY = "teleport-back-when-freed-from-jail";

    private static Essence ess;
    private static ServerMock server;
    private static File dataConfig;
    private static String originalConfig;

    @BeforeAll
    public static void setUpServer() throws IOException {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        dataConfig = ess.getSettings().getConfigFile();
        originalConfig = new String(Files.readAllBytes(dataConfig.toPath()), StandardCharsets.UTF_8);
        assertTrue(originalConfig.contains(DOCUMENTED),
                "the shipped config.yml has to hold '" + DOCUMENTED + "', found " + originalConfig);
        assertTrue(!originalConfig.contains(LEGACY),
                "the shipped config.yml must not define '" + LEGACY + "', or the fixture could not remove it");
    }

    @AfterAll
    public static void tearDownServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void restoreShippedConfig() throws IOException {
        Files.write(dataConfig.toPath(), originalConfig.getBytes(StandardCharsets.UTF_8));
        reload();
    }

    @Test
    public void theDocumentedKeyWinsOverTheLegacyBoolean() throws IOException {
        // The operator sets the documented key to 'off' and the server also carries the old boolean set to true, which
        // is the state any server that ever followed the old advice is in.
        apply("teleport-when-freed: off", true);

        assertEquals(ISettings.TeleportWhenFreePolicy.OFF, ess.getSettings().getTeleportWhenFreePolicy(),
                "the operator wrote 'teleport-when-freed: off' and the server still teleports players back: the legacy "
                        + "boolean outranks the documented key, so the edit the file invites appears to do nothing");
    }

    @Test
    public void theLegacyBooleanIsHonouredWhenTheDocumentedKeyIsAbsent() throws IOException {
        apply(null, false);

        assertEquals(ISettings.TeleportWhenFreePolicy.OFF, ess.getSettings().getTeleportWhenFreePolicy(),
                "a server that only ever set the legacy boolean must keep behaving as it did: the boolean said false and "
                        + "the policy is " + ess.getSettings().getTeleportWhenFreePolicy());
    }

    @Test
    public void neitherKeyLeavesTheDefault() throws IOException {
        apply(null, null);

        assertEquals(ISettings.TeleportWhenFreePolicy.BACK, ess.getSettings().getTeleportWhenFreePolicy(),
                "with neither key set the policy has to stay the default, back, and it reads "
                        + ess.getSettings().getTeleportWhenFreePolicy());
    }

    @Test
    public void theDocumentedKeyCanStillAskForSpawnWhileTheLegacyBooleanIsSet() throws IOException {
        apply("teleport-when-freed: spawn", false);

        assertEquals(ISettings.TeleportWhenFreePolicy.SPAWN, ess.getSettings().getTeleportWhenFreePolicy(),
                "the documented key can say spawn, but with the legacy boolean present the policy reads "
                        + ess.getSettings().getTeleportWhenFreePolicy() + ": a value the file documents is unreachable "
                        + "on every server that also carries the old boolean");
    }

    /** Writes the shipped config with {@code documented} in place of the shipped line and the legacy boolean on or off. */
    private void apply(final String documented, final Boolean legacy) throws IOException {
        String config = documented == null
                ? originalConfig.replace(DOCUMENTED + "\n", "")
                : originalConfig.replace(DOCUMENTED, documented);
        if (legacy != null) {
            config = config + "\n" + LEGACY + ": " + legacy + "\n";
        }
        Files.write(dataConfig.toPath(), config.getBytes(StandardCharsets.UTF_8));
        reload();
    }

    private void reload() {
        assertTrue(server.dispatchCommand(server.getConsoleSender(), "ess reload"),
                "the config should be reloadable from the file this case wrote");
    }
}
