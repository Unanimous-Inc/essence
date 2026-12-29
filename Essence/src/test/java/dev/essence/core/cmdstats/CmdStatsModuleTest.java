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
package dev.essence.core.cmdstats;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.placeholders.PlaceholderSupport;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the cmdstats module: runs counted per command and per player, coalesced counts written on a flush only and
 * kept when the write is refused, the excluded list, per-command visibility on /cmdstats, the usage placeholder and
 * the module switch.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CmdStatsModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("cmdstats");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    @AfterAll
    public void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetCounts() {
        restoreConfig();
        final CmdStats stats = this.ess.getCmdStats();
        try {
            stats.flush();
        } catch (final IllegalStateException refused) {
            // a previous case left a directory where cmdstats.yml belongs; the cleanup below removes it
        }
        deleteRecursively(statsFile());
        this.ess.reload();
    }

    @AfterEach
    public void clearGrants() {
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        restoreConfig();
        Essence.TESTING = true;
    }

    private interface CmdRun {
        void run() throws Exception;
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void asPermitted(final CmdRun body) throws Exception {
        Essence.TESTING = false;
        try {
            body.run();
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock newPlayer(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        return player;
    }

    private File statsFile() {
        return new File(this.ess.getDataFolder(), CmdStats.FILE_NAME);
    }

    private String statsText() {
        try {
            return new String(Files.readAllBytes(statsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("could not read cmdstats.yml", ex);
        }
    }

    private void restoreConfig() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void writeConfig(final String path, final Object value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write config.yml for " + path, ex);
        }
        this.ess.reload();
    }

    private static void deleteRecursively(final File file) {
        if (!file.exists()) {
            return;
        }
        final File[] children = file.listFiles();
        if (children != null) {
            for (final File child : children) {
                deleteRecursively(child);
            }
        }
        if (!file.delete()) {
            throw new AssertionError("could not delete " + file);
        }
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
    }

    private String drainAfter(final PlayerMock player, final String command) {
        while (player.nextMessage() != null) {
            // discard earlier messages
        }
        try {
            asPermitted(() -> this.server.dispatchCommand(player, command));
        } catch (final Exception ex) {
            throw new AssertionError("command failed: " + command, ex);
        }
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return plain(said.toString());
    }

    @Test
    public void aCommandRunIsCountedPerCommandAndPerPlayer() throws Exception {
        final PlayerMock player = newPlayer("cmd_player");
        grant(player, "essence.ping");

        asPermitted(() -> this.server.dispatchCommand(player, "ping"));

        final CmdStats stats = this.ess.getCmdStats();
        assertEquals(1L, stats.commandUses("ping"), "the /ping run was not counted for the command");
        assertEquals(1L, stats.playerUses(player.getUniqueId(), "ping"), "the /ping run was not counted for the player");
    }

    @Test
    public void moduleOffCountsNothingAndRefusesTheCommand() throws Exception {
        writeConfig("modules.cmdstats.enabled", false);
        final PlayerMock player = newPlayer("cmd_off");
        grant(player, "essence.cmdstats", "essence.ping");

        asPermitted(() -> this.server.dispatchCommand(player, "ping"));

        assertEquals(0L, this.ess.getCmdStats().commandUses("ping"), "with the cmdstats module off the run was still counted");
        final String answer = drainAfter(player, "cmdstats");
        assertTrue(answer.contains("disabled"),
                "with the cmdstats module off /cmdstats was not refused as disabled: [" + answer + "]");
    }

    @Test
    public void coalescedRunsAreWrittenOnAFlushOnly() throws Exception {
        final PlayerMock player = newPlayer("cmd_flush");
        grant(player, "essence.ping");
        for (int i = 0; i < 3; i++) {
            asPermitted(() -> this.server.dispatchCommand(player, "ping"));
        }
        final CmdStats stats = this.ess.getCmdStats();
        assertFalse(statsText().contains("ping"), "the runs were written to cmdstats.yml before any flush: " + statsText());

        assertTrue(stats.flush(), "the flush with pending runs reported nothing written");
        assertTrue(statsText().contains("ping: 3"),
                "the flush did not write the three coalesced runs: " + statsText());
        assertFalse(stats.flush(), "a flush with nothing pending still wrote the file");
    }

    @Test
    public void aRefusedFlushKeepsThePendingCountsForTheNextFlush() throws Exception {
        final PlayerMock player = newPlayer("cmd_refused");
        grant(player, "essence.ping");
        asPermitted(() -> this.server.dispatchCommand(player, "ping"));
        final CmdStats stats = this.ess.getCmdStats();
        final File file = statsFile();
        assertTrue(file.delete(), "could not remove cmdstats.yml for the refusal case");
        assertTrue(file.mkdir(), "could not replace cmdstats.yml with a directory for the refusal case");
        try {
            assertThrows(IllegalStateException.class, stats::flush,
                    "a refused cmdstats.yml write did not report the refusal");
            assertEquals(1L, stats.commandUses("ping"), "the refused flush dropped the pending count");
        } finally {
            assertTrue(file.delete(), "could not clear the directory standing in for cmdstats.yml");
        }

        assertTrue(stats.flush(), "the flush after the write was allowed again reported nothing written");
        assertTrue(statsText().contains("ping: 1"),
                "the pending count did not land after the refusal cleared: " + statsText());
    }

    @Test
    public void anExcludedCommandIsNotCounted() throws Exception {
        writeConfig("cmdstats.excluded", Arrays.asList("ping"));
        final PlayerMock player = newPlayer("cmd_excluded");
        grant(player, "essence.ping");

        asPermitted(() -> this.server.dispatchCommand(player, "ping"));

        assertEquals(0L, this.ess.getCmdStats().commandUses("ping"), "the excluded command was counted");
    }

    @Test
    public void theCommandShowsOnlyCommandsTheViewerIsAllowedToUse() throws Exception {
        final PlayerMock player = newPlayer("cmd_view");
        grant(player, "essence.cmdstats", "essence.home");
        final CmdStats stats = this.ess.getCmdStats();
        stats.record("home", player.getUniqueId());
        stats.record("eco", null);

        final String summary = drainAfter(player, "cmdstats");
        assertTrue(summary.contains("Counted 1"),
                "the summary counted commands outside the viewer's permissions: [" + summary + "]");
        final String denied = drainAfter(player, "cmdstats eco");
        assertTrue(denied.contains("essence.eco"),
                "a command outside the viewer's permission was not refused naming the node: [" + denied + "]");
        final String allowed = drainAfter(player, "cmdstats home");
        assertTrue(allowed.contains("home") && allowed.contains("1"),
                "the allowed command did not report its count: [" + allowed + "]");
        final String top = drainAfter(player, "cmdstats top");
        assertTrue(top.contains("home") && !top.contains("eco"),
                "the top list showed a command outside the viewer's permissions: [" + top + "]");
    }

    @Test
    public void aViewerWithoutTheBaseNodeSeesNoRowsAndGetsNoCompletion() throws Exception {
        final PlayerMock player = newPlayer("cmd_no_base");
        grant(player, "essence.home");
        this.ess.getCmdStats().record("home", player.getUniqueId());

        final String refused = drainAfter(player, "cmdstats");
        assertTrue(refused.contains("essence.cmdstats"),
                "a viewer without the base node was not refused naming it: [" + refused + "]");
        final String refusedTop = drainAfter(player, "cmdstats top");
        assertTrue(refusedTop.contains("essence.cmdstats"),
                "the top list did not refuse a viewer without the base node: [" + refusedTop + "]");
        final List<String> offered = ((EssenceCommand) this.ess.getCommandMap().get("cmdstats"))
                .tabComplete(this.server, new CommandSource(this.ess, player), "cmdstats", null,
                        new String[]{""});
        assertTrue(offered.isEmpty(),
                "a viewer without the base node was offered completion rows: " + offered);
    }

    @Test
    public void thePlaceholderReportsThePlayersOwnUsesOrZero() throws Exception {
        final PlayerMock player = newPlayer("cmd_placeholder");
        grant(player, "essence.home");
        this.ess.getCmdStats().record("home", player.getUniqueId());

        assertEquals("1", PlaceholderSupport.commandUses(this.ess, player, "home"),
                "the placeholder did not report the player's own use");
        assertEquals("0", PlaceholderSupport.commandUses(this.ess, player, "eco"),
                "the placeholder reported a command the player may not use");
        writeConfig("modules.cmdstats.enabled", false);
        assertEquals("0", PlaceholderSupport.commandUses(this.ess, player, "home"),
                "with the module off the placeholder still reported a count");
    }
}
