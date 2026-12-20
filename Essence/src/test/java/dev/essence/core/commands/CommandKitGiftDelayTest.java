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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A kit is paid for and stamped by the player who receives it ({@code kit.chargeUser(userTo)}), so the delay that
 * bounds a claim has to be that player's too. {@code /kit <kit> <player>} read and stamped the <em>giver</em>
 * ({@code kit.checkDelay(userFrom)} / {@code kit.setTime(userFrom)}) while charging the recipient, so a gift slipped
 * past a recipient who was inside their own cooldown and stamped a cooldown on a giver who had not taken anything.
 * This class pins both halves against the inventory and the stored timestamp, not the message.
 */
public class CommandKitGiftDelayTest {

    private static final String KIT = "gift";

    private static ServerMock server;
    private static Essence ess;
    private static Commandkit kit;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitGiftWorld");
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
    }

    private static PlayerMock newPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        drain(player);
        return player;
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
                // the command may refuse; the inventory and the stored timestamp are what each case reads
            }
        } finally {
            Essence.TESTING = true;
            others.remove();
            kitNode.remove();
        }
    }

    /** The giver's own claim of the same kit, the path that has to stay open after giving one away. */
    private static void claimOwn(final PlayerMock player) throws Exception {
        final PermissionAttachment kitNode = player.addAttachment(ess, "essence.kits." + KIT, true);
        try {
            Essence.TESTING = false;
            try {
                kit.run(server, ess.getUser(player), "kit", new String[]{KIT});
            } catch (final Exception refused) {
                // a refused claim is what the case reads, so it must not fail the run
            }
        } finally {
            Essence.TESTING = true;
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
    public void aGiftToAPlayerInsideTheirOwnCooldownIsRefused() throws Exception {
        final PlayerMock giver = newPlayer("giftFreshGiver");
        final PlayerMock recipient = newPlayer("giftCoolingRecipient");
        ess.getUser(recipient).setKitTimestamp(KIT, System.currentTimeMillis() - 60_000L);
        drain(recipient);

        giveKit(giver, "giftCoolingRecipient");

        final List<String> told = drain(recipient);
        assertEquals(0, diamonds(recipient),
                "the recipient claimed this kit a minute ago and it is on an hour's delay, but the gift landed anyway: "
                        + "the delay was read from the giver, who had never claimed it, so instead of the cooldown "
                        + "refusal the recipient was told " + told);
    }

    @Test
    public void aGiverCanStillClaimTheirOwnKitAfterGivingOneAway() throws Exception {
        final PlayerMock giver = newPlayer("giftGenerousGiver");
        final PlayerMock recipient = newPlayer("giftFreshRecipient");

        giveKit(giver, "giftFreshRecipient");
        assertEquals(1, diamonds(recipient), "the control: a gift to a recipient with no cooldown still lands");

        claimOwn(giver);

        final List<String> told = drain(giver);
        assertEquals(1, diamonds(giver),
                "the giver took the kit for themselves right after giving one away and was refused: the gift stamped "
                        + "the giver's own cooldown instead of the recipient's, so the giver was told " + told);
        assertTrue(ess.getUser(recipient).getKitTimestamp(KIT) > 0L,
                "the gift left no timestamp on the recipient, so their next gift is not bounded by the delay the gift "
                        + "was supposed to start");
    }
}
