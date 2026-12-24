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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.ProviderFactory;
import dev.essence.core.TestTeardown;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.provider.PatternTypeProvider;
import dev.essence.legacy.provider.Provider;
import org.bukkit.Material;
import org.bukkit.block.banner.PatternType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code MetaItemStack#addBannerMeta} parses a banner's colour with a bare {@code Integer.parseInt}, so a word that is
 * not a number leaves the command as a raw {@code NumberFormatException}: the dispatcher answers with its
 * internal-error line and Essence files a crash report for a typo, and the sender is told nothing about the argument.
 *
 * <p>The colour is a number the command reads, so a value it cannot parse is the command's own {@code invalidNumber}
 * refusal and nothing is given.</p>
 */
public class GiveBannerColourNotANumberTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A banner colour that is not a number refuses the give with {@code invalidNumber}. */
    @Test
    public void aNonNumericBannerColourIsRefusedAndGivesNothing() throws Exception {
        final PlayerMock target = server.addPlayer("giveBannerColourTarget");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final Commandgive command = new Commandgive();
        command.setEssence(ess);

        stubPatternTypes();
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(server, console, "give",
                        new String[] {target.getName(), "yellow_banner", "1", "basecolor:abc"}),
                "/give " + target.getName() + " yellow_banner 1 basecolor:abc left the command as a raw "
                        + "NumberFormatException: the dispatcher reports an internal error and files a crash report "
                        + "for a typo, and the operator is told nothing about the colour they typed");
        assertEquals("invalidBanner", thrown.getTlKey(),
                "the refusal names the banner colour it could not read rather than reaching the dispatcher as a crash");
        assertNull(bannerOf(target),
                "the refused give still put a banner into the target's inventory");
    }

    /**
     * The mock server has no usable banner pattern registry, so the identifier lookup is stubbed to miss: a word like
     * {@code basecolor} is not a pattern, and the case must reach the colour parse instead of dying on the lookup.
     */
    @SuppressWarnings("unchecked")
    private static void stubPatternTypes() throws Exception {
        final Field providers = ProviderFactory.class.getDeclaredField("providers");
        providers.setAccessible(true);
        final Map<Class<? extends Provider>, Provider> map =
                (Map<Class<? extends Provider>, Provider>) providers.get(ess.getProviders());
        map.put(PatternTypeProvider.class, new PatternTypeProvider() {
            @Override
            public PatternType getPatternTypeByIdentifier(final String identifier) {
                return null;
            }
        });
    }

    /** The banner in the player's inventory, or null when none was given. */
    private static ItemStack bannerOf(final PlayerMock player) {
        for (final ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == Material.YELLOW_BANNER) {
                return item;
            }
        }
        return null;
    }
}
