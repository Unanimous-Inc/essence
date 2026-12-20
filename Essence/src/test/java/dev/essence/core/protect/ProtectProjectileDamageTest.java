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

import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.Essence;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkull;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins which entity the fireball and wither skull damage preventions ask about.
 *
 * <p>{@code EssenceProtectEntityListener#onEntityDamage} tested {@code event.getEntity()} — the entity being hurt —
 * where every sibling in the same block tests {@code eAttack}, the damager it had already read. A fireball that hits a
 * player makes the player the event's entity and the fireball its damager, so {@code instanceof Fireball} was true only
 * when a fireball was the victim: {@code protect.prevent.fireball-playerdamage} and
 * {@code protect.prevent.witherskull-playerdamage} never stopped either projectile from hurting a player.</p>
 *
 * <p>The per-player waiver is pinned too: {@code essence.protect.damage.fireball} must still let that player take the
 * hit once the type check moves to the damager.</p>
 */
public class ProtectProjectileDamageTest {

    private IProtect prot;
    private Essence ess;
    private User victim;

    @BeforeEach
    public void mockSettings() {
        MockBukkit.mock();
        this.prot = mock(IProtect.class);
        this.ess = mock(Essence.class);
        when(this.prot.getEssence()).thenReturn(this.ess);
        when(this.prot.getSettingBool(any(ProtectConfig.class))).thenReturn(false);
        this.victim = mock(User.class);
        when(this.victim.isAuthorized(anyString())).thenReturn(false);
        when(this.ess.getUser(any(Player.class))).thenReturn(this.victim);
    }

    @AfterEach
    public void unmockServer() {
        TestTeardown.settleAsyncWork(MockBukkit.getMock());
        MockBukkit.unmock();
    }

    @Test
    public void aPlayerHitByAFireballIsProtectedWhenTheServerPreventsIt() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_fireball_playerdmg)).thenReturn(true);

        final EntityDamageByEntityEvent hit = this.hit(mock(Fireball.class));

        new EssenceProtectEntityListener(this.prot).onEntityDamage(hit);

        assertTrue(hit.isCancelled(), "a player hit by a fireball was damaged although the server prevents fireball"
                + " player damage: the handler asks the victim's type for protect.prevent.fireball-playerdamage and the"
                + " victim is a player, so the key has never applied to the projectile that hit them");
    }

    @Test
    public void aPlayerHitByAWitherSkullIsProtectedWhenTheServerPreventsIt() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_witherskull_playerdmg)).thenReturn(true);

        final EntityDamageByEntityEvent hit = this.hit(mock(WitherSkull.class));

        new EssenceProtectEntityListener(this.prot).onEntityDamage(hit);

        assertTrue(hit.isCancelled(), "a player hit by a wither skull was damaged although the server prevents wither"
                + " skull player damage: the same victim-type read as the fireball branch");
    }

    @Test
    public void aWaivedPlayerStillTakesTheHit() {
        when(this.prot.getSettingBool(ProtectConfig.prevent_fireball_playerdmg)).thenReturn(true);
        when(this.victim.isAuthorized("essence.protect.damage.fireball")).thenReturn(true);

        final EntityDamageByEntityEvent hit = this.hit(mock(Fireball.class));

        new EssenceProtectEntityListener(this.prot).onEntityDamage(hit);

        assertFalse(hit.isCancelled(), "the server's fireball prevention overrode the player's own"
                + " essence.protect.damage.fireball waiver: the type check and the waiver both have to survive");
    }

    @Test
    public void aFireballHittingAPlayerWithThePreventionOffIsAllowed() {
        final EntityDamageByEntityEvent hit = this.hit(mock(Fireball.class));

        new EssenceProtectEntityListener(this.prot).onEntityDamage(hit);

        assertFalse(hit.isCancelled(), "a fireball hit was refused although the server does not prevent fireball player"
                + " damage, so a fix that cancels every projectile fails here");
    }

    private EntityDamageByEntityEvent hit(final Entity damager) {
        final Player player = mock(Player.class);
        return new EntityDamageByEntityEvent(damager, player, DamageCause.PROJECTILE, 4.0);
    }
}
