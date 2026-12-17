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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.World;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Audits the one shared door of the toggle family, {@code EssenceToggleCommand.handleToggleWithArgs}.
 *
 * <p>Ten commands inherit that method and every one of them takes an optional player:</p>
 *
 * <ul>
 *   <li>{@code /fly}, {@code /god}, {@code /msgtoggle}, {@code /paytoggle}, {@code /rtoggle},
 *       {@code /socialspy}, {@code /toggleshout}, {@code /tpauto}, {@code /tptoggle} and {@code /vanish}.</li>
 * </ul>
 *
 * <p>Before this batch every one of them, given {@code <player> <on|off>} from a sender without the family's
 * {@code .others} node, toggled the <b>sender's</b> own flag instead and told the sender so; nothing happened
 * to the player named. It is the twelfth instance of the shape this audit has found eleven times elsewhere,
 * and the first one that is a single class rather than a single command.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ToggleOthersTargetTest {

    /** Every command that inherits the shared door, with the node its two-argument form needs. */
    private static final List<String> TOGGLES = Arrays.asList(
            "fly", "god", "msgtoggle", "paytoggle", "rtoggle", "socialspy", "toggleshout", "tpauto",
            "tptoggle", "vanish");

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("toggleOthersWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void everyToggleRefusesATargetTheSenderCannotToggle() throws Exception {
        for (final String name : TOGGLES) {
            final PlayerMock sender = this.server.addPlayer("guard" + name);
            final PlayerMock target = this.server.addPlayer("guardTarget" + name);
            final User user = this.ess.getUser(sender);
            this.ess.getUser(target);
            this.drain(sender);

            final TranslatableException thrown = assertThrows(TranslatableException.class,
                    () -> this.command(name).run(this.server, user, name,
                            new String[]{target.getName(), "off"}),
                    "/" + name + " <player> <on|off> from a sender without essence." + name
                            + ".others toggled the sender's own flag and never touched the player named");

            assertEquals("noPerm", thrown.getTlKey(), "/" + name + " refused for the wrong reason");
            assertEquals("essence." + name + ".others", thrown.getArgs()[0],
                    "/" + name + " refused without naming the node the two-argument form needs");
            assertNull(sender.nextMessage(),
                    "/" + name + " refused but still told the sender something happened: " + this.drain(sender));
        }
    }

    @Test
    public void everyToggleStillActsOnTheSenderForASingleToggleWord() throws Exception {
        for (final String name : TOGGLES) {
            final PlayerMock sender = this.server.addPlayer("self" + name);
            final User user = this.ess.getUser(sender);
            this.drain(sender);

            this.command(name).run(this.server, user, name, new String[]{"on"});

            assertNotNull(sender.nextMessage(),
                    "/" + name + " on said nothing to the sender, so the one-argument form is not the model "
                            + "the refusal above relies on");
        }
    }

    @Test
    public void everyToggleStillTogglesThePlayerNamedForASenderHoldingTheNode() throws Exception {
        for (final String name : TOGGLES) {
            final PlayerMock sender = this.server.addPlayer("permitted" + name);
            final PlayerMock target = this.server.addPlayer("permittedTarget" + name);
            final User user = this.ess.getUser(sender);
            this.ess.getUser(target);
            this.drain(sender);

            final PermissionAttachment attachment =
                    sender.addAttachment(this.ess, "essence." + name + ".others", true);
            final boolean testing = Essence.TESTING;
            try {
                Essence.TESTING = false;
                this.command(name).run(this.server, user, name, new String[]{target.getName(), "off"});
            } finally {
                Essence.TESTING = testing;
                attachment.remove();
            }

            assertNotNull(sender.nextMessage(),
                    "/" + name + " <player> off told a sender holding essence." + name
                            + ".others nothing about the player named");
        }
    }

    /** A command instance wired to the loaded plugin, without going through the dispatcher. */
    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }
}
