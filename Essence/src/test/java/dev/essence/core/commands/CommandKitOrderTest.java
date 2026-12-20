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
import dev.essence.legacy.api.events.KitClaimEvent;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A kit is delivered before it is paid for. The order is not an accident: items cannot be taken back out of an
 * inventory once they are in it, so the charge comes last and a refused charge can still follow a delivered kit. The
 * stamp that sits between the two is what bounds that window — the kit is delivered free of charge at most once per
 * delay instead of on every attempt.
 *
 * <p>This class pins the order with a real listener rather than a mock: a plugin that takes the recipient's money
 * while the claim is being expanded leaves them unable to afford the kit's own cost, so the charge is refused after
 * the items are already given and after the use has been stamped. Reordering {@code giveKits} to charge first breaks
 * every assertion here — the recipient pays, and the kit is gone.</p>
 */
public class CommandKitOrderTest {

    private static final String KIT = "order";
    private static final BigDecimal COST = new BigDecimal("100");
    private static final BigDecimal BALANCE = new BigDecimal("500");
    private static final BigDecimal SPENT_DURING_THE_CLAIM = new BigDecimal("450");

    private static ServerMock server;
    private static Essence ess;
    private static Commandkit kit;
    private static ChargeDuringTheClaim listener;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitOrderWorld");
        kit = new Commandkit();
        kit.setEssence(ess);
        listener = new ChargeDuringTheClaim(ess);
        server.getPluginManager().registerEvents(listener, ess);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetKit() throws IOException {
        listener.arm(null);
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  " + KIT + ":\n"
            + "    delay: 3600\n"
            + "    items:\n"
            + "    - diamond 1\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        ess.getKits().reloadConfig();
        assertTrue(ess.getKits().getKitKeys().contains(KIT),
                "kits.yml did not load its '" + KIT + "' kit, so no case here hands out the kit it names");
        setKitCost();
    }

    /** Kit money costs live in {@code command-costs} as {@code kit-<name>}; the map is built once at load. */
    @SuppressWarnings("unchecked")
    private static void setKitCost() {
        try {
            final Field field = ess.getSettings().getClass().getDeclaredField("commandCosts");
            field.setAccessible(true);
            Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(ess.getSettings());
            if (costs == null) {
                costs = new HashMap<>();
                field.set(ess.getSettings(), costs);
            }
            costs.put("kit-" + KIT, COST);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its command costs in a 'commandCosts' map, so a kit "
                    + "cost cannot be configured for this case", ex);
        }
    }

    private static PlayerMock newPlayer(final String name, final BigDecimal money) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player).setMoney(money);
        drain(player);
        return player;
    }

    private static void giveKit(final PlayerMock caller, final String target) throws Exception {
        final PermissionAttachment others = caller.addAttachment(ess, "essence.kit.others", true);
        final PermissionAttachment kitNode = caller.addAttachment(ess, "essence.kits." + KIT, true);
        try {
            Essence.TESTING = false;
            try {
                kit.run(server, ess.getUser(caller), "kit", new String[]{KIT, target});
            } catch (final Exception refused) {
                // the charge is expected to be refused; the inventory, the stamp and the balance are what the case reads
            }
        } finally {
            Essence.TESTING = true;
            others.remove();
            kitNode.remove();
        }
    }

    private static List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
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

    @Test
    public void aChargeRefusedAfterDeliveryLeavesTheItemsAndTheStamp() throws Exception {
        final PlayerMock giver = newPlayer("orderGiver", new BigDecimal("1000"));
        final PlayerMock recipient = newPlayer("orderRecipient", BALANCE);
        listener.arm(recipient);

        giveKit(giver, "orderRecipient");

        final List<String> told = drain(recipient);
        assertEquals(1, diamonds(recipient),
                "the recipient was left without the kit they were given: the charge was taken before the items were "
                        + "expanded, so a refused charge took the whole delivery with it. The recipient was told " + told);
        assertTrue(ess.getUser(recipient).getKitTimestamp(KIT) > 0L,
                "the delivered kit left no stamp, so the same player can be handed a free kit on every attempt: the "
                        + "use has to be recorded between the delivery and the charge");
        assertEquals(0, ess.getUser(recipient).getMoney().compareTo(BALANCE.subtract(SPENT_DURING_THE_CLAIM)),
                "the recipient was charged for a kit whose charge had to be refused, so the cost was taken before the "
                        + "items were expanded and the delivery could not be refused with it");
    }

    /**
     * A plugin that charges the player while the kit is being expanded. The kit's own charge follows the delivery, so
     * it finds a player who can no longer afford it: the refusal is what the case is for.
     */
    private static final class ChargeDuringTheClaim implements Listener {

        private final Essence ess;
        private UUID target;

        private ChargeDuringTheClaim(final Essence ess) {
            this.ess = ess;
        }

        private void arm(final PlayerMock player) {
            this.target = player == null ? null : player.getUniqueId();
        }

        @EventHandler
        public void onKitClaim(final KitClaimEvent event) {
            if (this.target == null || event.getUser() == null || event.getUser().getBase() == null) {
                return;
            }
            if (!this.target.equals(event.getUser().getBase().getUniqueId())) {
                return;
            }
            this.target = null;
            this.ess.getUser(event.getUser().getBase()).takeMoney(SPENT_DURING_THE_CLAIM);
        }
    }
}
