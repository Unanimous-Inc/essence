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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /kit <kit> <player>} names the right party when the kit's cost is refused.
 *
 * <p>{@code Kit#checkAffordable} charges the <em>receiver</em>, and a refusal escapes as a {@code ChargeException} —
 * which the dispatcher answers to the sender. So the player who typed the command reads a bare "you do not have enough
 * money" about somebody else's balance, and the player whose balance actually refused it is told nothing at all.</p>
 */
public class KitGiveUnaffordableTest {

    private static final String KIT = "costrefused";
    private static final String GIVER = "kitCostGiver";
    private static final String RECEIVER = "kitCostReceiver";
    private static final BigDecimal COST = new BigDecimal("100");

    private static ServerMock server;
    private static Essence ess;
    private static Commandkit command;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("kitCostWorld");
        command = new Commandkit();
        command.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void priceTheKit() throws IOException {
        writeKitsYml();
        ess.getKits().reloadConfig();
        setKitCost(COST);
    }

    private static void writeKitsYml() throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  " + KIT + ":\n"
            + "    delay: 0\n"
            + "    items:\n"
            + "    - stone 1\n";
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

    /** Both parties hear about the refusal, and the giver's line says nothing was given. */
    @Test
    public void bothPartiesLearnTheReceiversBalanceRefusedTheKit() throws Exception {
        final RecordingPlayer giverPlayer = new RecordingPlayer(server, GIVER);
        final RecordingPlayer receiverPlayer = new RecordingPlayer(server, RECEIVER);
        server.addPlayer(giverPlayer);
        server.addPlayer(receiverPlayer);
        final User giver = ess.getUser(giverPlayer);
        final User receiver = ess.getUser(receiverPlayer);
        TestTeardown.awaitSettled(server, "the join flows to finish");

        final PermissionAttachment others = giverPlayer.addAttachment(ess, "essence.kit.others", true);
        final PermissionAttachment kitNode = giverPlayer.addAttachment(ess, "essence.kits." + KIT, true);
        try {
            // The premise the whole case stands on: the kit really costs money, and the receiver holds less than that.
            assertTrue(ess.getSettings().getCommandCost("kit-" + KIT).compareTo(COST) == 0,
                    "the kit's own price reads " + ess.getSettings().getCommandCost("kit-" + KIT) + " instead of " + COST
                            + ", so no charge refuses and this case would only be reading the success path");
            assertTrue(receiver.getMoney().compareTo(COST) < 0,
                    "the fixture left " + RECEIVER + " holding " + receiver.getMoney() + ", which affords a " + COST
                            + " kit, so there is no refused balance to read");

            giverPlayer.clear();
            receiverPlayer.clear();
            Exception escaped = null;
            Essence.TESTING = false;
            try {
                command.run(server, giver, "kit", new String[]{KIT, RECEIVER});
            } catch (final NoChargeException expected) {
                // The dispatcher reads this as "nothing to say" and adds nothing of its own.
            } catch (final Exception other) {
                // A refusal that escapes is itself part of what the case reports; the assertions below decide.
                escaped = other;
            } finally {
                Essence.TESTING = true;
            }
            TestTeardown.settleAsyncWork(server);

            assertTrue(receiverPlayer.saidSomething(),
                    "the player whose balance refused the kit was told nothing at all, so every word went to the player "
                            + "who typed the command; this refusal is a fact about " + RECEIVER + "'s balance"
                            + (escaped == null ? "" : " and the run escaped with " + escaped));
            assertTrue(giverPlayer.saidSomething(),
                    "the giver was told nothing at all, so the command answered neither party"
                            + (escaped == null ? "" : " and the run escaped with " + escaped));
            assertTrue(giverPlayer.saidSomethingNaming(RECEIVER),
                    "the giver was told " + giverPlayer.everything() + ", which does not name " + RECEIVER + ": a bare "
                            + "\"not enough money\" reads as the giver's own balance and leaves them unable to tell which "
                            + "half of the command was refused"
                            + (escaped == null ? "" : " (the run escaped with " + escaped + ")"));
            assertTrue(giverPlayer.saysNothingWasGiven(),
                    "the giver was told " + giverPlayer.everything() + ", which does not say the kit was not given: a "
                            + "sentence that reads as partial success gets retried"
                            + (escaped == null ? "" : " (the run escaped with " + escaped + ")"));
        } finally {
            giverPlayer.removeAttachment(others);
            giverPlayer.removeAttachment(kitNode);
            giverPlayer.disconnect();
            receiverPlayer.disconnect();
        }
    }

    /**
     * A player that records what it was told, so the case can read both sides of the command.
     */
    private static final class RecordingPlayer extends PlayerMock {

        private final List<String> lines = Collections.synchronizedList(new ArrayList<>());

        RecordingPlayer(final ServerMock server, final String name) {
            super(server, name);
        }

        @Override
        public void sendMessage(final Identity identity, final Component message, final MessageType type) {
            this.lines.add(message.toString());
            super.sendMessage(identity, message, type);
        }

        @Override
        public void sendMessage(final String message) {
            this.lines.add(message);
            super.sendMessage(message);
        }

        private void clear() {
            this.lines.clear();
        }

        private boolean saidSomething() {
            return !this.lines.isEmpty();
        }

        private boolean saidSomethingNaming(final String name) {
            return this.lines.stream().anyMatch(line -> line.contains(name));
        }

        private boolean saysNothingWasGiven() {
            return this.lines.stream().anyMatch(line -> line.contains("nothing was given"));
        }

        private List<String> everything() {
            return new ArrayList<>(this.lines);
        }
    }
}
