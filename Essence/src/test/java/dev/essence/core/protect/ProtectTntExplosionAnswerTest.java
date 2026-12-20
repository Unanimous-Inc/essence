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
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Pins what the player who lit TNT is told when {@code protect.prevent.tnt-explosion} eats the explosion.
 *
 * <p>{@code EssenceProtectEntityListener#onEntityExplode} cancels the {@code EntityExplodeEvent} and says nothing
 * ({@code :182-184}). The block was consumed when it was primed, the entity is gone, no explosion happens, and the
 * only person who can be told — the one {@code TNTPrimed#getSource} names — is left to conclude the server ate their
 * TNT. The package contains no {@code sendTl} call at all, so this is not a missed branch; the sentence never existed.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ProtectTntExplosionAnswerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private EssenceProtectEntityListener listener;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("protectTntWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.listener = new EssenceProtectEntityListener(new TntProtection(this.ess));
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void thePlayerWhoLitTheTntIsToldItDidNotExplode() {
        final PlayerMock lighter = this.server.addPlayer("tntLighter");

        final EntityExplodeEvent event = this.explode(lighter);

        assertTrue(event.isCancelled(),
                "the TNT exploded although protect.prevent.tnt-explosion is on: this case needs the block consumed"
                        + " and the explosion refused before it can say anything about what the player is told");
        final String said = this.messages(lighter);
        assertTrue(said.contains("did not explode"),
                "the player who lit the TNT was told " + (said.isEmpty() ? "nothing" : said) + ": the block was"
                        + " consumed, nothing exploded and no line named the rule, so the server looks like it ate"
                        + " their TNT");
    }

    /**
     * Fires the explosion a primed block raises, from a {@code TNTPrimed} whose source is the player who lit it — the
     * one handle the API gives on that player at the moment the explosion is refused.
     */
    private EntityExplodeEvent explode(final PlayerMock lighter) {
        final TNTPrimed tnt = Mockito.mock(TNTPrimed.class);
        when(tnt.getSource()).thenReturn(lighter);
        final List<Block> blocks = new ArrayList<>();
        final Location at = new Location(this.world, 8.0, 64.0, 8.0);
        final EntityExplodeEvent event = new EntityExplodeEvent(tnt, at, blocks, 4.0F, ExplosionResult.DESTROY);
        this.listener.onEntityExplode(event);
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

    /** Protection settings with the primed-TNT switch on and everything else off. */
    private static final class TntProtection implements IProtect {

        private final Essence ess;

        private TntProtection(final Essence ess) {
            this.ess = ess;
        }

        @Override
        public boolean getSettingBool(final ProtectConfig protectConfig) {
            return protectConfig == ProtectConfig.prevent_tnt_explosion;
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
