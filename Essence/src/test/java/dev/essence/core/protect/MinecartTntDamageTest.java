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
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the exemption that lets a player take minecart-TNT damage, which is the permission node {@code plugin.yml}
 * declares for it: {@code essence.protect.damage.tnt-minecraft}. The setting that cancels the damage is
 * {@code protect.prevent.tnt-minecart-playerdamage}, and the node an admin grants is the one the manifest publishes,
 * so the listener has to ask for that name - asking for the config key's spelling instead left a node that does
 * nothing and a rank that could never be damaged by a minecart.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MinecartTntDamageTest {

    private static final String NODE = "essence.protect.damage.tnt-minecraft";

    private ServerMock server;
    private Essence ess;
    private EssenceProtectEntityListener listener;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("protectWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.listener = new EssenceProtectEntityListener(
                new MinecartProtection(this.ess, ProtectConfig.prevent_tntminecart_playerdmg));
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void theDeclaredNodeLetsMinecartTntDamageThrough() {
        final PlayerMock player = this.server.addPlayer("Exempt");

        assertTrue(this.cancelled(player), "the setting on its own protects a player who holds nothing");
        player.addAttachment(this.ess, NODE, true);
        assertFalse(this.cancelled(player), "the node plugin.yml declares for this is what exempts the damage");
    }

    /** Whether the listener cancels a minecart's damage to this player. */
    private boolean cancelled(final PlayerMock player) {
        final ExplosiveMinecart cart = Mockito.mock(ExplosiveMinecart.class);
        final EntityDamageByEntityEvent event =
                new EntityDamageByEntityEvent(cart, player, DamageCause.ENTITY_EXPLOSION, 5.0);
        this.listener.onEntityDamage(event);
        return event.isCancelled();
    }

    /** Protection settings with the minecart damage switch on and everything else off. */
    private static final class MinecartProtection implements IProtect {

        private final Essence ess;
        private final ProtectConfig enabled;

        private MinecartProtection(final Essence ess, final ProtectConfig enabled) {
            this.ess = ess;
            this.enabled = enabled;
        }

        @Override
        public boolean getSettingBool(final ProtectConfig protectConfig) {
            return protectConfig == this.enabled;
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
