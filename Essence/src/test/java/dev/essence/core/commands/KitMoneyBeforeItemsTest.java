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
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a kit's money line is paid before the items are granted.
 *
 * <p>A {@code $} line is a payout, not a cost: {@code Trade#pay} hands the claimer money, and {@code
 * UserData#setMoney} throws {@code MaxMoneyException} when the balance would pass the cap. The payout used to run
 * after the items were in the inventory, so a player sitting at the cap claimed the kit, had the payout refused, saw
 * {@code kitError2} — and kept the items with no cooldown stamped, which they could repeat for as long as they stayed
 * at the cap. Paying first fails the claim before an item exists.</p>
 *
 * <p>The happy path is pinned beside it: the ordinary claim still pays, still grants, and still stamps.</p>
 */
public class KitMoneyBeforeItemsTest {

    private static final String KIT = "paid";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeKit() throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  " + KIT + ":\n"
            + "    delay: 3600\n"
            + "    items:\n"
            + "    - diamond 1\n"
            + "    - $100\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        ess.getKits().reloadConfig();
        assertTrue(ess.getKits().getKitKeys().contains(KIT),
                "kits.yml did not load its '" + KIT + "' kit, so no case here claims the kit it names");
    }

    @Test
    public void aPayoutTheCapRefusesLeavesTheInventoryAndTheCooldownAlone() throws Exception {
        final PlayerMock player = server.addPlayer("kitAtTheCap");
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of kitAtTheCap to land");
        player.getInventory().clear();
        final BigDecimal cap = ess.getSettings().getMaxMoney();
        user.setMoney(cap);
        EssenceConfiguration.flushPendingWrites();

        asPermitted(player, () -> command().run(server, user, "kit", new String[] {KIT}));

        assertFalse(player.getInventory().containsAtLeast(new ItemStack(Material.DIAMOND), 1),
                "the claim kept its items while the payout the kit owes was refused at the money cap: the payout runs"
                        + " after the items are in the inventory, the refusal lands in kitError2, and the cooldown is"
                        + " never stamped — a free claim the player can repeat for as long as they stay at the cap."
                        + " Inventory held: " + player.getInventory());
        assertEquals(0L, user.getKitTimestamp(KIT),
                "the refused claim stamped the cooldown, so the player cannot retry once they have spent some money");
    }

    @Test
    public void anOrdinaryClaimStillPaysGrantsAndStamps() throws Exception {
        final PlayerMock player = server.addPlayer("kitPays");
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of kitPays to land");
        player.getInventory().clear();
        final BigDecimal before = new BigDecimal("50");
        user.setMoney(before);
        EssenceConfiguration.flushPendingWrites();

        asPermitted(player, () -> command().run(server, user, "kit", new String[] {KIT}));

        assertTrue(player.getInventory().containsAtLeast(new ItemStack(Material.DIAMOND), 1),
                "the kit's item never arrived: " + player.getInventory());
        assertEquals(0, before.add(new BigDecimal("100")).compareTo(user.getMoney()),
                "the kit's money line was not paid: the balance reads " + user.getMoney() + " where 150 was due");
        assertTrue(user.getKitTimestamp(KIT) > 0L, "the claim was not stamped, so the delay does not apply to it");
    }

    /** A body that runs with {@code Essence.TESTING} off and the kit's own node granted: TESTING denies every node. */
    private static void asPermitted(final PlayerMock player, final KitRun body) throws Exception {
        final PermissionAttachment attachment = player.addAttachment(ess, "essence.kits." + KIT, true);
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = true;
            attachment.remove();
        }
    }

    /** A runnable that is allowed to throw. */
    private interface KitRun {
        void run() throws Exception;
    }

    private static Commandkit command() {
        final Commandkit kit = new Commandkit();
        kit.setEssence(ess);
        return kit;
    }
}
