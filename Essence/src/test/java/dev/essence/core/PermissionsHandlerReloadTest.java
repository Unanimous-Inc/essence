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

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence reload} applies a changed {@code use-bukkit-permissions}.
 *
 * <p>The setting is read once, when the permissions backend is built at enable, and the backend it chose is the one
 * that keeps answering. The observation is a permission outcome, not the backend: an actor who holds no permission
 * of their own, asking about a node whose command is listed in {@code player-commands}. Under Essence' own list the
 * answer is yes; under Bukkit's permissions it is no. So the flag is applied exactly when that answer changes.</p>
 */
public class PermissionsHandlerReloadTest {

    private static final String PLAYER_COMMAND_NODE = "essence.sethome";

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aReloadAppliesUseBukkitPermissionsToTheAnswerAPlayerGets() {
        final PlayerMock player = this.server.addPlayer("builder");
        final User user = this.ess.getUser(player);
        // isAuthorized answers false for every node while Essence.TESTING is set, so the answer has to be read with it
        // cleared; the case puts it back before it returns.
        Essence.TESTING = false;
        try {
            writeUseBukkitPermissions(true);
            this.ess.reload();
            assertFalse(user.isAuthorized(PLAYER_COMMAND_NODE),
                    "a precondition failed: use-bukkit-permissions is true and builder holds nothing, so Essence' own "
                            + "player-commands list should not be granting " + PLAYER_COMMAND_NODE);

            writeUseBukkitPermissions(false);
            this.ess.reload();
            assertTrue(user.isAuthorized(PLAYER_COMMAND_NODE),
                    "an operator set use-bukkit-permissions to false, whose player-commands list grants "
                            + PLAYER_COMMAND_NODE + " to every player, ran /essence reload, and " + player.getName()
                            + " is still denied: the flag is read once when the permissions backend is built at "
                            + "enable, and the backend it chose is kept, so a reload changes nothing until the server "
                            + "restarts");

            writeUseBukkitPermissions(true);
            this.ess.reload();
            assertFalse(user.isAuthorized(PLAYER_COMMAND_NODE),
                    "an operator set use-bukkit-permissions back to true and ran /essence reload, and "
                            + player.getName() + " is still granted " + PLAYER_COMMAND_NODE + " from the "
                            + "player-commands list: the reloaded value never replaced the backend that answers");
        } finally {
            Essence.TESTING = true;
        }
    }

    /** Writes the switch into the config.yml the reload re-reads, the way an operator would. */
    private void writeUseBukkitPermissions(final boolean useBukkitPermissions) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("use-bukkit-permissions", useBukkitPermissions);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
