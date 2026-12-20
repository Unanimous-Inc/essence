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

import dev.essence.api.v2.events.WarpModifyEvent;
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.perm.IPermissionsHandler;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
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
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the warp commands against {@code Warps} storage: what {@code /setwarp} writes, what
 * {@code /warp} reads back and where it sends the player, the refusal for a warp that does not
 * exist, and the per-warp permission gate.
 *
 * <p>The teleport target is read from {@link PreTeleportEvent} rather than from the player's
 * position: that event carries the location resolved out of the warp file before teleport safety
 * moves the player off an empty block, so it names the stored warp instead of whatever the safety
 * search picked nearby.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code CommandtpposTest}: enabling Essence
 * registers the whole command and permission set, and repeating that per test method exhausts the
 * test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WarpCommandsTest {

    /** A world the cases create and then remove, so the warp they store is recorded against one the server no longer has. */
    private static final String GONE_WORLD = "goneWarpWorld";

    private ServerMock server;
    private Essence ess;
    private World world;
    private PlayerMock player;
    private User user;
    private Commandsetwarp setwarp;
    private Commanddelwarp delwarp;
    private Commandwarp warp;
    private TeleportRecorder recorder;
    private WarpModifyRecorder warpModifies;
    private IPermissionsHandler pluginPermissions;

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

        this.setNewbieSpawn("none");
        this.world = this.server.addSimpleWorld("warpWorld");
        this.recorder = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.recorder, this.ess);
        this.warpModifies = new WarpModifyRecorder();
        this.server.getPluginManager().registerEvents(this.warpModifies, this.ess);

        this.setwarp = new Commandsetwarp();
        this.setwarp.setEssence(this.ess);
        this.delwarp = new Commanddelwarp();
        this.delwarp.setEssence(this.ess);
        this.warp = new Commandwarp();
        this.warp.setEssence(this.ess);
        this.pluginPermissions = PermissionBackends.backend(this.ess);

        this.player = this.server.addPlayer("warper");
        this.user = this.ess.getUser(this.player);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetWarpsAndPlayer() throws Exception {
        Essence.TESTING = true;
        this.setPerWarpPermission(false);
        this.removeAllWarps();
        this.recorder.clear();
        this.warpModifies.clear();
        this.player.teleport(this.at(100.5, 70.0, 200.5));
        this.player.clearTeleported();
        this.collectMessages();
    }

    @AfterEach
    public void restorePerWarpPermission() {
        this.setPerWarpPermission(false);
        PermissionBackends.use(this.ess, this.pluginPermissions);
        Essence.TESTING = true;
    }

    @Test
    public void setWarpStoresTheSendersLocation() throws Exception {
        final Location standing = this.player.getLocation().clone();

        this.runAsPlayer(this.setwarp, "market");

        assertTrue(this.ess.getWarps().isWarp("market"),
                "/setwarp left no warp named 'market': if Commandsetwarp#setWarp stopped calling Warps#setWarp(user, name, user.getLocation()), the command reports success without storing a warp");
        this.assertSameBlock(standing, this.ess.getWarps().getWarp("market"),
                "/setwarp did not store the sender's location: if Commandsetwarp#setWarp wrote a constant location instead of user.getLocation(), the warp exists but /warp sends players somewhere else");
    }

    @Test
    public void warpSendsThePlayerToTheStoredWarpLocation() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        this.runAsPlayer(this.warp, "market");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "/warp did not resolve the stored warp location: if Commandwarp#warpUser passed a name other than its argument to AsyncTeleport#warp, or Warps#getWarp stopped reading the saved location, the player is sent somewhere other than where /setwarp put them");
    }

    @Test
    public void warpMatchesTheStoredWarpNameCaseInsensitively() throws Exception {
        this.ess.getWarps().setWarp("Market", this.at(10.5, 64.0, -30.5));

        this.runAsPlayer(this.warp, "market");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "/warp no longer matches a warp name case-insensitively: if Warps stopped looking names up through StringIgnoreCase, '/warp market' misses the warp stored as 'Market' and the lookup fails");
    }

    @Test
    public void warpWithAnUnknownNameIsRefusedAsAMissingWarp() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp, "atlantis"));

        assertEquals("warpNotExist", thrown.getTlKey(),
                "/warp did not refuse an unknown name with the store's own warpNotExist: if Commandwarp#warpUser stopped asking the store for the warp, the missing warp is either reported as something else or reaches the teleport future");
        assertTrue(this.recorder.preTeleports().isEmpty(),
                "/warp teleported for a warp that does not exist: if Commandwarp stopped handing the unknown name to AsyncTeleport#warp, or a fallback to the spawn warp was added, the player is moved despite the refusal");
        assertFalse(this.player.hasTeleported(), "/warp moved the player for a warp that does not exist");
    }

    /**
     * A warp whose file the disk refuses has not been set. {@code Warps#setWarp} queued the write, which only logs a
     * refusal, and served the warp anyway, so `/setwarp market` answered "Warp set" for a warp the next start did not
     * have, or for the old location an overwrite was meant to replace.
     *
     * <p>The refusal is the disk's: the warps folder is made read-only for the command and put back after.</p>
     */
    @Test
    public void setWarpRefusesAWarpTheFileWouldNotKeep() throws Exception {
        final File warpsFolder = new File(this.ess.getDataFolder(), "warps");
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(warpsFolder.toPath());
        try {
            Files.setPosixFilePermissions(warpsFolder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            assertThrows(TranslatableException.class, () -> this.runAsPlayer(this.setwarp, "market"),
                    "/setwarp answered as though it had set a warp whose file the disk refused");
        } finally {
            Files.setPosixFilePermissions(warpsFolder.toPath(), original);
        }

        assertFalse(this.ess.getWarps().isWarp("market"),
                "a warp the disk refused is served by the store, so /warp takes players to a warp a restart drops");
    }

    /**
     * An ownership record the warp's file will not let go of is still an ownership record. {@code Warps#clearLastOwner}
     * cleared the key, queued a write that only logs a refusal and counted the warp as cleared, so `/essence resetdata`
     * told the operator how many warps the player no longer owned while every file still named them.
     *
     * <p>The refusal is real rather than stubbed: the warp's own file is replaced by a directory, so no writer can put
     * bytes at that path. The store method is called directly, because the command in front of it can refuse for a
     * reason of its own.</p>
     */
    @Test
    public void clearLastOwnerRefusesAnOwnershipTheWarpFileWouldNotLetGo() throws Exception {
        this.runAsPlayer(this.setwarp, "owned");
        final UUID owner = this.ess.getUser(this.player).getConfigUUID();
        assertEquals(owner, this.ess.getWarps().getLastOwner("owned"),
                "the fixture's warp recorded no owner, so the refusal below proves nothing");

        final File warpFile = new File(new File(this.ess.getDataFolder(), "warps"), "owned.yml");
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!warpFile.exists() || warpFile.delete(),
                "the warp file could not be cleared to stand a directory in for it: " + warpFile);
        assertTrue(warpFile.mkdirs(), "a directory could not be created where the warp file was: " + warpFile);
        try {
            assertThrows(IllegalStateException.class, () -> this.ess.getWarps().clearLastOwner(owner),
                    "Warps#clearLastOwner counted an ownership it could not write out of the warp file");
        } finally {
            assertTrue(warpFile.delete(),
                    "the directory standing in for the warp file could not be removed, so the rest of the class would "
                            + "run on a store it cannot write: " + warpFile);
        }

        assertEquals(owner, this.ess.getWarps().getLastOwner("owned"),
                "the store dropped an ownership the warp file still holds, so /essence resetdata reported a reset that "
                        + "the next start undoes");
    }

    @Test
    public void delWarpRemovesTheWarp() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        this.runDelWarp("market");

        assertFalse(this.ess.getWarps().isWarp("market"),
                "/delwarp left the warp in place: if Commanddelwarp#run stopped calling Warps#removeWarp, the warp file survives and /warp still finds it");
        assertThrows(WarpNotFoundException.class, () -> this.ess.getWarps().getWarp("market"),
                "/delwarp removed the name but the stored location is still readable: if Warps#removeWarp only dropped the map entry without deleting the file, a reload brings the warp back");
    }

    @Test
    public void delWarpDeletesTheWarpTypedInAnotherCase() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        this.runDelWarp("MARKET");

        assertFalse(this.ess.getWarps().isWarp("market"),
                "'/delwarp MARKET' left the warp stored as 'market' in place: if Commanddelwarp#run stopped handing its argument to Warps#isWarp and Warps#removeWarp, which look the name up through StringIgnoreCase, a warp can only be deleted in the exact case it was created with");
        assertEquals(Collections.emptyList(), new ArrayList<>(this.ess.getWarps().getList()),
                "'/delwarp MARKET' removed the name but left the warp listed: if Warps#removeWarp removed a different key than the one the warp is stored under, the listing still shows it");
        assertThrows(WarpNotFoundException.class, () -> this.ess.getWarps().getWarp("market"),
                "'/delwarp MARKET' removed the listing entry but the stored location is still readable: if Warps#removeWarp only dropped the map entry without deleting the file, a reload brings the warp back");
    }

    @Test
    public void delWarpWithAnUnknownNameIsRefused() throws Exception {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runDelWarp("atlantis"));
        assertEquals("warpNotExist", thrown.getTlKey(),
                "/delwarp no longer refuses an unknown warp with warpNotExist: if the existence check before Warps#removeWarp was dropped, the failure surfaces as a delete error instead");
    }

    @Test
    public void setWarpRefusesToOverwriteWithoutTheOverwriteNode() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.setwarp, "market"));

        assertEquals("warpOverwrite", thrown.getTlKey(),
                "/setwarp no longer refuses to move an existing warp without the overwrite node: if Commandsetwarp#setWarp dropped the essence.warp.overwrite.<name> check, any player with /setwarp can move every warp");
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), this.ess.getWarps().getWarp("market"),
                "/setwarp moved the warp before refusing: the stored location must be the one from the refused call's predecessor");
    }

    @Test
    public void setWarpInAnotherCaseUpdatesTheOneWarpAndStoresTheTypedSpelling() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactOverwriteNodes("essence.warp.overwrite.market"));
        final Location moved = this.at(40.5, 71.0, 15.5);
        this.player.teleport(moved);

        this.runAsPlayer(this.setwarp, "MARKET");

        assertEquals(Collections.singletonList("MARKET"), new ArrayList<>(this.ess.getWarps().getList()),
                "'/setwarp MARKET' left the warp created as 'market' listed as 'market': if Warps#setWarp wrote the new spelling into the file but kept the map key it had loaded the warp under, /warp lists and tab-completes a spelling the store no longer holds");
        this.assertSameBlock(moved, this.ess.getWarps().getWarp("market"),
                "'/setwarp MARKET' did not move the existing warp: it either created a second warp or refused the update");
    }

    @Test
    public void setWarpChecksTheOverwriteNodeForTheStoredSpelling() throws Exception {
        this.ess.getWarps().setWarp("Market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactOverwriteNodes("essence.warp.overwrite.Market"));
        final Location moved = this.at(40.5, 71.0, 15.5);
        this.player.teleport(moved);

        this.runAsPlayer(this.setwarp, "MARKET");

        this.assertSameBlock(moved, this.ess.getWarps().getWarp("Market"),
                "'/setwarp MARKET' did not move the warp stored as 'Market' for a sender holding essence.warp.overwrite.Market: if Commandsetwarp#setWarp built the node from its argument instead of the stored spelling, it asked for a node the warp list never shows");
    }

    @Test
    public void setWarpRefusesAnOverwriteGrantedUnderAnotherSpellingOfTheStoredName() throws Exception {
        this.ess.getWarps().setWarp("Market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactOverwriteNodes("essence.warp.overwrite.market"));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.setwarp, "MARKET"));

        assertEquals("warpOverwrite", thrown.getTlKey(),
                "'/setwarp MARKET' accepted a grant of essence.warp.overwrite.market for a warp stored as 'Market': the node is the stored spelling /warp lists and tab-completes, so a grant on another case is a node this warp is not set up under and the refusal is the honest answer");
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), this.ess.getWarps().getWarp("Market"),
                "'/setwarp MARKET' moved the warp before refusing: the stored location must be the one from the refused call's predecessor");
    }

    @Test
    public void setWarpRefusesToOverwriteAWarpWhoseWorldIsNotLoaded() throws Exception {
        final WorldMock gone = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("market", new Location(gone, 10.5, 64.0, -30.5));
        assertTrue(this.server.removeWorld(gone), "the world under test has to be gone for this case to mean anything");
        assertTrue(this.ess.getWarps().isWarp("market"),
                "the store stopped knowing a warp whose world went away, so this case could not tell a warp that exists from a warp whose location will not resolve");
        final Location moved = this.at(40.5, 71.0, 15.5);
        this.player.teleport(moved);
        Essence.TESTING = false;
        // Every node outside essence.warp.overwrite.* is held, so the overwrite node is the only thing missing.
        PermissionBackends.use(this.ess, PermissionBackends.exactOverwriteNodes());

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.setwarp, "market"));

        assertEquals("warpOverwrite", thrown.getTlKey(),
                "'/setwarp market' created a warp it should have had to overwrite: Commandsetwarp#setWarp decided existence by Warps#getWarp, which answers only for a warp whose world is loaded, so a sender holding no essence.warp.overwrite.market moved a warp the store held");
        assertEquals(GONE_WORLD, this.ess.getWarps().getWarpWorld("market"),
                "the warp was rewritten despite the refusal: the sender typed a new location and the stored warp now names '" + GONE_WORLD + "' only if the refused call left it alone");
        assertTrue(this.warpModifies.events().isEmpty(),
                "the refused call fired a warp modification event, so it took a modify path instead of refusing");
    }

    @Test
    public void setWarpOverwritesAWarpWhoseWorldIsNotLoadedWithTheOverwriteNode() throws Exception {
        final WorldMock gone = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("market", new Location(gone, 10.5, 64.0, -30.5));
        assertTrue(this.server.removeWorld(gone), "the world under test has to be gone for this case to mean anything");
        final Location moved = this.at(40.5, 71.0, 15.5);
        this.player.teleport(moved);
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactOverwriteNodes("essence.warp.overwrite.market"));

        this.runAsPlayer(this.setwarp, "market");

        this.assertSameBlock(moved, this.ess.getWarps().getWarp("market"),
                "'/setwarp market' did not move a warp whose recorded world is not loaded for a sender holding essence.warp.overwrite.market: the overwrite node is the whole of the permission decision, and an unloaded world must not turn a permitted overwrite into a refusal");
        final WarpModifyEvent event = this.warpModifies.onlyEvent();
        assertEquals(WarpModifyEvent.WarpModifyCause.UPDATE, event.getCause(),
                "the permitted overwrite of a warp whose world is not loaded fired a create event, so listeners were told a warp had been created where one was moved");
        assertNull(event.getOldLocation(),
                "the update event named an old location for a warp whose recorded world is not loaded: WarpModifyEvent documents null for that case, and the only other value available is a location the store cannot resolve");
    }

    /**
     * {@code Warps#getWarp} refuses both "no such warp" and "that world is not loaded" with the same exception, so
     * {@code /warpinfo} called a warp in an unloaded world a warp that does not exist — and sent the operator
     * looking for a warp they had just set up.
     */
    @Test
    public void warpInfoOnAWarpWhoseWorldIsNotLoadedNamesTheWorld() throws Exception {
        final WorldMock gone = this.server.addSimpleWorld("warpInfoGoneWorld");
        this.ess.getWarps().setWarp("market", new Location(gone, 10.5, 64.0, -30.5));
        assertTrue(this.server.removeWorld(gone), "the world under test has to be gone for this case to mean anything");
        assertTrue(this.ess.getWarps().isWarp("market"),
                "the store stopped knowing a warp whose world went away, so this case could not tell a warp that "
                        + "exists from one whose location will not resolve");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runWarpInfo("market"));

        assertEquals("worldNotLoaded", thrown.getTlKey(),
                "/warpinfo reported a warp in an unloaded world as missing: existence has to be decided by "
                        + "Warps#isWarp, and a warp that exists with no world to resolve is a different answer");
        assertEquals("warpInfoGoneWorld", thrown.getArgs()[0],
                "/warpinfo did not name the world that is not loaded, so the operator has nothing to load");
    }

    @Test
    public void warpInfoOnAnUnknownWarpStillSaysTheWarpDoesNotExist() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runWarpInfo("atlantis"));

        assertEquals("warpNotExist", thrown.getTlKey(),
                "/warpinfo no longer refuses a name no warp has with the store's own warpNotExist: the new existence "
                        + "check must keep answering a missing warp as missing");
    }

    @Test
    public void warpListNamesTheStoredWarps() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        this.ess.getWarps().setWarp("harbour", this.at(-4.5, 62.0, 12.5));
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warp.list", true);

        this.runAsPlayer(this.warp);

        final String messages = this.collectMessages();
        assertTrue(messages.contains("market"), "/warp with no arguments did not list a stored warp: if Commandwarp#warpList stopped reading Warps#getList, the listing is empty; messages were: " + messages);
        assertTrue(messages.contains("harbour"), "/warp with no arguments listed only some warps: messages were: " + messages);
    }

    @Test
    public void warpListOnAServerWithoutWarpsReportsThatNoneAreDefined() throws Exception {
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warp.list", true);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp));

        assertEquals("noWarpsDefined", thrown.getTlKey(),
                "/warp with no warps stored no longer reports noWarpsDefined: if Commandwarp#warpList dropped its emptiness check, a fresh server answers with an empty warp list instead of telling the admin to create one");
    }

    @Test
    public void perWarpPermissionBlocksAWarpTheSenderMayNotUse() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp, "market"));

        assertEquals("warpUsePermission", thrown.getTlKey(),
                "/warp no longer checks essence.warps.<name> while per-warp-permission is on: if the gate in Commandwarp#warpUser was dropped, any warp is usable by anyone");
        assertTrue(this.recorder.preTeleports().isEmpty(), "/warp teleported a player who does not hold essence.warps.market");
    }

    @Test
    public void perWarpPermissionAllowsAWarpTheSenderMayUse() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warps.market", true);

        this.runAsPlayer(this.warp, "market");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "/warp refused or misdirected a warp the sender holds essence.warps.market for: if the gate looked up a different node than 'essence.warps.' + name, a permitted warp never resolves");
    }

    @Test
    public void perWarpPermissionAllowsAWarpTypedInAnotherCase() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactWarpNodes("essence.warps.market"));

        this.runAsPlayer(this.warp, "MARKET");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "'/warp MARKET' was refused or misdirected for the warp stored as 'market' while the sender holds essence.warps.market: if Commandwarp#warpUser built the node from its argument, it asked for essence.warps.MARKET, a node the warp list never shows and this sender cannot hold");
    }

    @Test
    public void perWarpPermissionRefusesAGrantOnAnotherCaseOfTheStoredName() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactWarpNodes("essence.warps.MARKET"));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp, "market"));

        assertEquals("warpUsePermission", thrown.getTlKey(),
                "/warp accepted a grant of essence.warps.MARKET for a warp stored as 'market': the node is the stored spelling that /warp lists and tab-completes, so a grant on another case is a node this warp is not set up under and the refusal is the honest answer");
        assertTrue(this.recorder.preTeleports().isEmpty(), "/warp teleported for a grant on a node the warp is not stored under");
    }

    @Test
    public void perWarpPermissionRefusesAWarpThatDoesNotExistAsMissing() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp, "atlantis"));

        assertEquals("warpNotExist", thrown.getTlKey(),
                "/warp answered a name no warp has with a permission denial: with per-warp permissions on, the gate ran before the store was asked, so the sender is sent looking for a grant that would not make the warp exist");
        assertTrue(this.recorder.preTeleports().isEmpty(), "/warp teleported for a warp that does not exist");
    }

    /**
     * Runs a player command the way the dispatcher would, minus the dispatcher's own charge.
     *
     * @param command the command to run
     * @param args the command arguments
     * @throws Exception whatever the command failed with, {@code NoChargeException} aside
     */
    private void runAsPlayer(final EssenceCommand command, final String... args) throws Exception {
        try {
            command.run(this.server, this.user, command.getName(), args);
        } catch (final NoChargeException ignored) {
            // The command defers its charge to the teleport, which is what the assertions read.
        }
    }

    /** Runs {@code /warpinfo}, which answers about a warp rather than moving anyone. */
    private void runWarpInfo(final String... args) throws Exception {
        final Commandwarpinfo command = new Commandwarpinfo();
        command.setEssence(this.ess);
        command.run(this.server, new CommandSource(this.ess, this.player), "warpinfo", args);
    }

    private void runDelWarp(final String... args) throws Exception {
        this.delwarp.run(this.server, new CommandSource(this.ess, this.player), this.delwarp.getName(), args);
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    /**
     * Empties the warp store between tests through {@code Warps#removeWarp}, the path a delete takes in production: it
     * cancels a write that a test scheduled moments ago and deletes the warp's file, so nothing is left queued to
     * recreate that file after this and seed the next test with a warp it did not set.
     */
    private void removeAllWarps() throws Exception {
        for (final String name : this.ess.getWarps().getList()) {
            this.ess.getWarps().removeWarp(name);
        }
        this.ess.getWarps().reloadConfig();
        assertEquals(Collections.emptyList(), this.ess.getWarps().getList(),
                "the warp store still holds a warp after teardown, so the next test starts with a warp it did not set");
    }

    /**
     * Sets {@code newbies.spawnpoint}, which decides where first join sends a player and is read live from the
     * configuration. The classes that do not test first join set it to {@code none} so a real join handled in the
     * background cannot add a teleport of its own to the recorded events.
     *
     * @param name the warp name first join resolves, or {@code none}
     */
    private void setNewbieSpawn(final String name) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("newbies.spawnpoint", name);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so newbies.spawnpoint cannot be set for the test", ex);
        }
    }

    /**
     * Flips {@code per-warp-permission}, which {@code Settings} reads from its live configuration on
     * every call, so the gate can be exercised without reloading the plugin.
     *
     * @param value whether per-warp permissions are enforced
     */
    private void setPerWarpPermission(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("per-warp-permission", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so per-warp-permission cannot be toggled", ex);
        }
    }

    private String collectMessages() {
        final StringBuilder builder = new StringBuilder();
        String message = this.player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = this.player.nextMessage();
        }
        return builder.toString();
    }

    private void assertSameBlock(final Location expected, final Location actual, final String message) {
        assertNotNull(actual, message);
        assertNotNull(actual.getWorld(), message + " (the location has no world)");
        assertEquals(expected.getWorld().getName(), actual.getWorld().getName(), message);
        assertEquals(expected.getBlockX(), actual.getBlockX(), message);
        assertEquals(expected.getBlockY(), actual.getBlockY(), message);
        assertEquals(expected.getBlockZ(), actual.getBlockZ(), message);
    }

    /**
     * Records the warp modifications the commands fire, so a case can name the path a command took: a create and an
     * update of the same warp write the same file, and only the event says which the sender's node bought.
     */
    public static class WarpModifyRecorder implements Listener {
        private final List<WarpModifyEvent> events = Collections.synchronizedList(new ArrayList<WarpModifyEvent>());

        @EventHandler
        public void onWarpModify(final WarpModifyEvent event) {
            this.events.add(event);
        }

        public void clear() {
            this.events.clear();
        }

        public List<WarpModifyEvent> events() {
            return new ArrayList<>(this.events);
        }

        public WarpModifyEvent onlyEvent() {
            assertEquals(1, this.events.size(), "expected exactly one warp modification so the path the command took can be read");
            return this.events.get(0);
        }
    }

    /**
     * Records the teleport targets {@code AsyncTeleport} resolves, so an assertion can name the
     * location the warp lookup produced rather than the spot teleport safety settles on.
     */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
        }

        public void clear() {
            this.preTeleports.clear();
        }

        public List<PreTeleportEvent> preTeleports() {
            return new ArrayList<>(this.preTeleports);
        }

        public PreTeleportEvent onlyPreTeleport() {
            assertEquals(1, this.preTeleports.size(), "expected exactly one teleport so the resolved warp location can be read: if the command skipped AsyncTeleport#warp, there is no target to check");
            return this.preTeleports.get(0);
        }
    }
}
