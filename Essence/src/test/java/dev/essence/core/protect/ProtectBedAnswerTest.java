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
 * Pins what the player whose bed is refused is told when {@code protect.prevent.bed-explosion} cancels the click.
 *
 * <p>{@code EssenceProtectBlockListener#onPlayerInteract} cancels the {@code PlayerInteractEvent} on a bed outside the
 * Overworld and says nothing ({@code :152-165}). The player clicked their bed to sleep, the bed neither set their spawn
 * nor blew up, and the click does not count — with the one person who acted named by the event itself.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ProtectBedAnswerTest {

    private ServerMock server;
    private Essence ess;
    private World nether;
    private EssenceProtectBlockListener listener;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("protectBedOverworld");
        this.nether = Mockito.mock(World.class);
        when(this.nether.getEnvironment()).thenReturn(World.Environment.NETHER);
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.listener = new EssenceProtectBlockListener(new BedProtection(this.ess));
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
    public void thePlayerWhoseBedIsRefusedIsToldWhy() {
        final PlayerMock sleeper = this.server.addPlayer("bedSleeper");

        final PlayerInteractEvent event = this.clickBed(sleeper);

        assertTrue(event.isCancelled(),
                "the bed was set off although protect.prevent.bed-explosion is on: this case needs the click refused"
                        + " before it can say anything about what the player is told");
        final String said = this.messages(sleeper);
        assertTrue(said.contains("did not explode"),
                "the player who clicked the bed was told " + (said.isEmpty() ? "nothing" : said) + ": no spawn was"
                        + " set, no explosion happened and no line named the rule, so the server looks like it"
                        + " swallowed the click");
    }

    /** Fires the click a bed receives outside the Overworld, the shape {@code :152-165} refuses. */
    private PlayerInteractEvent clickBed(final PlayerMock sleeper) {
        final Block block = Mockito.mock(Block.class);
        when(block.getType()).thenReturn(Material.RED_BED);
        when(block.getWorld()).thenReturn(this.nether);
        final PlayerInteractEvent event = new PlayerInteractEvent(sleeper, Action.RIGHT_CLICK_BLOCK, null, block,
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

    /** Protection settings with the bed switch on and everything else off. */
    private static final class BedProtection implements IProtect {

        private final Essence ess;

        private BedProtection(final Essence ess) {
            this.ess = ess;
        }

        @Override
        public boolean getSettingBool(final ProtectConfig protectConfig) {
            return protectConfig == ProtectConfig.prevent_bed_explosion;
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
