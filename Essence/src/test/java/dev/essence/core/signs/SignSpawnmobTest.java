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
package dev.essence.core.signs;

import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.ISettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.math.BigDecimal;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the creation of a {@code [Spawnmob]} sign against the mob it names.
 *
 * <p>{@code Mob.fromName} answers null for a name no mob holds, so a sign reading {@code nosuchmob} was accepted at
 * creation and the click then failed inside {@code SpawnMob} with an unrelated message — the shape the {@code [Kit]}
 * sign had before it was refused at creation.</p>
 *
 * <p>A server is mocked because the mob table is built from {@code EntityType}, but no plugin is loaded, which keeps
 * this class out of the suite's plugin-load budget.</p>
 */
public class SignSpawnmobTest {

    private static final String UNKNOWN_MOB = "nosuchmob";

    private static final String KNOWN_MOB = "zombie";

    private static ServerMock server;

    private IEssence ess;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        server.addSimpleWorld("spawnmobSignWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() {
        this.ess = mock(IEssence.class);
        when(this.ess.getLogger()).thenReturn(Logger.getLogger("EssenceSignSpawnmobTest"));
        final ISettings settings = mock(ISettings.class);
        when(this.ess.getSettings()).thenReturn(settings);
        when(settings.getCommandCost(anyString())).thenReturn(BigDecimal.ZERO);
    }

    @Test
    public void aSignForAMobThatDoesNotExistIsRefusedWhenItIsCreated() {
        final SignException refused = assertThrows(SignException.class,
                () -> new SignSpawnmob().onSignCreate(this.sign(UNKNOWN_MOB), mock(User.class), "tester", this.ess),
                "a [Spawnmob] sign was created for a mob no mob table holds: Mob.fromName answers null rather than "
                        + "throwing, so only the first click finds out, with a message about the wrong thing");
        assertEquals("invalidMob", refused.getTlKey(),
                "the refusal for a mob that does not exist is not the invalidMob key the mob table's callers use");
    }

    @Test
    public void aSignForAMobThatExistsIsStillCreated() throws Exception {
        assertTrue(new SignSpawnmob().onSignCreate(this.sign(KNOWN_MOB), mock(User.class), "tester", this.ess),
                "a [Spawnmob] sign for a real mob must still be created, or the refusal above proves nothing");
    }

    private EssenceSign.ISign sign(final String mobLine) {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(0)).thenReturn("");
        when(sign.getLine(1)).thenReturn("1");
        when(sign.getLine(2)).thenReturn(mobLine);
        when(sign.getLine(3)).thenReturn("");
        return sign;
    }
}
