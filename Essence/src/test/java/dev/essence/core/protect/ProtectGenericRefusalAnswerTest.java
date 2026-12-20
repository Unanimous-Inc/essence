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
package dev.essence.core.protect;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Projectile;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Pins what the player is told when one of the five remaining player-facing {@code core.protect} refusals drops their
 * action: emptying a water bucket, lighting a fire, lighting a portal, and either shape of PvP.
 *
 * <p>Each of those handlers cancels its event and says nothing — {@code
 * EssenceProtectBlockListener#onBlockIgnite:42-61}, {@code #onBucketEmpty:131-136} and {@code
 * EssenceProtectEntityListener}'s PvP branches — while each names the player who acted: {@code getPlayer()} on the
 * block events, and the damager or the projectile's shooter on the damage events. One generic key answers all five,
 * because the sentence is the same and only the action names differ.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ProtectGenericRefusalAnswerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private EssenceProtectBlockListener blockListener;
    private EssenceProtectEntityListener entityListener;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("protectGenericWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        final IProtect prot = new GenericProtection(this.ess);
        this.blockListener = new EssenceProtectBlockListener(prot);
        this.entityListener = new EssenceProtectEntityListener(prot);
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

    @Test
    public void thePlayerWhoseWaterBucketIsRefusedIsToldWhy() {
        final PlayerMock filler = this.server.addPlayer("bucketFiller");
        final PlayerBucketEmptyEvent event = new PlayerBucketEmptyEvent(filler, this.block(Material.WATER),
                this.block(Material.STONE), BlockFace.UP, Material.WATER_BUCKET, null);
        this.blockListener.onBucketEmpty(event);
        this.refusedAndAnswered(event.isCancelled(), filler, "empty a bucket");
    }

    @Test
    public void thePlayerWhoseFireIsRefusedIsToldWhy() {
        final PlayerMock lighter = this.server.addPlayer("fireLighter");
        final BlockIgniteEvent event = new BlockIgniteEvent(this.block(Material.STONE),
                BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL, lighter);
        this.blockListener.onBlockIgnite(event);
        this.refusedAndAnswered(event.isCancelled(), lighter, "light a fire");
    }

    @Test
    public void thePlayerWhosePortalIsRefusedIsToldWhy() {
        final PlayerMock lighter = this.server.addPlayer("portalLighter");
        final BlockIgniteEvent event = new BlockIgniteEvent(this.block(Material.OBSIDIAN),
                BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL, lighter);
        this.blockListener.onBlockIgnite(event);
        this.refusedAndAnswered(event.isCancelled(), lighter, "light a portal");
    }

    @Test
    public void thePlayerWhoseHitIsRefusedIsToldWhy() {
        final PlayerMock attacker = this.server.addPlayer("pvpAttacker");
        final PlayerMock target = this.server.addPlayer("pvpTarget");
        final EntityDamageByEntityEvent event = new EntityDamageByEntityEvent(attacker, target,
                EntityDamageEvent.DamageCause.ENTITY_ATTACK, 4.0);
        this.entityListener.onEntityDamage(event);
        this.refusedAndAnswered(event.isCancelled(), attacker, "hit a player");
    }

    @Test
    public void thePlayerWhoseArrowIsRefusedIsToldWhy() {
        final PlayerMock shooter = this.server.addPlayer("pvpShooter");
        final PlayerMock target = this.server.addPlayer("pvpArrowTarget");
        final Projectile arrow = Mockito.mock(Projectile.class);
        when(arrow.getShooter()).thenReturn(shooter);
        final EntityDamageByEntityEvent event = new EntityDamageByEntityEvent(arrow, target,
                EntityDamageEvent.DamageCause.PROJECTILE, 4.0);
        this.entityListener.onEntityDamage(event);
        this.refusedAndAnswered(event.isCancelled(), shooter, "hit a player");
    }

    private void refusedAndAnswered(final boolean cancelled, final PlayerMock actor, final String action) {
        assertTrue(cancelled, "the " + action + " was allowed although the protection is on: this case needs the"
                + " action refused before it can say anything about what the player is told");
        final String said = this.messages(actor).replaceAll("\u00a7.", "");
        assertTrue(said.contains("not permitted to " + action),
                "the player who tried to " + action + " was told " + (said.isEmpty() ? "nothing" : said) + ": the"
                        + " action did nothing and no line named the rule, so the server looks like it ignored the"
                        + " click");
    }

    private Block block(final Material material) {
        final Block below = Mockito.mock(Block.class);
        when(below.getType()).thenReturn(Material.STONE);
        final Block block = Mockito.mock(Block.class);
        when(block.getType()).thenReturn(material);
        when(block.getWorld()).thenReturn(this.world);
        when(block.getRelative(BlockFace.DOWN)).thenReturn(below);
        return block;
    }

    private String messages(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    /** Protection settings with the five generic switches on and everything else off. */
    private static final class GenericProtection implements IProtect {

        private final Essence ess;

        private GenericProtection(final Essence ess) {
            this.ess = ess;
        }

        @Override
        public boolean getSettingBool(final ProtectConfig protectConfig) {
            return protectConfig == ProtectConfig.prevent_water_bucket_flow
                    || protectConfig == ProtectConfig.prevent_flint_fire
                    || protectConfig == ProtectConfig.prevent_portal_creation
                    || protectConfig == ProtectConfig.disable_pvp;
        }

        @Override
        public String getSettingString(final ProtectConfig protectConfig) {
            return null;
        }

        @Override
        public Essence getEssence() {
            return this.ess;
        }

        @Override
        public Map<ProtectConfig, Boolean> getSettingsBoolean() {
            return Collections.emptyMap();
        }

        @Override
        public Map<ProtectConfig, String> getSettingsString() {
            return Collections.emptyMap();
        }

        @Override
        public Map<ProtectConfig, List<Material>> getSettingsList() {
            return Collections.emptyMap();
        }
    }
}
