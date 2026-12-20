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
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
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
 * Pins what the player whose charged respawn anchor is refused is told when
 * {@code protect.prevent.respawn-anchor-explosion} cancels the click.
 *
 * <p>{@code EssenceProtectBlockListener_1_16_R1#onPlayerInteract} cancels the {@code PlayerInteractEvent} and says
 * nothing ({@code :21-37}). The anchor was charged with glowstone, the click was meant to set the respawn point or to
 * set it off, and nothing happens — the click simply does not count. The actor is named by the event itself
 * ({@code event.getPlayer()}), so unlike the primed-TNT refusal the reader needed no lookup at all.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ProtectRespawnAnchorAnswerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private EssenceProtectBlockListener_1_16_R1 listener;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("protectAnchorWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.listener = new EssenceProtectBlockListener_1_16_R1(new AnchorProtection(this.ess));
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
    public void thePlayerWhoseAnchorIsRefusedIsToldWhy() {
        final PlayerMock clicker = this.server.addPlayer("anchorClicker");

        final PlayerInteractEvent event = this.clickChargedAnchor(clicker);

        assertTrue(event.isCancelled(),
                "the respawn anchor was set off although protect.prevent.respawn-anchor-explosion is on: this case"
                        + " needs the click refused before it can say anything about what the player is told");
        final String said = this.messages(clicker);
        assertTrue(said.contains("respawn anchor"),
                "the player who clicked the anchor was told " + (said.isEmpty() ? "nothing" : said) + ": their charged"
                        + " anchor neither set their spawn nor exploded, the glowstone is still spent and no line named"
                        + " the rule, so the server looks like it swallowed the click");
    }

    /**
     * Fires the click a charged anchor outside the Nether receives: a bare right-click, carrying no glowstone, in a
     * normal world — the one shape {@code :31-35} refuses.
     */
    private PlayerInteractEvent clickChargedAnchor(final PlayerMock clicker) {
        final RespawnAnchor data = Mockito.mock(RespawnAnchor.class);
        when(data.getCharges()).thenReturn(1);
        when(data.getMaximumCharges()).thenReturn(4);
        final Block block = Mockito.mock(Block.class);
        when(block.getType()).thenReturn(Material.RESPAWN_ANCHOR);
        when(block.getWorld()).thenReturn(this.world);
        when(block.getBlockData()).thenReturn(data);
        final PlayerInteractEvent event = new PlayerInteractEvent(clicker, Action.RIGHT_CLICK_BLOCK, null, block,
                BlockFace.UP);
        this.listener.onPlayerInteract(event);
        return event;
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

    /** Protection settings with the respawn-anchor switch on and everything else off. */
    private static final class AnchorProtection implements IProtect {

        private final Essence ess;

        private AnchorProtection(final Essence ess) {
            this.ess = ess;
        }

        @Override
        public boolean getSettingBool(final ProtectConfig protectConfig) {
            return protectConfig == ProtectConfig.prevent_respawn_anchor_explosion;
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
