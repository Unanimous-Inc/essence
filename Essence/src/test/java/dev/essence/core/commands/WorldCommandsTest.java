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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.Worlds;
import dev.essence.core.worlds.WorldLifecycle;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the world lifecycle commands: what they refuse, what they never destroy, and what they write.
 *
 * <p>The refusals are the point. An unload or delete that runs while something still depends on the world takes
 * someone's home, a warp or a jail cell with it, silently; so each case here sets up exactly one dependency and
 * asserts that the command refuses and names that dependency. A delete is asserted to move the folder rather than
 * remove it, and a settings change is asserted to reach both the live world and the file, which is the only way the
 * value survives a restart.</p>
 *
 * <p>Permissions are attached rather than opted around: {@code op()} would hand the player every {@code default: op}
 * node at once, so a refusal case could pass for the wrong reason.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldCommandsTest {

    private static final String WORLD = "world";
    private static final String SPARE = "spareWorld";

    private ServerMock server;
    private Essence ess;
    private WorldMock world;
    private PlayerMock player;
    private PlayerMock plainPlayer;
    private User user;
    private Commandworld command;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.world = this.server.addSimpleWorld(WORLD);
        this.command = new Commandworld();
        this.command.setEssence(this.ess);
        this.player = this.server.addPlayer("worldadmin");
        this.plainPlayer = this.server.addPlayer("noNodes");
        this.user = this.ess.getUser(this.player);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetTheWorldRecord() throws Exception {
        for (final String warp : this.ess.getWarps().getList()) {
            this.ess.getWarps().removeWarp(warp);
        }
        this.ess.getWarps().reloadConfig();
        final File file = this.worldsFile();
        if (file.exists()) {
            assertTrue(file.delete(), "worlds.yml could not be removed between tests");
        }
        this.ess.getWorlds().reloadConfig();
        this.drain(this.player);
        this.drain(this.plainPlayer);
        this.world.setDifficulty(Difficulty.NORMAL);
        this.world.setPVP(true);
        this.world.setViewDistance(10);
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
    }

    @Test
    public void unloadingTheDefaultWorldIsRefusedAndNamesTheSetting() throws Exception {
        this.writeDefaultWorld(WORLD);
        this.authorize(this.player);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.run(this.player, "unload", WORLD));

        assertEquals("worldIsDefault", thrown.getTlKey(),
                "Commandworld#refuseIfInUse has to refuse the world worlds.yml names as default-world: unloading it "
                        + "leaves every player whose spawn resolves through SpawnLocations#getSpawn refused at their "
                        + "next death, and the operator is told nothing if this check goes");
        assertNotNull(this.server.getWorld(WORLD), "the default world was unloaded although the command refused");
    }

    @Test
    public void unloadingAWorldAWarpPointsAtIsRefusedAndNamesTheWarp() throws Exception {
        final WorldMock spare = this.server.addSimpleWorld(SPARE);
        this.ess.getWarps().setWarp("shop", new Location(spare, 0.5, 64.0, 0.5));
        this.authorize(this.player);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.run(this.player, "unload", SPARE));

        assertEquals("worldReferenced", thrown.getTlKey(),
                "Commandworld#refuseIfInUse has to refuse a world a warp is set up for: the warp would survive the "
                        + "unload as an entry that cannot resolve, which is the silent loss of a teleport target this "
                        + "slice exists to prevent");
        assertTrue(String.valueOf(thrown.getArgs()[1]).contains("warp 'shop'"),
                "the refusal does not name the warp that is in the way, so the operator has to guess which one to "
                        + "move first; the references were: " + thrown.getArgs()[1]);
        this.server.removeWorld(spare);
    }

    @Test
    public void unloadingAWorldThatOnlyHomesPointAtIsRefusedAndNamesTheHome() throws Exception {
        final WorldMock spare = this.server.addSimpleWorld(SPARE);
        this.authorize(this.player);
        this.user.setHome("base", new Location(spare, 1.5, 64.0, 1.5));
        this.user.cleanup();

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.run(this.player, "unload", SPARE));

        assertEquals("worldReferenced", thrown.getTlKey(),
                "Commandworld#refuseIfInUse has to refuse a world a home is set in: the home survives the unload as a "
                        + "location LazyLocation cannot resolve, and /home then answers that the world is not loaded with "
                        + "no way to tell an operator which world to bring back");
        assertTrue(String.valueOf(thrown.getArgs()[1]).contains("home"),
                "the refusal does not name the home that is in the way; the references were: " + thrown.getArgs()[1]);
        this.user.delHome("base");
        this.user.cleanup();
        this.server.removeWorld(spare);
    }

    @Test
    public void deletingAWorldMovesItsFolderIntoTheTrashInsteadOfRemovingIt() throws Exception {
        final WorldMock spare = this.server.addSimpleWorld(SPARE);
        this.authorize(this.player);
        final File folder = new File(this.server.getWorldContainer(), SPARE);
        Files.createDirectories(folder.toPath());
        final File marker = new File(folder, "level.dat");
        Files.write(marker.toPath(), new byte[] {1, 2, 3});
        assertTrue(this.server.removeWorld(spare), "the world under test has to be unloaded for this case to mean anything");

        this.run(this.player, "delete", SPARE);

        final File trash = new File(this.ess.getDataFolder(), worldsTrash());
        final File[] moved = trash.listFiles();
        assertNotNull(moved, "WorldLifecycle#retire created no worlds-trash folder: the folder was removed instead of "
                + "being kept, which is the one thing a delete here must never do");
        assertEquals(1, moved.length, "the world folder was not moved into the trash: files are " + java.util.Arrays.toString(moved));
        assertTrue(moved[0].getName().startsWith(SPARE + '-'),
                "the trash folder is not named after the world and the time it was moved, so an operator cannot tell "
                        + "which world it holds: " + moved[0].getName());
        assertTrue(new File(moved[0], "level.dat").isFile(),
                "the world's contents did not travel with the folder: a delete has to keep the data, not just the name");
        assertFalse(folder.exists(), "the world folder is still where it was after a delete that reported moving it");
        assertNull(this.server.getWorld(SPARE), "the world is still loaded after a delete");
    }

    @Test
    public void creatingAWorldThatIsAlreadyLoadedIsRefused() throws Exception {
        this.authorize(this.player);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.run(this.player, "create", WORLD, "NORMAL"));

        assertEquals("worldAlreadyLoaded", thrown.getTlKey(),
                "WorldLifecycle#create has to refuse a name the server already has loaded: answering with the world it "
                        + "found reports a success that did not happen, and anything the caller does next - settings, a "
                        + "seed - silently applies to a world it did not create");
        assertEquals(1, this.countWorlds(WORLD), "the refused create left another copy of the world loaded");
    }

    @Test
    public void creatingAWorldWhoseFolderExistsIsRefused() throws Exception {
        this.authorize(this.player);
        final File folder = new File(this.server.getWorldContainer(), "onDiskOnly");
        Files.createDirectories(folder.toPath());

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.run(this.player, "create", "onDiskOnly", "NORMAL"));

        assertEquals("worldFolderExists", thrown.getTlKey(),
                "WorldLifecycle#create has to refuse a name that already has a folder, and say to load it instead: "
                        + "creating over an existing folder either fails deep inside the server or loads the world the "
                        + "operator thought they were making new");
        assertTrue(folder.delete(), "the folder under test could not be cleaned up");
    }

    @Test
    public void settingsReachBothTheLiveWorldAndTheFile() throws Exception {
        this.authorize(this.player);

        this.run(this.player, "settings", WORLD, "difficulty", "HARD");
        this.run(this.player, "settings", WORLD, "pvp", "false");
        this.run(this.player, "settings", WORLD, "view-distance", "6");

        assertEquals(Difficulty.HARD, this.world.getDifficulty(),
                "Worlds#apply did not set the difficulty on the loaded world, so /world settings reports a change the "
                        + "server does not have until the next restart");
        assertFalse(this.world.getPVP(), "Worlds#apply did not turn pvp off on the loaded world");
        assertEquals(6, this.world.getViewDistance(), "Worlds#apply did not set the view distance on the loaded world");

        final String written = new String(Files.readAllBytes(this.worldsFile().toPath()), StandardCharsets.UTF_8);
        assertTrue(written.contains("difficulty: HARD"),
                "the difficulty did not reach worlds.yml, so the value is lost at the next restart; the file holds:\n" + written);
        assertTrue(written.contains("pvp: false"), "the pvp flag did not reach worlds.yml; the file holds:\n" + written);
        assertTrue(written.contains("view-distance: 6"), "the view distance did not reach worlds.yml; the file holds:\n" + written);
        this.ess.getWorlds().reloadConfig();
        assertEquals(Difficulty.HARD, this.ess.getWorlds().getSettings(WORLD).difficulty(),
                "worlds.yml did not read back the difficulty that was just written into it");
    }

    @Test
    public void aValueTheStoreCannotUseIsRefusedAndNothingIsWritten() throws Exception {
        this.authorize(this.player);

        this.run(this.player, "settings", WORLD, "difficulty", "IMPOSSIBLE");

        final String said = this.drain(this.player);
        assertTrue(said.contains("IMPOSSIBLE") && said.contains("difficulty"),
                "a difficulty the parser cannot use has to be refused by the store and reported naming the key and the "
                        + "value, not guessed at; the player was told: " + said);
        assertEquals(Difficulty.NORMAL, this.world.getDifficulty(), "a refused setting was applied to the world anyway");
        assertFalse(this.worldsFile().exists(),
                "a refused setting still created worlds.yml, so the file now exists claiming something nobody asked for");
    }

    @Test
    public void aPlayerWithoutTheNodeIsRefusedAndTheNodeIsNamed() throws Exception {
        Essence.TESTING = false;

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.run(this.plainPlayer, "create", "anotherWorld", "NORMAL"));

        assertEquals("noPerm", thrown.getTlKey(),
                "Commandworld has to check essence.world.create in its own code: a player holding only essence.world "
                        + "would otherwise create worlds, and the failure would be silent because nothing else in the "
                        + "command path reads a node that specific");
        assertTrue(String.valueOf(thrown.getArgs()[0]).contains("essence.world.create"),
                "the refusal names a node other than essence.world.create, so the operator cannot tell which grant to "
                        + "add: " + thrown.getArgs()[0]);
        assertNull(this.server.getWorld("anotherWorld"), "the refused command created the world anyway");
    }

    private void run(final PlayerMock as, final String... args) throws Exception {
        final User runner = this.ess.getUser(as);
        try {
            this.command.run(this.server, runner, "world", args);
        } catch (final NoChargeException ignored) {
            // /world defers its charge to the teleport, which these cases do not assert on.
        }
    }

    private void authorize(final PlayerMock as) {
        Essence.TESTING = false;
        for (final String node : new String[] {"essence.world", "essence.world.create", "essence.world.delete",
                "essence.world.load", "essence.world.unload", "essence.world.settings", "essence.world.others"}) {
            as.addAttachment(this.ess, node, true);
        }
    }

    private void writeDefaultWorld(final String name) {
        try {
            Worlds.seed(this.worldsFile(), name);
        } catch (final IOException failed) {
            throw new AssertionError("worlds.yml could not be written for the case", failed);
        }
        this.ess.getWorlds().reloadConfig();
    }

    private File worldsFile() {
        return new File(this.ess.getDataFolder(), Worlds.FILE_NAME);
    }

    private int countWorlds(final String name) {
        int found = 0;
        for (final World loaded : this.server.getWorlds()) {
            if (loaded.getName().equals(name)) {
                found++;
            }
        }
        return found;
    }

    /**
     * Reads everything a player was sent since the last drain.
     *
     * @param target the player to read
     * @return the messages, one per line
     */
    private String drain(final PlayerMock target) {
        final StringBuilder said = new StringBuilder();
        String message = target.nextMessage();
        while (message != null) {
            said.append(message).append('\n');
            message = target.nextMessage();
        }
        return said.toString();
    }

    private static String worldsTrash() {
        return WorldLifecycle.TRASH_FOLDER;
    }
}
