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
package dev.essence.core.stats;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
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
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the player-statistics module: a kill, a death, a broken block and a session's playtime are counted and stored
 * in {@code stats.yml}; {@code /stats} prints a player's counters, {@code /stats <player>} needs
 * {@code essence.stats.others} and {@code /stats top <metric>} ranks the players by it; the counters survive a
 * reload; and the {@code modules.stats.enabled} switch stops both the counting and the command.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class StatsModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("statsworld");
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        try {
            Files.deleteIfExists(statsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear stats.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void theStatsCommandShowsTheCountersTheEventsRecorded() {
        final PlayerMock killer = this.server.addPlayer("stat_killer");
        final PlayerMock victim = this.server.addPlayer("stat_victim");
        this.ess.getUser(killer);
        this.ess.getUser(victim);
        grant(killer, "essence.stats", "essence.stats.others", "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(killer, 0);
            breakBlock(killer, 1);
            kill(killer, victim);

            send(killer, "stats");
            final String own = plain(drain(killer));
            assertTrue(own.contains("Kills: 1"),
                    "a kill by the player was not shown by /stats: [" + own + "]");
            assertTrue(own.contains("Blocks mined: 2"),
                    "two broken blocks were not shown by /stats: [" + own + "]");

            send(killer, "stats stat_victim");
            final String other = plain(drain(killer));
            assertTrue(other.contains("Deaths: 1"),
                    "the victim's death was not shown by /stats stat_victim: [" + other + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void statsForAnotherPlayerNeedsTheOthersNode() {
        final PlayerMock viewer = this.server.addPlayer("stat_viewer");
        final PlayerMock owner = this.server.addPlayer("stat_owner");
        this.ess.getUser(viewer);
        this.ess.getUser(owner);
        grant(viewer, "essence.stats");
        grant(owner, "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(owner, 0);
            send(viewer, "stats stat_owner");
            final String denied = plain(drain(viewer));
            assertTrue(denied.contains("essence.stats.others"),
                    "without essence.stats.others the refusal must name the node: [" + denied + "]");
            assertFalse(denied.contains("Blocks mined"),
                    "the refusal printed another player's counters: [" + denied + "]");

            grant(viewer, "essence.stats.others");
            send(viewer, "stats stat_owner");
            final String allowed = plain(drain(viewer));
            assertTrue(allowed.contains("Blocks mined: 1"),
                    "with essence.stats.others the other player's counters were not shown: [" + allowed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theLeaderboardRanksByTheMetric() {
        final PlayerMock first = this.server.addPlayer("stat_first");
        final PlayerMock second = this.server.addPlayer("stat_second");
        this.ess.getUser(first);
        this.ess.getUser(second);
        grant(first, "essence.stats", "essence.build");
        grant(second, "essence.build");

        Essence.TESTING = false;
        try {
            breakBlock(first, 0);
            breakBlock(first, 1);
            breakBlock(second, 2);

            send(first, "stats top blocks-mined");
            final String top = plain(drain(first));
            assertTrue(top.contains("stat_first"), "the leaderboard never named the leader: [" + top + "]");
            assertTrue(top.indexOf("stat_first") < top.indexOf("stat_second"),
                    "the leaderboard did not put the two-block miner above the one-block miner: [" + top + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchStopsCountingAndDisablesTheCommand() {
        final PlayerMock player = this.server.addPlayer("stat_off");
        this.ess.getUser(player);
        grant(player, "essence.stats", "essence.stats.others", "essence.build");
        writeModuleEnabled("stats", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            breakBlock(player, 0);
            send(player, "stats");
            final String refusal = plain(drain(player));
            assertTrue(refusal.contains("disabled"),
                    "with the stats module off /stats was not refused as disabled: [" + refusal + "]");
            assertFalse(statsFile().exists() && readStatsFile().contains(player.getUniqueId().toString()),
                    "a block broken while the stats module was off was still written to stats.yml");

            writeModuleEnabled("stats", true);
            this.ess.reload();
            breakBlock(player, 1);
            assertTrue(statsFile().exists() && readStatsFile().contains(player.getUniqueId().toString()),
                    "a block broken after the stats module was switched back on was not recorded");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void playtimeIsWrittenWhenAPlayerLeaves() {
        final PlayerMock stayer = this.server.addPlayer("stat_stayer");
        this.ess.getUser(stayer);
        try {
            Thread.sleep(1100L);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        stayer.disconnect();
        TestTeardown.settleAsyncWork(this.server);

        final String file = readStatsFile();
        final Matcher matcher = Pattern.compile("playtime-seconds: (\\d+)").matcher(file);
        assertTrue(matcher.find(), "leaving the server wrote no playtime to stats.yml: [" + file + "]");
        assertTrue(Long.parseLong(matcher.group(1)) >= 1L,
                "a 1.1 second session recorded " + matcher.group(1) + " seconds of playtime");
    }

    @Test
    public void theCountersSurviveAReload() {
        final PlayerMock player = this.server.addPlayer("stat_reloaded");
        this.ess.getUser(player);
        writeStatsFile("players:\n"
                + "  " + player.getUniqueId() + ":\n"
                + "    name: stat_reloaded\n"
                + "    kills: 7\n"
                + "    deaths: 2\n"
                + "    playtime-seconds: 3600\n"
                + "    blocks-mined: 42\n");
        this.ess.reload();
        grant(player, "essence.stats");

        Essence.TESTING = false;
        try {
            send(player, "stats");
            final String shown = plain(drain(player));
            assertTrue(shown.contains("Kills: 7"), "the reloaded kills did not reach /stats: [" + shown + "]");
            assertTrue(shown.contains("Blocks mined: 42"),
                    "the reloaded block count did not reach /stats: [" + shown + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private void breakBlock(final PlayerMock player, final int x) {
        final Block block = this.world.getBlockAt(x, 64, 0);
        this.server.getPluginManager().callEvent(new BlockBreakEvent(block, player));
    }

    private static void kill(final PlayerMock killer, final PlayerMock victim) {
        victim.setKiller(killer);
        victim.setHealth(0.0D);
    }

    private static String plain(final String text) {
        return text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return said.toString();
    }

    private File statsFile() {
        return new File(this.ess.getDataFolder(), "stats.yml");
    }

    private void writeStatsFile(final String yaml) {
        try {
            Files.write(statsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write stats.yml for the case", ex);
        }
    }

    private String readStatsFile() {
        try {
            return new String(Files.readAllBytes(statsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("stats.yml was never written", ex);
        }
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void writeModuleEnabled(final String id, final boolean enabled) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
