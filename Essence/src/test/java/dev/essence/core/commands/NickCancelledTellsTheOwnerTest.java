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
import dev.essence.legacy.api.events.NickChangeEvent;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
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

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /nick} tells a player when another plugin refuses the nickname.
 *
 * <p>{@code Commandnick#setNickname} returns on a cancelled {@code NickChangeEvent} without a word, and
 * {@code updatePlayer} then sends {@code nickSet} regardless. So the player is not merely left uninformed: they are
 * told the nickname is now theirs while it is not, and the next {@code /list} or chat line shows a name that never
 * changed. Silence in this family is a missing line; this branch prints a false one.
 *
 * <p>The case proves the nickname really did not change before it says anything about the reply, so a fixture that
 * never fired cannot be read as the defect.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class NickCancelledTellsTheOwnerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandnick command;
    private RefusingNickChanges refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("nickCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandnick();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingNickChanges();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.refusals.clear();
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aRefusedNickIsAnnouncedAndTheNameStays() throws Exception {
        final PlayerMock owner = this.server.addPlayer("nickCancelledOwner");
        this.attachments.add(owner.addAttachment(this.ess, "essence.nick", true));
        this.attachments.add(owner.addAttachment(this.ess, "essence.nick.allowunsafe", true));
        final User user = this.ess.getUser(owner);
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        this.command.run(this.server, user, "nick", new String[] {"Renamed"});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a NickChangeEvent, so this case cannot"
                + " show what a refused /nick says");
        assertNull(user.getNickname(),
                "the harness never refused the nickname - it is set - so this case cannot show what a refused /nick"
                        + " says");
        final String said = this.drain(owner);
        assertTrue(said.contains("another plugin refused it"),
                "/nick was refused by another plugin and the player was told the nickname was set anyway, so they read a"
                        + " name that is not theirs and only find out when it does not display. Said: [" + said + "]");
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

    /** Refuses the named player's nickname change the way another plugin would, through the cancellable event. */
    private static final class RefusingNickChanges implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onNickChange(final NickChangeEvent event) {
            this.events++;
            if (event.getAffected() != null && event.getAffected().getBase() != null
                    && this.refused.contains(event.getAffected().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private boolean sawAnEvent() {
            return this.events > 0;
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
            this.events = 0;
        }
    }
}
