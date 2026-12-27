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
package dev.essence.core.hud;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.scoreboard.Objective;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the HUD module: a scoreboard sidebar, boss bar and tab list rendered from {@code hud.yml}, placeholder
 * resolution, permission nodes and per-permission layouts, {@code /hud} toggles persisted to the file, a refused
 * write that leaves the choice unchanged, and the module switch stopping the task and refusing the command.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HudModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private byte[] shippedHud;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("hudWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readBytes(configFile());
        this.shippedHud = readBytes(hudFile());
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        this.ess.getHud().setTaskActive(false);
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        this.ess.getHud().setTaskActive(false);
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        deleteFileOrDirectory(hudFile());
        writeFile(hudFile(), this.shippedHud);
        writeFile(configFile(), this.shippedConfig);
        this.ess.reload();
        this.ess.getHud().reloadConfig();
        this.ess.getHud().setTaskActive(false);
    }

    @Test
    public void aPlayerSeesTheConfiguredHud() throws Exception {
        writeText(hudFile(), basicHud());
        this.ess.getHud().reloadConfig();
        this.ess.getHud().setTaskActive(true);
        final PlayerMock player = this.player("hud_viewer", "essence.hud",
                "essence.hud.scoreboard", "essence.hud.bossbar", "essence.hud.tablist");

        this.ess.getHud().apply(player);

        final Objective objective = player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME);
        assertNotNull(objective, "no HUD scoreboard objective was set on the player");
        assertTrue(this.ess.getHud().sidebarTitle(player).contains("HUD"), "the sidebar title was not rendered");
        final String sidebar = String.join("\n", this.ess.getHud().sidebarLines(player));
        assertTrue(sidebar.contains("hud_viewer"), "the sidebar did not resolve %player_name%: [" + sidebar + "]");
        assertTrue(sidebar.contains("hudWorld"), "the sidebar did not resolve %player_world%: [" + sidebar + "]");
        assertTrue(sidebar.contains("1"), "the sidebar did not resolve %online%: [" + sidebar + "]");
        assertTrue(this.ess.getHud().showingBossBar(player), "the boss bar was not shown to a permitted player");
        assertNotNull(player.getPlayerListHeader(), "the tab list header was not set");
        assertTrue(player.getPlayerListHeader().contains("Essence"),
                "the tab list header was not rendered: [" + player.getPlayerListHeader() + "]");
        assertTrue(player.getPlayerListFooter().contains("1"),
                "the tab list footer did not resolve %online%: [" + player.getPlayerListFooter() + "]");
    }

    @Test
    public void aPermissionNodeGatesBossBarAndStaffTakeTheStaffLayout() throws Exception {
        writeText(hudFile(), twoProfilesHud());
        this.ess.getHud().reloadConfig();
        this.ess.getHud().setTaskActive(true);
        final PlayerMock viewer = this.player("hud_plain", "essence.hud");
        this.attachments.add(viewer.addAttachment(this.ess, "essence.hud.bossbar", false));
        this.attachments.add(viewer.addAttachment(this.ess, "essence.hud.tablist", false));

        this.ess.getHud().apply(viewer);
        assertFalse(this.ess.getHud().visible(viewer, Hud.Section.BOSSBAR), "the boss bar is visible without its node");
        assertFalse(this.ess.getHud().showingBossBar(viewer), "the boss bar was shown without its node");
        assertFalse(this.ess.getHud().visible(viewer, Hud.Section.TABLIST), "the tab list is visible without its node");
        assertTrue(viewer.getPlayerListHeader() == null || viewer.getPlayerListHeader().isEmpty(),
                "the tab list header was set without its node");
        assertTrue(this.ess.getHud().sidebarLines(viewer).get(0).contains("hud_plain"),
                "the default profile did not name the player");

        final PlayerMock staff = this.player("hud_staff", "essence.hud", "essence.hud.bossbar",
                "essence.hud.tablist", "essence.hud.staff");
        this.ess.getHud().apply(staff);
        assertTrue(this.ess.getHud().sidebarTitle(staff).contains("STAFF"),
                "the staff permission did not select the staff profile: [" + this.ess.getHud().sidebarTitle(staff) + "]");
        assertTrue(this.ess.getHud().showingBossBar(staff), "the boss bar did not show after the node was granted");
        assertNotNull(staff.getPlayerListHeader(), "the tab list header did not show after the node was granted");
    }

    @Test
    public void hudCommandTogglesSectionsAndPersistsTheChoice() throws Exception {
        writeText(hudFile(), basicHud());
        this.ess.getHud().reloadConfig();
        this.ess.getHud().setTaskActive(true);
        final PlayerMock player = this.player("hud_toggler", "essence.hud",
                "essence.hud.scoreboard", "essence.hud.bossbar", "essence.hud.tablist");
        this.ess.getHud().apply(player);
        assertNotNull(player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME), "the fixture did not start a HUD");

        Essence.TESTING = false;
        try {
            send(player, "hud scoreboard off");
            final String off = plain(drain(player));
            assertTrue(off.contains("scoreboard is now off"),
                    "the command did not confirm the scoreboard toggle: [" + off + "]");
            assertFalse(this.ess.getHud().visible(player, Hud.Section.SCOREBOARD), "the scoreboard is still visible");
            assertNull(player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME),
                    "the scoreboard objective stayed on the player after turning it off");
            final String file = readText(hudFile());
            assertTrue(file.contains("scoreboard: false"), "the toggle was not written to hud.yml: [" + file + "]");

            send(player, "hud");
            drain(player);
            assertFalse(this.ess.getHud().anyVisible(player), "a bare /hud did not hide the whole HUD");
            send(player, "hud on");
            final String all = plain(drain(player));
            assertTrue(all.contains("HUD is now on"), "the command did not confirm turning the HUD on: [" + all + "]");
            assertTrue(this.ess.getHud().visible(player, Hud.Section.SCOREBOARD),
                    "turning the HUD on did not restore the scoreboard");
            assertTrue(this.ess.getHud().showingBossBar(player), "turning the HUD on did not restore the boss bar");
            assertNotNull(player.getPlayerListHeader(), "turning the HUD on did not restore the tab list");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteLeavesTheHudChoiceUnchanged() throws Exception {
        writeText(hudFile(), basicHud());
        this.ess.getHud().reloadConfig();
        this.ess.getHud().setTaskActive(true);
        final PlayerMock player = this.player("hud_refused", "essence.hud",
                "essence.hud.scoreboard", "essence.hud.bossbar", "essence.hud.tablist");
        this.ess.getHud().apply(player);
        assertNotNull(player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME), "the fixture did not start a HUD");
        deleteFileOrDirectory(hudFile());
        assertTrue(hudFile().mkdirs(), "the fixture could not replace hud.yml with a directory");

        Essence.TESTING = false;
        try {
            send(player, "hud scoreboard off");
            final String refused = plain(drain(player));
            assertTrue(refused.contains("could not be saved"),
                    "the refused toggle was not reported: [" + refused + "]");
            assertTrue(this.ess.getHud().visible(player, Hud.Section.SCOREBOARD),
                    "a refused write still hid the scoreboard");
            assertNotNull(player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME),
                    "the refused toggle still changed the live scoreboard");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandAndStopsTheTask() throws Exception {
        writeText(hudFile(), basicHud());
        this.ess.getHud().reloadConfig();
        this.ess.getHud().setTaskActive(true);
        final PlayerMock player = this.player("hud_off", "essence.hud",
                "essence.hud.scoreboard", "essence.hud.bossbar", "essence.hud.tablist");
        this.ess.getHud().apply(player);
        assertNotNull(player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME), "the fixture did not start a HUD");
        setModuleEnabled("hud", false);
        this.ess.reload();

        assertFalse(this.ess.getHud().isActive(), "the HUD module still reports active after being switched off");
        assertFalse(this.ess.getHud().isTaskRunning(), "the HUD task kept running after being switched off");
        assertNull(player.getScoreboard().getObjective(Hud.OBJECTIVE_NAME),
                "the scoreboard stayed on the player after the module went off");
        assertFalse(this.ess.getHud().showingBossBar(player), "the boss bar stayed on after the module went off");

        Essence.TESTING = false;
        try {
            send(player, "hud status");
            final String refused = plain(drain(player));
            assertTrue(refused.contains("disabled"),
                    "/hud was not refused as disabled with the module off: [" + refused + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void builtInPlaceholdersAreReplacedInEveryLine() throws Exception {
        writeText(hudFile(), basicHud());
        this.ess.getHud().reloadConfig();
        final PlayerMock player = this.player("hud_placeholder", "essence.hud");
        final String rendered = this.ess.getHud().render(player,
                "%player_name%|%player_displayname%|%player_world%|%online%|%max_players%");
        assertTrue(rendered.contains("hud_placeholder"), "the player name was not replaced: [" + rendered + "]");
        assertTrue(rendered.contains("hudWorld"), "the world name was not replaced: [" + rendered + "]");
        assertTrue(rendered.contains(String.valueOf(this.server.getOnlinePlayers().size())),
                "the online count was not replaced: [" + rendered + "]");
        assertTrue(rendered.contains(String.valueOf(this.server.getMaxPlayers())),
                "the max player count was not replaced: [" + rendered + "]");
    }

    private static String basicHud() {
        return String.join("\n",
                "update-ticks: 20",
                "scoreboards:",
                "  default:",
                "    permission: essence.hud.scoreboard",
                "    title: '&6&lHUD'",
                "    lines:",
                "      - '&7Player: &f%player_name%'",
                "      - '&7World: &f%player_world%'",
                "      - '&7Online: &f%online%'",
                "bossbar:",
                "  enabled: true",
                "  permission: essence.hud.bossbar",
                "  title: '&dWelcome %player_name%'",
                "  progress: 0.5",
                "  colour: blue",
                "  duration-seconds: 0",
                "tablist:",
                "  enabled: true",
                "  permission: essence.hud.tablist",
                "  header:",
                "    - '&6Essence'",
                "  footer:",
                "    - '&7Online: %online%'",
                "players: {}",
                "");
    }

    private static String twoProfilesHud() {
        return String.join("\n",
                "update-ticks: 20",
                "scoreboards:",
                "  staff:",
                "    permission: essence.hud.staff",
                "    title: '&cSTAFF HUD'",
                "    lines:",
                "      - '&7Staff: &f%player_name%'",
                "  default:",
                "    permission: essence.hud.scoreboard",
                "    title: '&6HUD'",
                "    lines:",
                "      - '&7Player: &f%player_name%'",
                "bossbar:",
                "  enabled: true",
                "  permission: essence.hud.bossbar",
                "  title: '&dWelcome'",
                "  progress: 1.0",
                "  colour: purple",
                "  duration-seconds: 0",
                "tablist:",
                "  enabled: true",
                "  permission: essence.hud.tablist",
                "  header:",
                "    - '&6Essence'",
                "  footer:",
                "    - ''",
                "players: {}",
                "");
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
        player.teleport(new Location(this.world, 0, 64, 0));
        return player;
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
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

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private File hudFile() {
        return new File(this.ess.getDataFolder(), "hud.yml");
    }

    private static byte[] readBytes(final File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read " + file, ex);
        }
    }

    private static void writeFile(final File file, final byte[] content) {
        try {
            Files.write(file.toPath(), content);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file, ex);
        }
    }

    private static void writeText(final File file, final String content) {
        writeFile(file, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String readText(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private void setModuleEnabled(final String id, final boolean enabled) {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile());
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(configFile());
        } catch (final IOException ex) {
            throw new AssertionError("could not write config.yml for the module switch", ex);
        }
    }

    private static void deleteFileOrDirectory(final File file) {
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (final File child : children) {
                    deleteFileOrDirectory(child);
                }
            }
        }
        if (file.exists() && !file.delete()) {
            throw new AssertionError("could not clear " + file);
        }
    }
}
