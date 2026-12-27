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
package dev.essence.core.claims;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the claims module: the wand selects two corners, {@code /claim create} writes {@code claims.yml} and charges
 * the price per block, untrusted players cannot build, open containers or fight inside a claim, trust opens the build
 * and container permissions, PvP follows the pvp flag, sell/buy moves the claim and the money, and the
 * {@code modules.claims.enabled} switch refuses the command and stops the protection listener.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ClaimsModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("claimWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
        this.world.getBlockAt(10, 60, 10).setType(Material.STONE);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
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
            Files.deleteIfExists(claimsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear claims.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void theWandSelectionCreatesAClaimAndWritesItToTheFile() throws Exception {
        configure("0", "10000");
        final PlayerMock player = this.player("claim_owner", 12, 62, 12, "essence.claim");
        select(player, 10, 60, 10, 14, 64, 14);

        Essence.TESTING = false;
        try {
            send(player, "claim create home");
            final String said = plain(drain(player));
            assertTrue(said.contains("Claimed home"),
                    "the owner was not told the claim was created: [" + said + "]");
            final Claim claim = this.ess.getClaims().get("home");
            assertNotNull(claim, "the claim was not served after /claim create home");
            assertEquals(player.getUniqueId(), claim.getOwner(), "the claim is owned by the wrong player");
            assertEquals(125L, claim.blocks(), "the claim did not cover the selected 5x5x5 area");
            final String file = readClaimsFile();
            assertTrue(file.contains("home:"), "claims.yml does not hold the claim: [" + file + "]");
            assertTrue(file.contains("owner: " + player.getUniqueId()), "claims.yml does not record the owner");
            assertTrue(file.contains("world: claimWorld"), "claims.yml does not record the world");
            assertTrue(file.contains("build: true"), "claims.yml does not record the default build flag");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void creatingAClaimChargesThePricePerBlock() throws Exception {
        configure("2", "10000");
        final PlayerMock player = this.player("claim_payer", 12, 62, 12, "essence.claim");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.valueOf(1000));
        select(player, 10, 60, 10, 11, 61, 11);

        Essence.TESTING = false;
        try {
            send(player, "claim create plot");
            final String said = plain(drain(player));
            assertNotNull(this.ess.getClaims().get("plot"), "the claim was not created: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("984")) == 0,
                    "an 8-block claim at 2 per block charged " + user.getMoney() + " instead of 984");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSelectionLargerThanMaxAreaIsRefusedAndNothingIsWritten() throws Exception {
        configure("0", "10");
        final PlayerMock player = this.player("claim_big", 12, 62, 12, "essence.claim");
        select(player, 10, 60, 10, 14, 64, 14);

        Essence.TESTING = false;
        try {
            send(player, "claim create huge");
            final String said = plain(drain(player));
            assertTrue(said.contains("at most 10"),
                    "the oversized claim was not refused with the area cap: [" + said + "]");
            assertNull(this.ess.getClaims().get("huge"), "the oversized claim was still created");
            assertFalse(claimsFile().exists() && readClaimsFile().contains("huge"),
                    "the oversized claim was written to claims.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anOverlappingClaimIsRefused() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_owner_one", 12, 62, 12, "essence.claim");
        select(owner, 10, 60, 10, 14, 64, 14);
        final PlayerMock other = this.player("claim_owner_two", 16, 62, 16, "essence.claim");
        select(other, 13, 60, 13, 17, 64, 17);

        Essence.TESTING = false;
        try {
            send(owner, "claim create first");
            drain(owner);
            send(other, "claim create second");
            final String said = plain(drain(other));
            assertTrue(said.contains("overlaps the claim first"),
                    "the overlapping claim was not refused naming the existing claim: [" + said + "]");
            assertNull(this.ess.getClaims().get("second"), "the overlapping claim was created anyway");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anUntrustedPlayerCannotBreakOrPlaceInsideTheClaimAndIsToldWhy() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_owner_break", 12, 62, 12, "essence.claim");
        createClaim(owner);
        final PlayerMock outsider = this.player("claim_outsider", 12, 62, 12, "essence.claim");
        final Block target = this.world.getBlockAt(12, 61, 12);
        target.setType(Material.STONE);

        Essence.TESTING = false;
        try {
            final BlockBreakEvent breakEvent = new BlockBreakEvent(target, outsider);
            this.server.getPluginManager().callEvent(breakEvent);
            assertTrue(breakEvent.isCancelled(), "an untrusted player broke a block inside the claim");
            final String said = plain(drain(outsider));
            assertTrue(said.contains("cannot build inside the claim home"),
                    "the refused break did not tell the player why: [" + said + "]");

            final BlockPlaceEvent placeEvent = new BlockPlaceEvent(target, target.getState(),
                    this.world.getBlockAt(12, 60, 12), new ItemStack(Material.STONE), outsider, true,
                    EquipmentSlot.HAND);
            this.server.getPluginManager().callEvent(placeEvent);
            assertTrue(placeEvent.isCancelled(), "an untrusted player placed a block inside the claim");

            final BlockBreakEvent ownerBreak = new BlockBreakEvent(target, owner);
            this.server.getPluginManager().callEvent(ownerBreak);
            assertFalse(ownerBreak.isCancelled(), "the claim owner could not break a block in their own claim");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void trustLetsAPlayerBuildInsideTheClaim() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_owner_trust", 12, 62, 12, "essence.claim");
        final PlayerMock friend = this.player("claim_friend", 12, 62, 12, "essence.claim");
        createClaim(owner);

        Essence.TESTING = false;
        try {
            send(owner, "claim trust claim_friend");
            final String said = plain(drain(owner));
            assertTrue(said.contains("Trusted claim_friend"),
                    "the owner was not told the trust was recorded: [" + said + "]");
            assertTrue(readClaimsFile().contains(friend.getUniqueId().toString()),
                    "claims.yml does not hold the trusted player's UUID");
            assertTrue(this.ess.getClaims().get("home").isTrustedFor(friend.getUniqueId(), "build"),
                    "the trusted player lost the build permission");
            final BlockBreakEvent event = new BlockBreakEvent(this.world.getBlockAt(12, 61, 12), friend);
            this.server.getPluginManager().callEvent(event);
            assertFalse(event.isCancelled(), "a trusted player could not break a block inside the claim");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aContainerIsProtectedUnlessTrustedWithContainers() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_owner_chest", 12, 62, 12, "essence.claim");
        final PlayerMock outsider = this.player("claim_chest_outsider", 12, 62, 12, "essence.claim");
        final PlayerMock friend = this.player("claim_chest_friend", 12, 62, 12, "essence.claim");
        createClaim(owner);
        final Block chest = this.world.getBlockAt(12, 61, 12);
        chest.setType(Material.CHEST);

        Essence.TESTING = false;
        try {
            final PlayerInteractEvent denied = new PlayerInteractEvent(outsider, Action.RIGHT_CLICK_BLOCK, null, chest,
                    BlockFace.UP);
            this.server.getPluginManager().callEvent(denied);
            assertTrue(denied.isCancelled(), "an untrusted player opened a chest inside the claim");
            final String said = plain(drain(outsider));
            assertTrue(said.contains("cannot open containers inside the claim home"),
                    "the refused container was not named to the player: [" + said + "]");

            send(owner, "claim trust claim_chest_friend containers");
            drain(owner);
            final PlayerInteractEvent allowed = new PlayerInteractEvent(friend, Action.RIGHT_CLICK_BLOCK, null, chest,
                    BlockFace.UP);
            this.server.getPluginManager().callEvent(allowed);
            assertFalse(allowed.isCancelled(), "a player trusted for containers could not open the chest");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void pvpInsideAClaimFollowsThePvpFlag() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_owner_pvp", 12, 62, 12, "essence.claim");
        final PlayerMock attacker = this.player("claim_pvp_attacker", 12, 62, 12, "essence.claim");
        createClaim(owner);
        this.ess.getUser(owner).resetInvulnerabilityAfterTeleport();
        this.ess.getUser(attacker).resetInvulnerabilityAfterTeleport();
        this.ess.getUser(owner).setLastLogin(0L);
        this.ess.getUser(attacker).setLastLogin(0L);

        final ClaimListener listener = new ClaimListener(this.ess, this.ess.getClaims());
        Essence.TESTING = false;
        try {
            final EntityDamageByEntityEvent off = new EntityDamageByEntityEvent(attacker, owner,
                    EntityDamageEvent.DamageCause.ENTITY_ATTACK, 4.0);
            listener.onEntityDamage(off);
            assertTrue(off.isCancelled(), "PvP was allowed inside a claim with the pvp flag off");
            final String said = plain(drain(attacker));
            assertTrue(said.contains("PvP is off inside the claim home"),
                    "the refused PvP was not named to the attacker: [" + said + "]");

            send(owner, "claim flag pvp true");
            drain(owner);
            assertTrue(this.ess.getClaims().get("home").isPvpAllowed(),
                    "/claim flag pvp true did not change the claim flag");
            final EntityDamageByEntityEvent on = new EntityDamageByEntityEvent(attacker, owner,
                    EntityDamageEvent.DamageCause.ENTITY_ATTACK, 4.0);
            listener.onEntityDamage(on);
            assertFalse(on.isCancelled(), "PvP was still refused after the claim pvp flag was turned on");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void sellingAndBuyingMovesTheClaimAndTheMoney() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_seller", 12, 62, 12, "essence.claim");
        final PlayerMock buyer = this.player("claim_buyer", 12, 62, 12, "essence.claim");
        final User ownerUser = this.ess.getUser(owner);
        final User buyerUser = this.ess.getUser(buyer);
        ownerUser.setMoney(BigDecimal.ZERO);
        buyerUser.setMoney(BigDecimal.valueOf(1000));
        createClaim(owner);

        Essence.TESTING = false;
        try {
            send(owner, "claim sell 250");
            final String listed = plain(drain(owner));
            assertTrue(listed.contains("for sale at"),
                    "the owner was not told the claim was listed: [" + listed + "]");
            assertTrue(this.ess.getClaims().get("home").isForSale(), "the claim is not for sale after /claim sell");

            send(buyer, "claim buy home");
            final String bought = plain(drain(buyer));
            assertTrue(bought.contains("Bought home"),
                    "the buyer was not told the purchase completed: [" + bought + "]");
            assertEquals(buyer.getUniqueId(), this.ess.getClaims().get("home").getOwner(),
                    "the claim owner did not move to the buyer");
            assertTrue(ownerUser.getMoney().compareTo(new BigDecimal("250")) == 0,
                    "the seller was paid " + ownerUser.getMoney() + " instead of 250");
            assertTrue(buyerUser.getMoney().compareTo(new BigDecimal("750")) == 0,
                    "the buyer holds " + buyerUser.getMoney() + " instead of 750 after paying 250");
            assertEquals(buyer.getUniqueId().toString(), this.ess.getClaims().get("home").getOwner().toString(),
                    "claims.yml did not record the new owner");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesClaimsAndStopsProtecting() throws Exception {
        final PlayerMock outsider = this.player("claim_mod_off", 12, 62, 12, "essence.claim");
        writeModuleEnabled("claims", false);
        this.ess.reload();
        writeClaimsFile("claims:\n"
                + "  home:\n"
                + "    owner: 00000000-0000-0000-0000-000000000001\n"
                + "    owner-name: someoneelse\n"
                + "    world: claimWorld\n"
                + "    min: {x: 10, y: 60, z: 10}\n"
                + "    max: {x: 14, y: 64, z: 14}\n"
                + "    flags: {build: true, containers: true, pvp: false}\n"
                + "    for-sale: 0\n");
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(outsider, "claim list");
            final String refusal = plain(drain(outsider));
            assertTrue(refusal.contains("disabled"),
                    "with the claims module off /claim was not refused as disabled: [" + refusal + "]");

            final BlockBreakEvent event = new BlockBreakEvent(this.world.getBlockAt(12, 61, 12), outsider);
            this.server.getPluginManager().callEvent(event);
            assertFalse(event.isCancelled(),
                    "with the claims module off the claim protection listener was still hearing block breaks");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void infoAndListNameTheOwnedClaim() throws Exception {
        configure("0", "10000");
        final PlayerMock owner = this.player("claim_info_owner", 12, 62, 12, "essence.claim");
        createClaim(owner);

        Essence.TESTING = false;
        try {
            send(owner, "claim info");
            final String info = plain(drain(owner));
            assertTrue(info.contains("Claim home"), "the claim info did not name the claim: [" + info + "]");
            assertTrue(info.contains("125 blocks"), "the claim info did not show the block count: [" + info + "]");

            send(owner, "claim list");
            final String list = plain(drain(owner));
            assertTrue(list.contains("home"), "the claim list did not name the owned claim: [" + list + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void createClaim(final PlayerMock claimOwner) {
        select(claimOwner, 10, 60, 10, 14, 64, 14);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            send(claimOwner, "claim create home");
            final String said = plain(drain(claimOwner));
            assertNotNull(this.ess.getClaims().get("home"), "the fixture could not create the claim: [" + said + "]");
        } finally {
            Essence.TESTING = testing;
        }
    }

    private PlayerMock player(final String name, final int x, final int y, final int z, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
        this.attachments.add(player.addAttachment(this.ess, "essence.build", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.use", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.pvpdelay.exempt", true));
        player.teleport(new Location(this.world, x, y, z));
        player.setHealth(20.0D);
        return player;
    }

    private void select(final PlayerMock player, final int x1, final int y1, final int z1, final int x2, final int y2,
            final int z2) {
        final org.bukkit.inventory.ItemStack wand = ClaimListener.wand();
        assertTrue(ClaimListener.isWand(wand), "fixture: the wand factory item is not recognised as a claim wand");
        assertTrue(this.ess.getModules().isEnabled("claims"), "fixture: the claims module is not enabled");
        player.getInventory().setItemInMainHand(wand);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            final PlayerInteractEvent first = new PlayerInteractEvent(player, Action.LEFT_CLICK_BLOCK, wand,
                    this.world.getBlockAt(x1, y1, z1), BlockFace.UP);
            this.server.getPluginManager().callEvent(first);
            assertTrue(first.isCancelled(), "fixture: the claim wand listener did not hear the first corner click");
            final PlayerInteractEvent second = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, wand,
                    this.world.getBlockAt(x2, y2, z2), BlockFace.UP);
            this.server.getPluginManager().callEvent(second);
            assertTrue(second.isCancelled(), "fixture: the claim wand listener did not hear the second corner click");
        } finally {
            Essence.TESTING = testing;
        }
        drain(player);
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

    private File claimsFile() {
        return new File(this.ess.getDataFolder(), "claims.yml");
    }

    private String readClaimsFile() {
        try {
            return new String(Files.readAllBytes(claimsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("claims.yml was never written", ex);
        }
    }

    private void writeClaimsFile(final String yaml) {
        try {
            Files.write(claimsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write claims.yml for the case", ex);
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

    private void configure(final String pricePerBlock, final String maxArea) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("claims.price-per-block", pricePerBlock);
        config.set("claims.max-area", Integer.parseInt(maxArea));
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
        this.ess.reload();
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
