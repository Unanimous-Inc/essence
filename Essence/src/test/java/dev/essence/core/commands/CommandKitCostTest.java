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

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Material;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A paid kit charges the player it is given to ({@code kit.chargeUser(userTo)}), so its affordability must be checked
 * on that same player ({@code kit.checkAffordable}). {@code /kit <kit> <player>} checked the <em>caller</em> instead, so
 * a giver who could afford the kit handed it to a player who could not — the item was expanded into the recipient's
 * inventory before the charge was refused and stayed there. The check must read the user who is charged; this class
 * pins both directions (a broke recipient must not get a paid kit free, a solvent recipient still receives it when the
 * caller is broke) against the balance and the inventory, not the message.
 */
public class CommandKitCostTest {

    private static final String KIT = "paid";
    private static final BigDecimal COST = new BigDecimal("100");

    private static ServerMock server;
    private static Essence ess;
    private static Commandkit kit;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitCostWorld");
        kit = new Commandkit();
        kit.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetKit() throws IOException {
        writeKitsYml();
        ess.getKits().reloadConfig();
        assertTrue(ess.getKits().getKitKeys().contains(KIT),
                "kits.yml did not load its '" + KIT + "' kit, so no case here is charging the kit it names");
        setKitCost(COST);
    }

    private static void writeKitsYml() throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  " + KIT + ":\n"
            + "    delay: 3600\n"
            + "    items:\n"
            + "    - diamond 1\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /** Kit money costs live in {@code command-costs} as {@code kit-<name>}; the map is built once at load. */
    @SuppressWarnings("unchecked")
    private static void setKitCost(final BigDecimal cost) {
        try {
            final Field field = ess.getSettings().getClass().getDeclaredField("commandCosts");
            field.setAccessible(true);
            Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(ess.getSettings());
            if (costs == null) {
                costs = new HashMap<>();
                field.set(ess.getSettings(), costs);
            }
            costs.put("kit-" + KIT, cost);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its command costs in a 'commandCosts' map, so a kit "
                    + "cost cannot be configured for this case", ex);
        }
    }

    private static PlayerMock newPlayer(final String name, final BigDecimal money) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player).setMoney(money);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        return player;
    }

    private static int diamonds(final PlayerMock player) {
        int total = 0;
        for (final org.bukkit.inventory.ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.DIAMOND) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /** {@code /kit <kit> <player>} is permission-gated, so it is driven with TESTING off and exactly these nodes granted. */
    private static void giveKit(final PlayerMock caller, final String target) throws Exception {
        final PermissionAttachment others = caller.addAttachment(ess, "essence.kit.others", true);
        final PermissionAttachment kitNode = caller.addAttachment(ess, "essence.kits." + KIT, true);
        try {
            Essence.TESTING = false;
            try {
                kit.run(server, ess.getUser(caller), "kit", new String[]{KIT, target});
            } catch (final Exception refused) {
                // the command may refuse (a charge it cannot take); the inventory and balance are what each case reads
            }
        } finally {
            Essence.TESTING = true;
            others.remove();
            kitNode.remove();
        }
    }

    @Test
    public void aBrokeRecipientDoesNotGetAPaidKitFree() throws Exception {
        final PlayerMock caller = newPlayer("kitRichCaller", new BigDecimal("1000"));
        final PlayerMock recipient = newPlayer("kitBrokeRecv", BigDecimal.ZERO);

        giveKit(caller, "kitBrokeRecv");

        assertEquals(0, diamonds(recipient),
                "a paid kit was expanded into a recipient who could not afford it before the charge was refused: the "
                        + "affordability check read the caller while the charge is taken from the recipient");
        assertEquals(0, ess.getUser(recipient).getMoney().compareTo(BigDecimal.ZERO),
                "the broke recipient is charged nothing");
    }

    @Test
    public void aSolventRecipientReceivesAPaidKitEvenWhenTheCallerIsBroke() throws Exception {
        final PlayerMock caller = newPlayer("kitBrokeCaller", BigDecimal.ZERO);
        final PlayerMock recipient = newPlayer("kitRichRecv", new BigDecimal("500"));

        giveKit(caller, "kitRichRecv");

        assertEquals(1, diamonds(recipient),
                "a recipient who could afford the kit was refused because the caller, who is not the one charged, "
                        + "could not afford it");
        assertEquals(0, ess.getUser(recipient).getMoney().compareTo(new BigDecimal("400")),
                "the recipient pays the kit cost from their own balance");
    }

    /** The control: the ordinary case, where the recipient can afford the kit, works both before and after. */
    @Test
    public void aRecipientWhoCanAffordPaysTheKitCost() throws Exception {
        final PlayerMock caller = newPlayer("kitBothRichCaller", new BigDecimal("1000"));
        final PlayerMock recipient = newPlayer("kitBothRichRecv", new BigDecimal("500"));

        giveKit(caller, "kitBothRichRecv");

        assertEquals(1, diamonds(recipient), "the recipient receives the kit");
        assertEquals(0, ess.getUser(recipient).getMoney().compareTo(new BigDecimal("400")),
                "the recipient pays 100 from their own balance");
    }
}
