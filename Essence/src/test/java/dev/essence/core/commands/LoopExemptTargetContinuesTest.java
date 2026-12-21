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
import org.bukkit.Server;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that one target refusing a selector run does not end it for the targets after them.
 *
 * <p>{@code EssenceLoopCommand#loopOnlinePlayersConsumer} hands each matched user to the command's
 * {@code updatePlayer}, and a command refuses one target by throwing {@code PlayerExemptException} — which carries the
 * sentence to show and, in most families, the name of the target it is about. Nothing between that throw and the
 * dispatcher catches it, so the first exempt target ends the whole {@code *} run: every player after them is never
 * acted on, and the sender reads one line that cannot say who else was left alone.</p>
 *
 * <p>The fixture records every target the loop reaches, so "the third target was still reached" is assertable without
 * depending on the order a server hands its players back. Two exempt targets rather than one keep the case honest:
 * whichever order they come in, at least one of them is followed by a target that an uncaught throw would skip.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class LoopExemptTargetContinuesTest {

    private static final String EXEMPT_ONE = "loopExemptOne";
    private static final String EXEMPT_TWO = "loopExemptTwo";

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("loopWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void resetState() {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void anExemptTargetIsNamedAndEveryOtherTargetIsStillReached() throws Exception {
        final PlayerMock staffer = this.online("loopStaffer");
        this.online("loopAlpha");
        this.online(EXEMPT_ONE);
        this.online("loopBravo");
        this.online(EXEMPT_TWO);

        final RecordingLoop loop = new RecordingLoop(this.ess);
        loop.exempt(EXEMPT_ONE, EXEMPT_TWO);
        loop.runSelector(this.server, new CommandSource(this.ess, staffer), "*");

        assertEquals(5, loop.reached.size(),
                "an exempt target ended the run, so these targets were never reached: " + loop.reached);
        assertTrue(loop.reached.contains("loopStaffer") && loop.reached.contains("loopAlpha")
                        && loop.reached.contains(EXEMPT_ONE) && loop.reached.contains("loopBravo")
                        && loop.reached.contains(EXEMPT_TWO),
                "the run reached a different set of targets than the selector matched: " + loop.reached);

        final String said = this.messages(staffer);
        assertTrue(said.contains(EXEMPT_ONE) && said.contains(EXEMPT_TWO),
                "the sender was not told which targets were skipped: [" + said + "]");
    }

    @Test
    public void aFailureFromOneTargetStillEndsTheRun() throws Exception {
        final PlayerMock staffer = this.online("loopFailStaffer");
        this.online("loopFailAlpha");
        this.online("loopFailBravo");

        final RecordingLoop loop = new RecordingLoop(this.ess);
        loop.failOn("loopFailBravo", new IllegalStateException("a target's own code failed"));
        final CommandSource sender = new CommandSource(this.ess, staffer);

        final IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> loop.runSelector(this.server, sender, "*"),
                "a failure that is not a per-target refusal was swallowed by the loop");
        assertTrue(thrown.getMessage().contains("a target's own code failed"),
                "the run ended with a different failure than the target's own: " + thrown.getMessage());
    }

    private PlayerMock online(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        return player;
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /**
     * A loop command that records every target it reaches, so the case can say which targets the loop skipped.
     */
    private static final class RecordingLoop extends EssenceLoopCommand {

        private final List<String> reached = new ArrayList<>();
        private final Set<String> exempt = new HashSet<>();
        private String failingTarget;
        private RuntimeException failure;

        private RecordingLoop(final Essence ess) {
            super("kill");
            this.setEssence(ess);
        }

        private void exempt(final String... names) {
            for (final String name : names) {
                this.exempt.add(name);
            }
        }

        private void failOn(final String name, final RuntimeException error) {
            this.failingTarget = name;
            this.failure = error;
        }

        private void runSelector(final Server server, final CommandSource sender, final String selector) throws Exception {
            this.loopOnlinePlayers(server, sender, false, true, selector, null);
        }

        @Override
        protected void updatePlayer(final Server server, final CommandSource sender, final User user,
                                    final String[] args) throws PlayerExemptException {
            this.reached.add(user.getName());
            if (user.getName().equals(this.failingTarget)) {
                throw this.failure;
            }
            if (this.exempt.contains(user.getName())) {
                throw new PlayerExemptException("killExempt", user.getDisplayName());
            }
        }
    }
}
