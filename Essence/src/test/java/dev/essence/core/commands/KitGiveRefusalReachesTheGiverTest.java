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
import net.kyori.adventure.audience.MessageType;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /kit <kit> <player>} tells the player who typed it when the claim is refused for the other one.
 *
 * <p>{@code Kit#checkDelay} answers the player whose claim it refused — the receiver — and then throws
 * {@code NoChargeException}, which the command reads as "nothing to say". The giver who typed the command asked for a
 * kit to be handed over and was told nothing: the receiver reads a cooldown line and the giver is left believing it
 * was delivered.
 *
 * <p>The premise comes first, so this case cannot pass on a run where the refusal never happened: the receiver must
 * hold nothing and must have been answered before the giver's silence is judged. The fixture is the one
 * {@code CommandKitGiftDelayTest} already proves for this cooldown: {@code kits.yml} written and reloaded, so the
 * delay {@code Kit#getNextUse} reads is the one the file states.
 */
public class KitGiveRefusalReachesTheGiverTest {

    private static final String KIT = "giverefusedkit";
    private static final String GIVER = "kitRefusalGiver";
    private static final String RECEIVER = "kitRefusalReceiver";

    private static ServerMock server;
    private static Essence ess;
    private static Commandkit kit;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitGiveRefusalWorld");
        kit = new Commandkit();
        kit.setEssence(ess);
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
        Essence.TESTING = true;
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

    @AfterEach
    public void settle() {
        TestTeardown.settleAsyncWork(server);
        Essence.TESTING = false;
    }

    /** The giver learns that the claim was refused for the player they named. */
    @Test
    public void theGiverIsToldTheClaimWasRefused() throws Exception {
        final RecordingPlayer giverPlayer = new RecordingPlayer(server, GIVER);
        final PlayerMock receiverPlayer = server.addPlayer(RECEIVER);
        // Registered, because a line reaches a player the server knows: a mock the server has never seen is offline,
        // so its chat is dropped rather than recorded.
        server.addPlayer(giverPlayer);
        final User giver = ess.getUser(giverPlayer);
        drain(giverPlayer);
        drain(receiverPlayer);

        // The receiver claimed the kit a minute ago, so the hour-long delay is theirs and the claim is refused for
        // them.
        ess.getUser(receiverPlayer).setKitTimestamp(KIT, System.currentTimeMillis() - 60_000L);

        final PermissionAttachment others = giverPlayer.addAttachment(ess, "essence.kit.others", true);
        final PermissionAttachment kitNode = giverPlayer.addAttachment(ess, "essence.kits." + KIT, true);
        try {
            Essence.TESTING = false;
            try {
                kit.run(server, giver, "kit", new String[] {KIT, RECEIVER});
            } catch (final Exception refused) {
                // The dispatcher reads NoChargeException as "nothing was charged" and says nothing on its own; the
                // command has already answered whoever it meant to answer, which is what this case is about.
            }
        } finally {
            Essence.TESTING = true;
            others.remove();
            kitNode.remove();
        }
        TestTeardown.settleAsyncWork(server);

        assertEquals(0, diamonds(receiverPlayer),
            "the receiver claims this kit a minute ago and it is on an hour's delay, yet the gift landed: this case has"
                + " no refusal to judge the giver's silence by");
        assertFalse(drain(receiverPlayer).isEmpty(),
            "the claim was refused for " + RECEIVER + " and they were told nothing, so the refusal this case is about"
                + " never happened");

        assertFalse(giverPlayer.everything().isEmpty(),
            "the giver who asked for the kit to be handed over was told nothing at all, while the claim was refused for "
                + RECEIVER + " on their cooldown: every reply the command sent went to the receiver, and a giver who"
                + " cannot see chat they were not sent believes the kit was delivered");
        assertTrue(giverPlayer.saidSomethingNaming(RECEIVER),
            "the giver was told " + giverPlayer.everything() + " and none of it names " + RECEIVER + ", so a refusal"
                + " read as nothing to report rather than as the player they named being unable to claim the kit");
        assertTrue(giverPlayer.saidThatNothingWasGiven(RECEIVER),
            "the giver was told " + giverPlayer.saidNaming(RECEIVER) + ", which names " + RECEIVER + " but does not"
                + " say the kit was not given: an operator who reads only that the claim was refused tries the"
                + " command again, and a sentence that reads as partial success is the defect this case exists to"
                + " prevent");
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

    private static List<String> drain(final PlayerMock player) {
        final List<String> said = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            said.add(next);
            next = player.nextMessage();
        }
        return said;
    }

    /** A player whose lines are recorded, so the case can read what the giver was told. */
    private static final class RecordingPlayer extends PlayerMock {

        private final List<String> everything = Collections.synchronizedList(new ArrayList<>());

        RecordingPlayer(final ServerMock server, final String name) {
            super(server, name);
        }

        @Override
        public void sendMessage(final Identity identity, final Component message, final MessageType type) {
            this.everything.add(message.toString());
            super.sendMessage(identity, message, type);
        }

        @Override
        public void sendMessage(final String message) {
            this.everything.add(message);
            super.sendMessage(message);
        }

        private List<String> everything() {
            return new ArrayList<>(this.everything);
        }

        private List<String> saidNaming(final String name) {
            final List<String> naming = new ArrayList<>();
            for (final String line : this.everything) {
                if (line.contains(name)) {
                    naming.add(line);
                }
            }
            return naming;
        }

        private boolean saidSomethingNaming(final String name) {
            return !this.saidNaming(name).isEmpty();
        }

        private boolean saidThatNothingWasGiven(final String name) {
            return this.everything.stream().anyMatch(line -> line.contains(name) && line.contains("nothing was given"));
        }
    }
}
