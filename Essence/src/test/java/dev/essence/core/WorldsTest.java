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

import dev.essence.api.v2.services.WorldEntry;
import dev.essence.api.v2.services.WorldSettings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins {@code worlds.yml} as the world record that changes nothing by itself.
 *
 * <p>Two states have to stay harmless, because they are the states every server is in: no file at all, and a file
 * nobody can read. Both leave the default world unset and no world listed - the record a server without the file has -
 * and say so in one log line naming the file and the reason, without renaming, rewriting or backing the file up. The
 * third state is the migrated one: a file written by the upgrade that names the world the server already spawns in as
 * the default and lists no world, so an operator who upgrades and never edits it keeps every behaviour.</p>
 *
 * <p>Settings parse with "unchanged" as an absent value. Reading {@code UNCHANGED} - the value the file documents -
 * has to produce that same absent value, or an operator who fills the file in as it is documented would pin the
 * difficulty and view distance to whatever this release happened to write.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldsTest {

    /** YAML the loader cannot parse: an unclosed flow mapping on the last line. */
    private static final String INVALID_YAML = "default-world: world\nworlds:\n  world: {type: NORMAL\n";

    private ServerMock server;
    private Essence ess;
    private Logger logger;
    private Handler handler;
    private final List<LogRecord> records = new ArrayList<>();

    @TempDir
    private Path dataFolder;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("world");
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
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void startFromAServerWithNoWorldsFile() throws Exception {
        Essence.TESTING = true;
        for (final String warp : this.ess.getWarps().getList()) {
            this.ess.getWarps().removeWarp(warp);
        }
        this.ess.getWarps().reloadConfig();
        this.delete(this.worldsFile());
        this.delete(new File(this.ess.getDataFolder(), "upgrades-done.yml"));
        EssenceConfiguration.flushPendingWrites();
        this.records.clear();
    }

    @Test
    public void seedingRecordsTheWorldTheSpawnWarpPointsAt() throws Exception {
        final World fringe = this.server.addSimpleWorld("fringeWorld");
        this.ess.getWarps().setWarp("spawn", new Location(fringe, 0.5, 64.0, 0.5));

        assertTrue(this.seed(), "the upgrade step wrote nothing although no worlds.yml existed and no marker said it had "
                + "already run: an upgrading server would never be given the file at all");
        assertTrue(this.worldsFile().isFile(), "the upgrade step reported a write but " + this.worldsFile()
                + " does not exist");

        final Worlds worlds = new Worlds(this.ess.getDataFolder());
        assertEquals("fringeWorld", worlds.getDefaultWorldName(),
                "the seeded default-world is not the world the spawn warp points at: seeding with any other world "
                        + "changes where an upgrading server spawns players, which is what this file must not do");
        assertTrue(worlds.getEntries().isEmpty(),
                "the seeded file lists worlds: an entry for a world the upgrade did not have to touch is a change that "
                        + "now applies to it, and the seeded file has to list none");
    }

    @Test
    public void seedingFallsBackToTheFirstNormalWorldWithoutASpawnWarp() {
        assertTrue(this.seed(), "the upgrade step wrote nothing on a server with no warps at all");

        final Worlds worlds = new Worlds(this.ess.getDataFolder());
        assertEquals("world", worlds.getDefaultWorldName(),
                "with no spawn warp the seeded default-world has to be the first normal world, which is the world the "
                        + "server already spawns players in");
    }

    @Test
    public void seedingNeverWritesOverAnOperatorsFile() throws IOException {
        final String operatorFile = "default-world: handWritten\nworlds:\n  handWritten:\n    type: NETHER\n";
        Files.write(this.worldsFile().toPath(), operatorFile.getBytes(StandardCharsets.UTF_8));

        this.seed();

        assertEquals(operatorFile, this.read(this.worldsFile()),
                "the upgrade step rewrote a worlds.yml an operator already had: the file is theirs, and the one case "
                        + "where essence writes it is a server that has none");
        assertTrue(this.markerSeeded(), "the upgrade step left its marker unset after skipping an existing file, so it "
                + "runs the same check on every start");
    }

    @Test
    public void seedingHappensOnceAndDoesNotComeBack() throws IOException {
        assertTrue(this.seed(), "the first seeding reported nothing although no file and no marker existed");
        assertTrue(this.worldsFile().delete(), "the file under test could not be deleted");

        this.seed();
        assertFalse(this.worldsFile().exists(), "the file came back although the marker said the step had already run: "
                + "a server whose operator deleted worlds.yml would get it back at every start");
    }

    @Test
    public void anAbsentFileLeavesNoDefaultWorldAndLogsOnce() {
        final File folder = this.dataFolder.toFile();

        final Worlds worlds = new Worlds(folder);
        worlds.reloadConfig();

        assertNull(worlds.getDefaultWorldName(),
                "a server without worlds.yml was given a default world: spawn resolution has to stay exactly what it "
                        + "was before the file existed");
        assertTrue(worlds.getEntries().isEmpty(), "a server without worlds.yml has world entries");
        assertTrue(worlds.getSettings("world").isUnchanged(),
                "a server without worlds.yml was handed settings for a world, so something would be applied to it");
        assertEquals(1, this.linesMentioning(Worlds.FILE_NAME).size(),
                "the missing file was reported " + this.linesMentioning(Worlds.FILE_NAME).size() + " times across two "
                        + "loads: the boot criterion is one line naming the file and why, and a second load of the same "
                        + "state must not repeat it");
    }

    @Test
    public void anUnparseableFileLeavesNoDefaultWorldLogsOnceAndIsLeftInPlace() throws IOException {
        Files.write(this.worldsFile().toPath(), INVALID_YAML.getBytes(StandardCharsets.UTF_8));

        final Worlds worlds = new Worlds(this.ess.getDataFolder());
        worlds.reloadConfig();

        assertNull(worlds.getDefaultWorldName(),
                "a worlds.yml that does not parse was read as if it had no default: it must leave the default unset, "
                        + "which is where the server started before the file existed");
        assertTrue(worlds.getEntries().isEmpty(), "a worlds.yml that does not parse produced entries");
        assertTrue(this.worldsFile().isFile(), "the unparseable worlds.yml was moved or deleted: the bytes an operator "
                + "has to fix have to still be the bytes they find");
        assertEquals(INVALID_YAML, this.read(this.worldsFile()), "the unparseable worlds.yml was rewritten");
        final List<LogRecord> reported = this.linesMentioning(Worlds.FILE_NAME);
        assertEquals(1, reported.size(), "the unparseable file was reported " + reported.size() + " times across two "
                + "loads instead of once: " + reported);
        assertNotNull(reported.get(0).getMessage(), "the one line about the unparseable file says nothing");
        assertTrue(reported.get(0).getMessage().contains("line"),
                "the one line about an unparseable worlds.yml does not say where the file stops parsing, so the "
                        + "operator has to search it: " + reported.get(0).getMessage());
    }

    @Test
    public void aWorldWithNoSettingsHasEverySettingUnchanged() throws IOException {
        final Worlds worlds = this.worlds("default-world: world\nworlds:\n  world:\n    type: NORMAL\n");

        final WorldEntry entry = this.requireEntry(worlds, "world");
        assertEquals(World.Environment.NORMAL, entry.type(), "an entry with no type has to read as the normal world");
        assertNull(entry.generator(), "an entry with no generator has to read as the server's own generation");
        assertNull(entry.seed(), "an entry with no seed has to read as no seed");
        assertFalse(entry.keepSpawnLoaded(), "an entry that does not ask for a kept-loaded spawn chunk has to read false");
        final WorldSettings settings = entry.settings();
        assertNull(settings.gamemode(), "an entry with no gamemode has to force none, or a server that never named one "
                + "gets its players' gamemode rewritten");
        assertNull(settings.difficulty(), "an entry with no difficulty has to leave the world's own alone, or a server "
                + "that never named one gets the difficulty essence chose");
        assertNull(settings.pvp(), "an entry with no pvp flag has to leave the world's own alone");
        assertEquals(-1, settings.viewDistance(), "an entry with no view distance has to leave the world's own alone");
        assertNull(settings.spawn(), "an entry with no spawn has to leave the world's own spawn point alone");
        assertTrue(settings.isUnchanged(), "settings that name nothing do not read as unchanged");
    }

    @Test
    public void everyNamedSettingParses() throws IOException {
        final Worlds worlds = this.worlds(String.join("\n",
                "default-world: world",
                "worlds:",
                "  world_nether:",
                "    type: NETHER",
                "    generator: plots",
                "    seed: 123456789",
                "    keep-spawn-loaded: true",
                "    settings:",
                "      gamemode: CREATIVE",
                "      difficulty: EASY",
                "      pvp: false",
                "      view-distance: 6",
                "      spawn:",
                "        x: 10.5",
                "        y: 64.0",
                "        z: -20.5",
                "        yaw: 90.0",
                "        pitch: 45.0",
                ""));

        assertEquals("world", worlds.getDefaultWorldName(), "the default-world in the file was not read");
        final WorldEntry entry = this.requireEntry(worlds, "world_nether");
        assertEquals(World.Environment.NETHER, entry.type(), "the entry's type was not read");
        assertEquals("plots", entry.generator(), "the entry's generator was not read");
        assertEquals(Long.valueOf(123456789L), entry.seed(), "the entry's seed was not read");
        assertTrue(entry.keepSpawnLoaded(), "the entry's keep-spawn-loaded was not read");
        final WorldSettings settings = entry.settings();
        assertEquals(GameMode.CREATIVE, settings.gamemode(), "the entry's gamemode was not read");
        assertEquals(Difficulty.EASY, settings.difficulty(), "the entry's difficulty was not read");
        assertEquals(Boolean.FALSE, settings.pvp(), "the entry's pvp flag was not read, and a false that reads as null "
                + "would leave pvp on when the operator turned it off");
        assertEquals(6, settings.viewDistance(), "the entry's view distance was not read");
        assertNotNull(settings.spawn(), "the entry's spawn point was not read");
        assertEquals(10.5, settings.spawn().x(), 0.0);
        assertEquals(64.0, settings.spawn().y(), 0.0);
        assertEquals(-20.5, settings.spawn().z(), 0.0);
        assertEquals(90.0, settings.spawn().yaw(), 0.0);
        assertEquals(45.0, settings.spawn().pitch(), 0.0);
    }

    @Test
    public void unchangedIsNeverReadAsARealSetting() throws IOException {
        final Worlds worlds = this.worlds(String.join("\n",
                "worlds:",
                "  world:",
                "    settings:",
                "      gamemode: UNCHANGED",
                "      difficulty: UNCHANGED",
                "      pvp: UNCHANGED",
                "      view-distance: UNCHANGED",
                ""));

        final WorldSettings settings = this.requireEntry(worlds, "world").settings();
        assertTrue(settings.isUnchanged(),
                "a file that spells every setting UNCHANGED - the way it documents them - was read as naming a "
                        + "gamemode, a difficulty, a pvp flag or a view distance, so applying it would overwrite the "
                        + "server's own values with the ones the file happened to list");
        assertNull(settings.difficulty(), "UNCHANGED parsed as a difficulty instead of as no difficulty");
        assertNull(settings.pvp(), "UNCHANGED parsed as a pvp flag instead of as no flag");
        assertEquals(-1, settings.viewDistance(), "UNCHANGED parsed as a view distance instead of as none");
    }

    @Test
    public void aValueEssenceCannotUseIsRefusedByKeyAndLeavesTheRecordAsItWas() throws IOException {
        Files.write(this.worldsFile().toPath(), String.join("\n",
                "default-world: world",
                "worlds:",
                "  world:",
                "    type: MOON",
                "").getBytes(StandardCharsets.UTF_8));
        final Worlds worlds = new Worlds(this.ess.getDataFolder());

        try {
            worlds.readCandidate();
            fail("a worlds.yml naming an environment that does not exist was accepted, so a world would be recorded as "
                    + "a type essence guessed");
        } catch (final ConfigCandidateException refused) {
            assertTrue(refused.getMessage().contains("worlds.world.type"),
                    "the refusal does not name the key to fix: " + refused.getMessage());
        }

        worlds.reloadConfig();

        assertNull(worlds.getDefaultWorldName(),
                "a refused worlds.yml left a default world behind: a file essence cannot use has to leave the record "
                        + "where it was, which at boot is empty");
        assertTrue(worlds.getEntries().isEmpty(), "a refused worlds.yml left world entries behind");
        assertEquals(1, this.linesMentioning(Worlds.FILE_NAME).size(),
                "the refused file was not reported exactly once: " + this.linesMentioning(Worlds.FILE_NAME));
    }

    @Test
    public void anEntryForAWorldTheServerHasNotLoadedIsStillRecorded() throws IOException {
        final Worlds worlds = this.worlds("worlds:\n  notLoadedHere:\n    type: THE_END\n");

        assertEquals(World.Environment.THE_END, this.requireEntry(worlds, "notLoadedHere").type(),
                "an entry for a world the server has not loaded was dropped: the record is about worlds the operator "
                        + "named, not about the ones loaded right now");
        assertNull(this.server.getWorld("notLoadedHere"), "the world under test is loaded, so the case means nothing");
    }

    /**
     * Writes the file under test into this test's own folder and reads it back.
     *
     * @param content the YAML to write
     * @return the store over that folder
     * @throws IOException when the file cannot be written
     */
    private Worlds worlds(final String content) throws IOException {
        final File folder = this.dataFolder.toFile();
        Files.write(new File(folder, Worlds.FILE_NAME).toPath(), content.getBytes(StandardCharsets.UTF_8));
        return new Worlds(folder);
    }

    private WorldEntry requireEntry(final Worlds worlds, final String name) {
        final WorldEntry entry = worlds.getEntry(name);
        assertNotNull(entry, "worlds.yml lists " + name + " and the store does not: " + worlds.getEntries().keySet());
        return entry;
    }

    /**
     * Runs the upgrade step the way a start does, with the testing flag cleared for its duration: the step is skipped
     * while {@code Essence.TESTING} is set, exactly as the other upgrade steps are.
     *
     * <p>The answer is whether the file is there afterwards, which is what a start needs; a case that has to know
     * whether this call wrote it checks the bytes it wrote instead, because a step that correctly skipped an existing
     * file leaves just as much of a file behind as one that seeded it.</p>
     *
     * @return whether worlds.yml is there after the step
     */
    private boolean seed() {
        final EssenceUpgrade upgrade = new EssenceUpgrade(this.ess);
        Essence.TESTING = false;
        try {
            upgrade.seedWorldsYml();
        } finally {
            Essence.TESTING = true;
            EssenceConfiguration.flushPendingWrites();
        }
        return this.worldsFile().isFile();
    }

    private boolean markerSeeded() {
        final EssenceConfiguration markers = new EssenceConfiguration(
                new File(this.ess.getDataFolder(), "upgrades-done.yml"));
        markers.load();
        return markers.getBoolean("worlds-yml-seeded", false);
    }

    private File worldsFile() {
        return new File(this.ess.getDataFolder(), Worlds.FILE_NAME);
    }

    private void delete(final File file) {
        if (file.exists() && !file.delete()) {
            throw new AssertionError(file + " could not be deleted before the case, so the case starts from a state it "
                    + "did not write");
        }
    }

    private String read(final File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            throw new AssertionError("the file under test could not be read back: " + file, unreadable);
        }
    }

    private List<LogRecord> linesMentioning(final String text) {
        final List<LogRecord> matching = new ArrayList<>();
        for (final LogRecord record : new ArrayList<>(this.records)) {
            final String message = String.valueOf(record.getMessage());
            if (message.contains(text)) {
                matching.add(record);
            }
        }
        return matching;
    }
}
