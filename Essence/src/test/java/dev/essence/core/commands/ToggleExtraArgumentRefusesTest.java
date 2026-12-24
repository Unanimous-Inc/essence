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
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Every toggle command shares {@code EssenceToggleCommand#handleToggleWithArgs}, and the last branch of that chain is
 * an unconditional {@code else} that toggles the sender's own flag: an argument list the command reads no shape for —
 * {@code /god <player> enable extra} — fell into it, so a moderator holding the others node flipped their own god mode
 * while the command named someone else.
 *
 * <p>The shape is not one the command accepts, so the answer is the usage refusal and neither account moves.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ToggleExtraArgumentRefusesTest {

    private ServerMock server;
    private Essence ess;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("toggleExtraWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandsTheirNodes() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    /** A third argument on a shared toggle command is refused and leaves both accounts' flags alone. */
    @Test
    public void aToggleWithAnExtraArgumentIsRefusedInsteadOfTogglingTheSender() throws Exception {
        final PlayerMock moderator = this.server.addPlayer("toggleExtraSender");
        this.attachments.add(moderator.addAttachment(this.ess, "essence.god", true));
        this.attachments.add(moderator.addAttachment(this.ess, "essence.god.others", true));
        final PlayerMock target = this.server.addPlayer("toggleExtraTarget");
        final User senderUser = this.ess.getUser(moderator);
        final User targetUser = this.ess.getUser(target);
        this.drain(moderator);

        final Commandgod god = new Commandgod();
        god.setEssence(this.ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> god.run(this.server, senderUser, "god", new String[] {target.getName(), "enable", "extra"}),
                "/god " + target.getName() + " enable extra was accepted: the argument list matches no shape the shared"
                        + " toggle reads, and the fall-through flipped the sender's own god mode while the command named "
                        + target.getName());
        assertFalse(senderUser.isGodModeEnabled(),
                "/god " + target.getName() + " enable extra flipped the sender's own god mode: the refusal has to leave"
                        + " the moderator's flag where it was");
        assertFalse(targetUser.isGodModeEnabled(),
                "/god " + target.getName() + " enable extra changed the named player's god mode even though the shape is"
                        + " refused");
        assertFalse(this.drain(moderator).contains("God mode"),
                "the refused /god still announced a god-mode change, and the change it announced was the sender's own");
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
