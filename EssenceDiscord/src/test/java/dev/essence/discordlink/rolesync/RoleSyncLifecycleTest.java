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
package dev.essence.discordlink.rolesync;

import dev.essence.api.v2.services.discord.DiscordService;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.core.IEssence;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discordlink.AccountLinkManager;
import dev.essence.discordlink.AccountStorage;
import dev.essence.discordlink.DiscordLink;
import dev.essence.discordlink.DiscordLinkSettings;
import org.bukkit.Server;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginLoader;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import dev.essence.discord.DiscordTestTeardown;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the life of the role-sync manager: what {@code start()} registers, and what {@code shutdown()} takes back.
 *
 * <p>Both halves were done from the constructor, so a shut-down manager kept answering {@code PlayerJoinEvent} — the
 * listener was registered by a call {@code shutdown()} could not see — and a second start would have registered a
 * second one. Neither shows up in a running server, because the manager is built once and stopped when the plugin
 * stops; both show up the moment anything builds one to read it.</p>
 */
public class RoleSyncLifecycleTest {

    private static final String DISCORD_ID = "777777777777777777";

    private ServerMock server;
    private PlayerMock player;
    private RoleSyncManager roleSync;
    private AccountLinkManager links;

    @BeforeEach
    public void openManager() {
        this.server = MockBukkit.mock();

        final DiscordLink plugin = mock(DiscordLink.class);
        final Server bukkit = mock(Server.class);
        when(bukkit.isPrimaryThread()).thenReturn(true);
        when(plugin.getServer()).thenReturn(bukkit);

        final EssenceDiscord module = mock(EssenceDiscord.class);
        when(module.isEnabled()).thenReturn(true);
        // The plugin is a mock, so it has no loader of its own: this is the one the plugin manager needs in order to
        // turn the listener's @EventHandler methods into registered handlers.
        final PluginLoader loader = mock(PluginLoader.class);
        when(loader.createRegisteredListeners(any(Listener.class), any(Plugin.class)))
                .thenAnswer(invocation -> joinHandlers(invocation.getArgument(0), module));
        when(module.getPluginLoader()).thenReturn(loader);
        when(plugin.getPlugin()).thenReturn(module);

        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.getRoleSyncGroups()).thenReturn(new HashMap<String, String>());
        when(settings.getRoleSyncRoles()).thenReturn(new HashMap<String, String>());
        when(plugin.getSettings()).thenReturn(settings);

        final IEssence ess = mock(IEssence.class);
        when(plugin.getEss()).thenReturn(ess);
        final PermissionsHandler permissions = mock(PermissionsHandler.class);
        when(permissions.getGroups()).thenReturn(Collections.emptyList());
        when(ess.getPermissionsHandler()).thenReturn(permissions);
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        });

        final DiscordService api = mock(DiscordService.class);
        when(api.getMemberById(DISCORD_ID)).thenReturn(new CompletableFuture<InteractionMember>());
        when(plugin.getApi()).thenReturn(api);

        this.player = this.server.addPlayer();
        this.links = mock(AccountLinkManager.class);
        when(this.links.isLinked(this.player.getUniqueId())).thenReturn(true);
        when(this.links.getDiscordId(this.player.getUniqueId())).thenReturn(DISCORD_ID);
        when(plugin.getLinkManager()).thenReturn(this.links);
        when(plugin.getAccountStorage()).thenReturn(mock(AccountStorage.class));

        this.roleSync = new RoleSyncManager(plugin);
    }

    @AfterEach
    public void closeManager() {
        if (this.roleSync != null) {
            this.roleSync.shutdown();
        }
        try {
            DiscordTestTeardown.settleAsyncWork(this.server);
        } finally {
            // Unmock even when the settle fails: a class that leaked work has to fail for itself, and an
            // unmock skipped here leaves the mock standing so the next class dies on "Already mocking" and
            // blames a class that did nothing wrong.
            MockBukkit.unmock();
        }
    }

    private static Map<Class<? extends Event>, Set<RegisteredListener>> joinHandlers(final Listener listener,
                                                                                    final EssenceDiscord module) {
        final EventExecutor executor = (handled, event) -> {
            if (event instanceof PlayerJoinEvent) {
                ((RoleSyncManager) handled).onJoin((PlayerJoinEvent) event);
            }
        };
        final RegisteredListener registered = new RegisteredListener(listener, executor,
                org.bukkit.event.EventPriority.NORMAL, module, false);
        final Map<Class<? extends Event>, Set<RegisteredListener>> handlers = new HashMap<>();
        handlers.put(PlayerJoinEvent.class, Collections.singleton(registered));
        return handlers;
    }

    @Test
    public void aShutDownManagerNoLongerAnswersJoins() {
        this.roleSync.start();

        this.server.getPluginManager().callEvent(new PlayerJoinEvent(this.player, "joined"));
        assertEquals(1, joins(), "the fixture never reached the manager, so this case proved nothing: one join should "
                + "read the link exactly once");

        this.roleSync.shutdown();
        this.server.getPluginManager().callEvent(new PlayerJoinEvent(this.player, "joined again"));

        assertEquals(1, joins(), "the role-sync manager answered a player join after shutdown() had closed it: it "
                + "registered its listener from a call the shutdown could not see, so a manager that was stopped still "
                + "resyncs roles for every player who joins. Joins answered: " + joins());
    }

    @Test
    public void twoStartsRegisterTheListenerOnce() {
        this.roleSync.start();
        this.roleSync.start();

        this.server.getPluginManager().callEvent(new PlayerJoinEvent(this.player, "joined"));

        assertEquals(1, joins(), "two start() calls registered the join listener twice: the second start adds a second "
                + "registration for the same manager, so every join is answered once per start. Joins answered: "
                + joins());
    }

    private int joins() {
        int count = 0;
        for (final org.mockito.invocation.Invocation invocation : org.mockito.Mockito.mockingDetails(this.links)
                .getInvocations()) {
            if ("isLinked".equals(invocation.getMethod().getName())) {
                count++;
            }
        }
        return count;
    }
}
