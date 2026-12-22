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
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.api.events.KitClaimEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /kit <kit> <player>} from the console says so when a cancelled claim delivers nothing.
 *
 * <p>{@link dev.essence.core.Kit#expandItems} returns false when {@link KitClaimEvent} is cancelled, and the console
 * path reads that as "skip this kit" — {@code continue}. The player path stays quiet on purpose, because the player is
 * the one whose claim was cancelled, but an operator at the console has no other signal: they typed a command that
 * hands a kit over and read nothing at all, so a refused delivery reads exactly like a delivered one.</p>
 */
public class ConsoleKitGiveRefusalTest {

    private static final String KIT = "consoleclaimrefused";
    private static final String RECEIVER = "consoleKitReceiver";

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("consoleKitRefusalWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** The console is told the kit did not arrive. */
    @Test
    public void theConsoleIsToldTheKitDidNotArrive() throws Throwable {
        this.ess.getKits().addKit(KIT, Collections.singletonList("STONE:1"), 0L);
        this.server.getPluginManager().registerEvents(new RefuseEveryClaim(), this.ess);

        final PlayerMock receiverPlayer = this.server.addPlayer(RECEIVER);
        final User receiver = this.ess.getUser(receiverPlayer);
        TestTeardown.awaitSettled(this.server, "the join flow to finish");

        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());
        final Commandkit command = new Commandkit();
        command.setEssence(this.ess);
        command.run(this.server, console, "kit", new String[]{KIT, RECEIVER});
        TestTeardown.settleAsyncWork(this.server);

        final List<String> told = drainConsole();
        assertTrue(!told.isEmpty(),
                "the console asked for a kit to be handed to " + RECEIVER + " and the claim was cancelled, so nothing "
                        + "was delivered and the operator was told nothing: a refused delivery reads exactly like a "
                        + "delivered one to the only party who can check it");
        assertTrue(namesPlayerAndKit(told),
                "the console was told " + told + " and none of it names both " + RECEIVER + " and " + KIT + ", so the "
                        + "operator cannot tell which of the kits they asked for did not arrive");
        assertTrue(saysNothingWasGiven(told),
                "the console was told " + told + ", which does not say the kit was not given: an operator who reads "
                        + "only that the claim was refused tries the command again");
    }

    /**
     * Everything the console was told, drained off its own queue.
     */
    private List<String> drainConsole() {
        final List<String> told = new ArrayList<>();
        final MessageTarget target = (MessageTarget) this.server.getConsoleSender();
        String line = target.nextMessage();
        while (line != null) {
            told.add(line);
            line = target.nextMessage();
        }
        return told;
    }

    private static boolean namesPlayerAndKit(final List<String> told) {
        for (final String line : told) {
            if (line.contains(RECEIVER) && line.contains(KIT)) {
                return true;
            }
        }
        return false;
    }

    private static boolean saysNothingWasGiven(final List<String> told) {
        for (final String line : told) {
            if (line.contains("nothing was given")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Refuses every kit claim, standing in for the plugin that cancels one.
     */
    private static final class RefuseEveryClaim implements Listener {

        @EventHandler
        public void onKitClaim(final KitClaimEvent event) {
            event.setCancelled(true);
        }
    }
}
