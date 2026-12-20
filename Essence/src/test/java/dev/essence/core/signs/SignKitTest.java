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

import dev.essence.core.CommandSource;
import dev.essence.core.Kits;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.api.IItemDb;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.ISettings;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins the two ends of a {@code [Kit]} sign: a sign is created only for a kit that exists, and a click spends the
 * kit's cooldown only when it handed the kit over.
 *
 * <p>{@code Kits#getKit} answers null for a name no file declares instead of throwing, so the creation check that
 * wrapped it in a {@code catch} never refused anything: the sign was accepted and the mistake surfaced on the first
 * click. On the click side {@code Kit#setTime} ran before {@code Kit#expandItems}, whose answer was ignored, so a
 * player whose inventory could not take the kit was locked out for the kit's whole delay in exchange for nothing -
 * the order {@code /kit} itself does not use.</p>
 *
 * <p>A server is mocked for the event call {@code KitClaimEvent} makes, but no plugin is loaded, which keeps this
 * class out of the suite's plugin-load budget.</p>
 */
public class SignKitTest {

    private static final String KIT = "starter";

    private static final String MISSING = "nosuchkit";

    private static final int STORAGE_SIZE = 36;

    private static final int OFFHAND_SLOT = 40;

    private static ServerMock server;

    private IEssence ess;

    private Kits kits;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        server.addSimpleWorld("kitSignWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() throws Exception {
        this.ess = mock(IEssence.class);
        this.kits = mock(Kits.class);
        when(this.ess.getKits()).thenReturn(this.kits);
        when(this.ess.getLogger()).thenReturn(Logger.getLogger("EssenceSignKitTest"));

        final IItemDb itemDb = mock(IItemDb.class);
        when(this.ess.getItemDb()).thenReturn(itemDb);
        when(itemDb.get(eq("stone"), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new ItemStack(Material.STONE, 1));

        final ISettings settings = mock(ISettings.class);
        when(this.ess.getSettings()).thenReturn(settings);
        when(settings.isDropItemsIfFull()).thenReturn(false);
        when(settings.getCurrencySymbol()).thenReturn("$");
        // Both the sign's charge and the kit's own trade ask Settings for a command cost, and a null one is read as
        // an amount that does not exist.
        when(settings.getCommandCost(anyString())).thenReturn(BigDecimal.ZERO);

        final Map<String, Object> kit = new HashMap<>();
        kit.put("delay", 3600L);
        kit.put("items", Arrays.asList("stone 1"));
        when(this.kits.getKit(KIT)).thenReturn(kit);
        // Mockito answers an empty map for a Map return type, which is also what the store answers for a kit that is
        // configured but empty; the missing kit has to answer nothing at all.
        when(this.kits.getKit(MISSING)).thenReturn(null);
    }

    @Test
    public void aSignForAKitThatDoesNotExistIsRefusedWhenItIsCreated() throws Exception {
        assertNull(this.kits.getKit(MISSING), "the fixture kit is configured, so this case proves nothing");

        final SignException refused = assertThrows(SignException.class,
                () -> new SignKit().onSignCreate(this.sign(MISSING), mock(User.class), "tester", this.ess),
                "a [Kit] sign was created for a kit no kits.yml declares: the lookup answers null rather than "
                        + "throwing, so the catch around it never refused anything and the mistake surfaced only when "
                        + "somebody clicked the sign");
        assertEquals("kitNotFound", refused.getTlKey(),
                "the refusal for a kit that does not exist is not the kitNotFound the command path answers with");
    }

    @Test
    public void aClickThatHandsNothingOutDoesNotSpendTheCooldown() throws Exception {
        final User user = this.userWithFullInventory();

        assertFalse(new SignKit().onSignInteract(this.sign(KIT), user, "tester", this.ess),
                "a click that handed nothing out reported the interaction as handled");
        verify(user).sendTl("kitInvFullNoDrop");
        verify(user, never()).setKitTimestamp(eq(KIT), anyLong());
    }

    /** A player whose storage slots and offhand are full of something the kit's item cannot stack with. */
    private User userWithFullInventory() {
        final PlayerMock player = server.addPlayer("kitSignFullInventory");
        for (int slot = 0; slot < STORAGE_SIZE; slot++) {
            player.getInventory().setItem(slot, new ItemStack(Material.DIRT, 64));
        }
        player.getInventory().setItem(OFFHAND_SLOT, new ItemStack(Material.DIRT, 64));

        final User user = mock(User.class);
        when(user.getBase()).thenReturn(player);
        when(user.getSource()).thenReturn(mock(CommandSource.class));
        when(user.getName()).thenReturn("kitSignFullInventory");
        when(user.getKitTimestamp(anyString())).thenReturn(0L);
        when(user.isAuthorized(anyString())).thenReturn(false);
        return user;
    }

    /** A sign whose second line names the kit and whose charge line is empty. */
    private EssenceSign.ISign sign(final String kitName) {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(0)).thenReturn("");
        when(sign.getLine(1)).thenReturn(kitName);
        when(sign.getLine(2)).thenReturn("§2Everyone");
        when(sign.getLine(3)).thenReturn("");
        return sign;
    }
}
