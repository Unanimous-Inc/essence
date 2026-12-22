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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /kit <kit> <player>} tells the player who asked when the claim is refused for the other one.
 *
 * <p>{@code Kit#checkDelay} answers the player whose claim it refused — the receiver — and then throws
 * {@code NoChargeException}, which is the code the command uses for "nothing went wrong, nothing to say". The giver
 * who typed the command is told nothing at all: they ask for a kit to be handed over, the receiver reads a cooldown
 * line, and the giver is left believing it was delivered.</p>
 */
public class KitGiveRefusalReachesTheGiverTest {

    private static final String KIT = "giverefusedkit";
    private static final String GIVER = "kitRefusalGiver";
    private static final String RECEIVER = "kitRefusalReceiver";

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("kitGiveRefusalWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** The giver learns that the claim was refused for the player they named. */
    @Test
    public void theGiverIsToldTheClaimWasRefused() throws Throwable {
        Essence.TESTING = false;
        try {
            this.ess.getKits().addKit(KIT, Collections.singletonList("STONE:1"), 3600L);

            final RecordingPlayer giverPlayer = new RecordingPlayer(this.server, GIVER);
            final PlayerMock receiverPlayer = this.server.addPlayer(RECEIVER);
            final User giver = this.ess.getUser(giverPlayer);
            final User receiver = this.ess.getUser(receiverPlayer);
            TestTeardown.awaitSettled(this.server, "the join flows to finish");

            giverPlayer.addAttachment(this.ess, "essence.kit.others", true);
            giverPlayer.addAttachment(this.ess, "essence.kits." + KIT, true);
            // The receiver claimed the kit already, so the delay is theirs and the claim is refused for them.
            receiver.setKitTimestamp(KIT, System.currentTimeMillis());

            final Commandkit command = new Commandkit();
            command.setEssence(this.ess);
            try {
                command.run(this.server, giver, "kit", new String[]{KIT, RECEIVER});
            } catch (final NoChargeException expected) {
                // The dispatcher reads this as "nothing was charged" and says nothing on its own: the command has
                // already answered whoever it meant to answer, which is what this case is about.
            }
            TestTeardown.settleAsyncWork(this.server);

            assertFalse(giverPlayer.everything().isEmpty(),
                    "the giver who asked for the kit to be handed over was told nothing at all, while the claim was "
                            + "refused for " + RECEIVER + " on their cooldown: every reply the command sent went to "
                            + "the receiver, and the giver cannot see chat they were not sent");
            assertTrue(giverPlayer.saidSomethingNaming(RECEIVER),
                    "the giver was told " + giverPlayer.everything() + " and none of it names " + RECEIVER + ", so a "
                            + "refusal read as nothing to report rather than as the player they named being unable to "
                            + "claim the kit");
            assertTrue(giverPlayer.saidThatNothingWasGiven(RECEIVER),
                    "the giver was told " + giverPlayer.saidNaming(RECEIVER) + ", which names " + RECEIVER + " but does "
                            + "not say the kit was not given: an operator who reads only that the claim was refused "
                            + "tries the command again, and a sentence that reads as partial success is the defect this "
                            + "case exists to prevent");
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * A player whose lines are recorded, so the case can read what the giver was told.
     */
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

        private boolean saidSomethingNaming(final String name) {
            return this.everything.stream().anyMatch(line -> line.contains(name));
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

        private boolean saidThatNothingWasGiven(final String name) {
            return this.everything.stream().anyMatch(line -> line.contains(name) && line.contains("nothing was given"));
        }
    }
}
