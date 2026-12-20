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
import dev.essence.legacy.api.events.GodStatusChangeEvent;
import dev.essence.legacy.api.events.VanishStatusChangeEvent;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the sender is told when another plugin refuses a toggle.
 *
 * <p>Every toggle command shares one door, {@code EssenceToggleCommand#toggleOtherPlayers}, and that door answers
 * "Toggled 1 player: &lt;name&gt;" for each player the word matched - after calling {@code togglePlayer}, without
 * learning whether the flag changed. A plugin that cancels {@code GodStatusChangeEvent} or
 * {@code VanishStatusChangeEvent} leaves {@code togglePlayer} returning before it says anything, so the sender reads a
 * line claiming a change that never happened and the player it names is untouched: a moderator who vanishes a hidden
 * player this way believes the player is invisible while the player is not. The per-command answer - the mode line
 * that says which state holds - is the truth the sender needs, and it is already in the bundle in all three authored
 * files.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ToggleRefusedByAPluginTest {

    private ServerMock server;
    private Essence ess;
    private RefusingToggles refusing;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("toggleRefusedWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.refusing = new RefusingToggles();
        this.server.getPluginManager().registerEvents(this.refusing, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusing != null) {
            HandlerList.unregisterAll(this.refusing);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandsTheirNodes() {
        Essence.TESTING = false;
        this.refusing.clear();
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
    public void aGodModeAnotherPluginRefusedIsNotReportedAsToggled() throws Exception {
        final PlayerMock moderator = this.moderator("godRefusedSender", "essence.god.others");
        final PlayerMock target = this.server.addPlayer("godRefusedTarget");
        final User targetUser = this.ess.getUser(target);
        this.refusing.refuseGod(target.getName());
        this.drain(moderator);

        final Commandgod god = new Commandgod();
        god.setEssence(this.ess);
        god.run(this.server, this.ess.getUser(moderator), "god", new String[] {target.getName(), "on"});

        assertFalse(targetUser.isGodModeEnabled(),
                "the harness never refused the change - the target is in god mode - so this case cannot show what a"
                        + " refused toggle says");
        final String said = this.drain(moderator);
        assertFalse(said.contains("Toggled"),
                "/god <player> on told the sender a player was toggled after another plugin had refused the change, and"
                        + " the target's god mode is still off. Said: [" + said + "]");
        assertTrue(said.contains("God mode"),
                "/god <player> on was refused and the sender was told nothing at all: the answer has to be the state"
                        + " that holds, which this bundle already prints. Said: [" + said + "]");
    }

    @Test
    public void aVanishAnotherPluginRefusedIsNotReportedAsToggled() throws Exception {
        final PlayerMock moderator = this.moderator("vanishRefusedSender", "essence.vanish.others");
        final PlayerMock target = this.server.addPlayer("vanishRefusedTarget");
        final User targetUser = this.ess.getUser(target);
        this.refusing.refuseVanish(target.getName());
        this.drain(moderator);

        final Commandvanish vanish = new Commandvanish();
        vanish.setEssence(this.ess);
        vanish.run(this.server, this.ess.getUser(moderator), "vanish", new String[] {target.getName(), "on"});

        assertFalse(targetUser.isVanished(),
                "the harness never refused the change - the target is vanished - so this case cannot show what a"
                        + " refused toggle says");
        final String said = this.drain(moderator);
        assertFalse(said.contains("Toggled"),
                "/vanish <player> on told the sender a player was toggled after another plugin had refused the change,"
                        + " and the target is still visible. Said: [" + said + "]");
        assertTrue(said.contains("Vanish"),
                "/vanish <player> on was refused and the sender was told nothing at all: the answer has to be the"
                        + " state that holds. Said: [" + said + "]");
    }

    private PlayerMock moderator(final String name, final String node) {
        final PlayerMock player = this.server.addPlayer(name);
        this.attachments.add(player.addAttachment(this.ess, node, true));
        return player;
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

    /** Refuses one player's god or vanish change the way another plugin would, through the cancellable event. */
    private static final class RefusingToggles implements Listener {
        private final List<String> gods = new ArrayList<>();
        private final List<String> vanishings = new ArrayList<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onGod(final GodStatusChangeEvent event) {
            if (this.gods.contains(event.getAffected().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void onVanish(final VanishStatusChangeEvent event) {
            if (this.vanishings.contains(event.getAffected().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private void refuseGod(final String playerName) {
            this.gods.add(playerName);
        }

        private void refuseVanish(final String playerName) {
            this.vanishings.add(playerName);
        }

        private void clear() {
            this.gods.clear();
            this.vanishings.clear();
        }
    }
}
