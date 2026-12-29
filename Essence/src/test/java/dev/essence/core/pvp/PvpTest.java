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
package dev.essence.core.pvp;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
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
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the PvP rules: a world with PvP off cancels player-vs-player hits and tells the attacker, a bypass holder
 * still hits, the module switch stops the listener, a claim's own pvp flag decides inside it, and a refused write
 * leaves the world's setting untouched and tells the admin.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PvpTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;
    private byte[] shippedPvp;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("pvpWorld");
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
            this.shippedPvp = Files.readAllBytes(new File(this.ess.getDataFolder(), Pvp.FILE_NAME).toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the files the plugin wrote", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @BeforeEach
    public void restoreFiles() throws IOException {
        final Path path = new File(this.ess.getDataFolder(), Pvp.FILE_NAME).toPath();
        if (Files.isDirectory(path)) {
            Files.delete(path);
        }
        Files.write(path, this.shippedPvp);
        Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        this.ess.reload();
    }

    @AfterEach
    public void cleanup() throws IOException {
        for (final PlayerMock player : this.server.getOnlinePlayers()) {
            player.disconnect();
        }
        this.restoreFiles();
    }

    @Test
    public void aWorldWithPvpOffCancelsTheHitAndTellsTheAttacker() throws Exception {
        final PlayerMock attacker = this.player("pvp_attacker_one");
        final PlayerMock victim = this.player("pvp_victim_one");
        this.ess.getPvp().setWorld("pvpWorld", false);

        final EntityDamageByEntityEvent hit = this.hit(attacker, victim);

        assertTrue(hit.isCancelled(),
                "a player-vs-player hit landed in a world whose PvP is off");
        final String told = this.drain(attacker);
        assertTrue(told.contains("PvP is off here"),
                "the attacker was not told why the hit was refused: " + told);
    }

    @Test
    public void aBypassHolderStillHitsWherePvpIsOff() throws Exception {
        final PlayerMock attacker = this.player("pvp_attacker_two");
        final PlayerMock victim = this.player("pvp_victim_two");
        attacker.addAttachment(this.ess, "essence.pvp.bypass", true);
        this.ess.getPvp().setWorld("pvpWorld", false);

        final EntityDamageByEntityEvent hit = this.hit(attacker, victim);

        assertFalse(hit.isCancelled(),
                "a holder of essence.pvp.bypass was refused in a world with PvP off");
    }

    @Test
    public void theModuleSwitchStopsTheListener() throws Exception {
        final PlayerMock attacker = this.player("pvp_attacker_three");
        final PlayerMock victim = this.player("pvp_victim_three");
        this.ess.getPvp().setWorld("pvpWorld", false);
        this.setModule(false);

        final EntityDamageByEntityEvent hit = this.hit(attacker, victim);

        assertFalse(hit.isCancelled(),
                "modules.pvp.enabled is false, but the listener still cancelled the hit");
    }

    @Test
    public void aClaimsOwnPvpFlagDecidesInsideTheClaim() throws Exception {
        final PlayerMock attacker = this.player("pvp_attacker_four");
        final PlayerMock victim = this.player("pvp_victim_four");
        final World world = this.server.getWorld("pvpWorld");
        assertNotNull(world, "the fixture world is missing");
        final Location corner = new Location(world, 10.0D, 60.0D, 10.0D);
        final Location opposite = new Location(world, 20.0D, 70.0D, 20.0D);
        this.ess.getClaims().create("pvpclaim", attacker.getUniqueId(), attacker.getName(), corner, opposite);
        victim.teleport(new Location(world, 15.0D, 65.0D, 15.0D));

        final EntityDamageByEntityEvent hit = this.hit(attacker, victim);

        assertTrue(hit.isCancelled(),
                "a claim whose pvp flag is off still let a player-vs-player hit through");
    }

    @Test
    public void aRefusedWriteLeavesTheWorldSettingAndTellsTheAdmin() throws Exception {
        final PlayerMock admin = this.player("pvp_admin_five");
        this.grantAdmin(admin);
        final Path path = new File(this.ess.getDataFolder(), Pvp.FILE_NAME).toPath();
        Files.delete(path);
        Files.createDirectory(path);

        this.dispatch(admin, "pvp pvpWorld off");

        final String told = this.drain(admin);
        assertTrue(told.contains("could not be saved"),
                "the admin was not told the PvP setting could not be saved: " + told);
        assertTrue(this.ess.getPvp().isAllowed("pvpWorld"),
                "a refused write still turned PvP off for the world");
    }

    @Test
    public void theAdminTurnsPvpOffAndTheSettingIsServed() throws Exception {
        final PlayerMock admin = this.player("pvp_admin_six");
        this.grantAdmin(admin);

        this.dispatch(admin, "pvp pvpWorld off");

        assertFalse(this.ess.getPvp().isAllowed("pvpWorld"),
                "/pvp pvpWorld off did not turn PvP off for the world");
        final String told = this.drain(admin);
        assertTrue(told.contains("PvP is now off"),
                "the admin was not told PvP is now off: " + told);
    }

    @Test
    public void theBroaderPvpNodeAllowsTheChange() {
        final PlayerMock moderator = this.player("pvp_broad");
        moderator.addAttachment(this.ess, "essence.pvp", true);

        this.dispatch(moderator, "pvp pvpWorld off");

        assertFalse(this.ess.getPvp().isAllowed("pvpWorld"),
                "a holder of essence.pvp alone could not turn PvP off");
        final String told = this.drain(moderator);
        assertTrue(told.contains("PvP is now off"),
                "a holder of essence.pvp alone was not told the change landed: " + told);
    }

    @Test
    public void aPlayerWithNeitherPvpNodeIsRefused() {
        final PlayerMock nobody = this.player("pvp_none");

        this.dispatch(nobody, "pvp pvpWorld off");

        final String told = this.drain(nobody);
        assertTrue(told.contains("You do not have the"),
                "a player with neither PvP node was not refused: " + told);
        assertTrue(this.ess.getPvp().isAllowed("pvpWorld"),
                "a refused /pvp still changed the world setting");
    }

    private void grantAdmin(final PlayerMock player) {
        player.addAttachment(this.ess, "essence.pvp", true);
        player.addAttachment(this.ess, "essence.pvp.admin", true);
    }

    private PlayerMock player(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        while (player.nextMessage() != null) {
            // discard the join chatter
        }
        return player;
    }

    private EntityDamageByEntityEvent hit(final PlayerMock attacker, final PlayerMock victim) {
        final EntityDamageByEntityEvent hit = new EntityDamageByEntityEvent(attacker, victim,
                EntityDamageEvent.DamageCause.ENTITY_ATTACK, 4.0D);
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(hit);
        } finally {
            Essence.TESTING = true;
        }
        return hit;
    }

    private void setModule(final boolean enabled) throws IOException {
        final Path path = new File(this.ess.getDataFolder(), "config.yml").toPath();
        final org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(path.toFile());
        config.set("modules.pvp.enabled", enabled);
        config.save(path.toFile());
        this.ess.reload();
    }

    private void dispatch(final PlayerMock player, final String command) {
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, command);
        } finally {
            Essence.TESTING = true;
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder told = new StringBuilder();
        String line = player.nextMessage();
        while (line != null) {
            told.append(line).append('\n');
            line = player.nextMessage();
        }
        return told.toString();
    }
}
