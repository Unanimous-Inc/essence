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

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockIgniteEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins which setting decides a fire whose block is obsidian, or stands on obsidian.
 *
 * <p>{@code EssenceProtectBlockListener#onBlockIgnite} tested the obsidian predicate first, set the cancellation from
 * {@code protect.prevent.portal-creation} alone and returned, above every cause rule. With the shipped defaults -
 * portal creation allowed, fire spread prevented - that meant every ignition on an obsidian surface escaped
 * {@code prevent.fire-spread}, {@code prevent.lava-fire-spread} and {@code prevent.lightning-fire-spread}, so fire
 * spread across obsidian on a server that had switched fire spread off. Portal creation still wins where it applies.</p>
 */
public class ProtectIgniteObsidianTest {

    private IProtect prot;

    @BeforeEach
    public void mockSettings() {
        this.prot = mock(IProtect.class);
        when(this.prot.getSettingBool(any(ProtectConfig.class))).thenReturn(false);
    }

    @Test
    public void fireOnAnObsidianSurfaceIsStoppedByFireSpreadPrevention() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_fire_spread)).thenReturn(true);
        when(this.prot.getSettingBool(ProtectConfig.prevent_portal_creation)).thenReturn(false);

        final BlockIgniteEvent spread = new BlockIgniteEvent(onObsidian(), BlockIgniteEvent.IgniteCause.SPREAD, (Block) null);

        new EssenceProtectBlockListener(this.prot).onBlockIgnite(spread);

        assertTrue(spread.isCancelled(), "a fire spread onto an obsidian floor was allowed although the server prevents"
                + " fire spread: the obsidian branch answers with protect.prevent.portal-creation alone and returns"
                + " above the cause rules, and that key ships false while fire spread ships true");
    }

    @Test
    public void portalPreventionStillStopsAnIgnitionOnObsidian() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_portal_creation)).thenReturn(true);
        when(this.prot.getSettingBool(ProtectConfig.prevent_fire_spread)).thenReturn(false);

        final BlockIgniteEvent flint = new BlockIgniteEvent(onObsidian(), BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL, (Block) null);

        new EssenceProtectBlockListener(this.prot).onBlockIgnite(flint);

        assertTrue(flint.isCancelled(), "a portal frame was lit while the server prevents portal creation: the obsidian"
                + " branch is what answers that, so a fix that deleted it instead of narrowing its answer fails here");
    }

    @Test
    public void anAllowedPortalIsStillAllowed() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_portal_creation)).thenReturn(false);
        when(this.prot.getSettingBool(ProtectConfig.prevent_flint_fire)).thenReturn(false);

        final BlockIgniteEvent flint = new BlockIgniteEvent(onObsidian(), BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL, (Block) null);

        new EssenceProtectBlockListener(this.prot).onBlockIgnite(flint);

        assertFalse(flint.isCancelled(), "lighting an obsidian frame was refused although both portal creation and flint"
                + " fire are allowed in the settings this case gives the listener");
    }

    private static Block onObsidian() {
        final Block below = mock(Block.class);
        when(below.getType()).thenReturn(Material.OBSIDIAN);
        final Block block = mock(Block.class);
        when(block.getType()).thenReturn(Material.AIR);
        when(block.getRelative(BlockFace.DOWN)).thenReturn(below);
        return block;
    }
}
