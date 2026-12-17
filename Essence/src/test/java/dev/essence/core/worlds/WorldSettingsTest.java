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
package dev.essence.core.worlds;

import dev.essence.core.Essence;
import dev.essence.core.Worlds;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code worlds.yml} does to a world and to the players in it, and equally what it must not do.
 *
 * <p>The first half is the plain promise: a value the entry names is on the world once it has loaded, a value it does
 * not name keeps whatever the operator set, and one value Essence cannot use costs that one setting - with a line
 * naming the world, the setting and the value - rather than the whole entry or the whole file.</p>
 *
 * <p>The second half is the one setting that is not world state. A gamemode is given to a player on the way into a
 * world, and only while the entry's {@code enforce-gamemode} switch is on: a file that names a gamemode but not the
 * switch changes nobody's play, which is what keeps an upgrade from rewriting how players play.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldSettingsTest {

    private static final String WORLD = "world";
    private static final String PREFIX = "Essence left a worlds.yml setting alone:";

    private ServerMock server;
    private Essence ess;
    private WorldMock world;
    private Logger logger;
    private Handler handler;
    private final List<LogRecord> records = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Throwable {
        try {
            this.startServer();
        } catch (final Throwable failed) {
            System.err.println("WORLD-FIXTURE-ABORT-BEFORE-ALL: " + failed);
            failed.printStackTrace();
            throw failed;
        }
    }

    private void startServer() {
        this.server = MockBukkit.mock();
        // The world exists before the plugin does, so plugin enable sees it like every other world a server starts
        // with and no listener runs while this class is still setting the server up.
        this.world = this.server.addSimpleWorld(WORLD);
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        this.logger = Logger.getLogger("Essence");
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        this.handler.setLevel(Level.ALL);
        this.logger.addHandler(this.handler);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        this.logger.removeHandler(this.handler);
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void startFromAPlainWorld() throws Throwable {
        try {
            this.resetWorld();
        } catch (final Throwable failed) {
            System.err.println("WORLD-FIXTURE-ABORT-BEFORE-EACH: " + failed);
            failed.printStackTrace();
            throw failed;
        }
    }

    private void resetWorld() {
        Essence.TESTING = true;
        this.records.clear();
        this.world.setDifficulty(Difficulty.NORMAL);
        this.world.setPVP(true);
        this.world.setViewDistance(10);
        this.world.setKeepSpawnInMemory(false);
        this.world.setSpawnLocation(0, 64, 0);
        this.write("");
        this.ess.getWorlds().reloadConfig();
        this.records.clear();
    }

    @Test
    public void everyNamedSettingIsOnTheWorldOnceItLoads() {
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    keep-spawn-loaded: true",
                "    settings:",
                "      difficulty: HARD",
                "      pvp: false",
                "      view-distance: 6",
                "      spawn:",
                "        x: 10.0",
                "        y: 70.0",
                "        z: -20.0",
                ""));
        this.ess.getWorlds().reloadConfig();

        this.load();

        assertEquals(Difficulty.HARD, this.world.getDifficulty(),
                "Worlds#apply did not set the difficulty when the world loaded, so a value worlds.yml holds is lost "
                        + "every restart");
        assertFalse(this.world.getPVP(), "Worlds#apply did not turn pvp off when the world loaded");
        assertEquals(6, this.world.getViewDistance(),
                "Worlds#apply did not set the view distance when the world loaded");
        assertTrue(this.world.getKeepSpawnInMemory(),
                "Worlds#apply did not keep the spawn chunk loaded when the world loaded");
        final Location spawn = this.world.getSpawnLocation();
        assertEquals(10, spawn.getBlockX(), "the spawn point's x was not applied on load");
        assertEquals(70, spawn.getBlockY(), "the spawn point's y was not applied on load");
        assertEquals(-20, spawn.getBlockZ(), "the spawn point's z was not applied on load");
    }

    @Test
    public void aSettingTheEntryDoesNotNameKeepsWhatTheServerHad() {
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    settings:",
                "      difficulty: HARD",
                ""));
        this.ess.getWorlds().reloadConfig();

        this.load();

        assertEquals(Difficulty.HARD, this.world.getDifficulty(), "the named difficulty was not applied");
        assertTrue(this.world.getPVP(), "pvp was changed although the entry does not name it");
        assertEquals(10, this.world.getViewDistance(),
                "the view distance was changed although the entry does not name it");
        assertFalse(this.world.getKeepSpawnInMemory(),
                "the spawn chunk was kept loaded although the entry does not ask for it");
        assertEquals(64, this.world.getSpawnLocation().getBlockY(),
                "the spawn point was moved although the entry does not name one");
        assertTrue(this.linesContaining(PREFIX).isEmpty(),
                "a world whose entry names one usable setting reported a problem: " + this.linesContaining(PREFIX));
    }

    @Test
    public void keepSpawnLoadedFalseTurnsTheSpawnChunkLoose() {
        this.world.setKeepSpawnInMemory(true);
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    keep-spawn-loaded: false",
                ""));
        this.ess.getWorlds().reloadConfig();

        this.load();

        assertFalse(this.world.getKeepSpawnInMemory(),
                "keep-spawn-loaded: false was read as \"unchanged\", so an operator who asked for the spawn chunk not "
                        + "to be held open got it held open anyway");
    }

    @Test
    public void aValueEssenceCannotUseCostsOnlyThatSettingAndIsReportedOnce() {
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    settings:",
                "      difficulty: IMPOSSIBLE",
                "      view-distance: 99",
                "      pvp: false",
                ""));
        this.ess.getWorlds().reloadConfig();

        this.load();
        this.load();

        assertEquals(Difficulty.NORMAL, this.world.getDifficulty(),
                "a difficulty worlds.yml cannot use was applied as a guess");
        assertEquals(10, this.world.getViewDistance(),
                "a view distance outside 2 to 32 was applied to the world anyway");
        assertFalse(this.world.getPVP(),
                "one unusable value stopped the rest of the entry from applying, so a mistyped difficulty also costs "
                        + "the pvp flag the operator did get right");

        final List<String> reported = this.linesContaining(PREFIX);
        assertEquals(2, reported.size(),
                "two unusable values over two loads produced " + reported.size() + " line(s) instead of one line per "
                        + "value: " + reported);
        assertEquals(1, this.linesContaining("IMPOSSIBLE").size(),
                "the unusable difficulty was not reported exactly once: " + this.linesContaining("IMPOSSIBLE"));
        assertTrue(this.linesContaining("IMPOSSIBLE").get(0).contains("difficulty")
                        && this.linesContaining("IMPOSSIBLE").get(0).contains(WORLD),
                "the line about the unusable difficulty does not name the world and the setting, which is what the "
                        + "operator has to open: " + this.linesContaining("IMPOSSIBLE"));
        assertEquals(1, this.linesContaining("view-distance").size(),
                "the out-of-range view distance was not reported exactly once: "
                        + this.linesContaining("view-distance"));
    }

    @Test
    public void aGamemodeWithoutTheSwitchChangesNobodyOnJoinOrWorldChange() {
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    settings:",
                "      gamemode: CREATIVE",
                ""));
        this.ess.getWorlds().reloadConfig();

        final PlayerMock player = this.server.addPlayer("plainPlayer");
        player.setGameMode(GameMode.SURVIVAL);
        player.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        new WorldSettingsListener(this.ess).onPlayerJoin(new PlayerJoinEvent(player, "joined"));
        assertEquals(GameMode.SURVIVAL, player.getGameMode(),
                "a gamemode alone changed the gamemode of a player joining the world: enforce-gamemode is off by "
                        + "default so an existing file cannot start rewriting how players play");

        player.setGameMode(GameMode.SURVIVAL);
        player.teleport(new Location(this.server.addSimpleWorld("elsewhere"), 0.5, 64.0, 0.5));
        player.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        this.server.getPluginManager().callEvent(new PlayerChangedWorldEvent(player,
                this.server.getWorld("elsewhere")));
        assertEquals(GameMode.SURVIVAL, player.getGameMode(),
                "a gamemode alone changed the gamemode of a player moving into the world");
    }

    @Test
    public void aGamemodeWithTheSwitchIsGivenOnJoin() {
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    settings:",
                "      gamemode: ADVENTURE",
                "      enforce-gamemode: true",
                ""));
        this.ess.getWorlds().reloadConfig();

        final PlayerMock player = this.server.addPlayer("joiningPlayer");
        assertEquals(WORLD, player.getWorld().getName(), "the player under test is not in the world that enforces one");
        player.setGameMode(GameMode.SURVIVAL);

        new WorldSettingsListener(this.ess).onPlayerJoin(new PlayerJoinEvent(player, "joined"));

        assertEquals(GameMode.ADVENTURE, player.getGameMode(),
                "a world enforcing a gamemode did not give it to a joining player, so the switch does nothing");
    }

    @Test
    public void aGamemodeWithTheSwitchIsGivenOnWorldChange() {
        this.write(String.join("\n",
                "worlds:",
                "  " + WORLD + ":",
                "    settings:",
                "      gamemode: ADVENTURE",
                "      enforce-gamemode: true",
                ""));
        this.ess.getWorlds().reloadConfig();

        final WorldMock elsewhere = this.server.addSimpleWorld("elsewhere");
        final PlayerMock player = this.server.addPlayer("movingPlayer");
        player.setGameMode(GameMode.SURVIVAL);
        player.teleport(new Location(elsewhere, 0.5, 64.0, 0.5));
        player.teleport(new Location(this.world, 0.5, 64.0, 0.5));

        this.server.getPluginManager().callEvent(new PlayerChangedWorldEvent(player, elsewhere));

        assertEquals(GameMode.ADVENTURE, player.getGameMode(),
                "a world enforcing a gamemode did not give it to a player moving into it");
    }

    /**
     * Loads the world under test the way the server does, through the listener this plugin registers.
     */
    private void load() {
        this.server.getPluginManager().callEvent(new WorldLoadEvent(this.world));
    }

    private void write(final String content) {
        final File file = new File(this.ess.getDataFolder(), Worlds.FILE_NAME);
        if (content.isEmpty()) {
            if (file.exists() && !file.delete()) {
                throw new AssertionError(file + " could not be removed between cases");
            }
            return;
        }
        try {
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException failed) {
            throw new AssertionError("worlds.yml could not be written for the case: " + file, failed);
        }
    }

    private List<String> linesContaining(final String text) {
        final List<String> matching = new ArrayList<>();
        for (final LogRecord record : new ArrayList<>(this.records)) {
            final String message = String.valueOf(record.getMessage());
            if (message.contains(text)) {
                matching.add(message);
            }
        }
        return matching;
    }
}
