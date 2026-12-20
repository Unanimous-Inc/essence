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
import dev.essence.core.User;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what {@code protect.prevent.water-bucket-flow} does.
 *
 * <p>The key was read by one branch of {@code onBlockFromTo} that asked a flowing block whether it was air. A
 * {@code BlockFromToEvent}'s block is the fluid the flow comes from, so that branch could never run and the key had no
 * way to change what a server does. It now answers a bucket being emptied: water only, because lava is the key next to
 * it in the config and the one below it in the flow checks.</p>
 */
public class ProtectBucketFlowTest {

    private ServerMock server;
    private IProtect prot;

    @BeforeEach
    public void mockSettings() {
        this.server = MockBukkit.mock();
        this.prot = mock(IProtect.class);
        when(this.prot.getSettingBool(any(ProtectConfig.class))).thenReturn(false);
        final Essence ess = mock(Essence.class);
        when(ess.getUser(any(Player.class))).thenReturn(mock(User.class));
        when(this.prot.getEssence()).thenReturn(ess);
        this.server.getPluginManager().registerEvents(new EssenceProtectBlockListener(this.prot), MockBukkit.createMockPlugin());
    }

    @AfterEach
    public void unmockServer() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    public void emptyingAWaterBucketIsRefusedWhenTheServerPreventsIt() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_water_bucket_flow)).thenReturn(true);

        final PlayerBucketEmptyEvent event = empty(Material.WATER_BUCKET);

        this.server.getPluginManager().callEvent(event);

        assertTrue(event.isCancelled(), "a water bucket was emptied although the server prevents water bucket flow:"
                + " protect.prevent.water-bucket-flow was read only by a BlockFromToEvent branch that asked whether the"
                + " source fluid was air, which it never is, so the key has never applied to anything");
    }

    @Test
    public void emptyingAWaterBucketIsAllowedWhenTheServerDoesNot() {
        final PlayerBucketEmptyEvent event = empty(Material.WATER_BUCKET);

        this.server.getPluginManager().callEvent(event);

        assertFalse(event.isCancelled(), "a water bucket was refused although the server does not prevent water bucket"
                + " flow, so a fix that cancels every bucket fails here");
    }

    @Test
    public void emptyingALavaBucketIsNotThisKeysBusiness() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_water_bucket_flow)).thenReturn(true);

        final PlayerBucketEmptyEvent event = empty(Material.LAVA_BUCKET);

        this.server.getPluginManager().callEvent(event);

        assertFalse(event.isCancelled(), "a lava bucket was refused by the water bucket key: the config has a separate"
                + " lava setting, and this one is named for water");
    }

    private PlayerBucketEmptyEvent empty(final Material bucket) {
        return new PlayerBucketEmptyEvent(mock(Player.class), mock(Block.class), BlockFace.UP, bucket, new ItemStack(bucket));
    }
}
