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
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.core.IEssence;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discordlink.AccountStorage;
import dev.essence.discordlink.DiscordLink;
import dev.essence.discordlink.DiscordLinkSettings;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import dev.essence.discord.DiscordTestTeardown;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins that a role sync with no Discord account to sync against does not ask Discord for one.
 *
 * <p>{@code RoleSyncManager#onJoin} reads {@code isLinked(uuid)} and then {@code getDiscordId(uuid)}, two separate map
 * reads: a link removed between them hands {@code sync} a null id. The chain then calls
 * {@code ess.getApi().getMemberById(null)} before the {@code isStillLinked} guard that would have refused a null id, and
 * a null there throws inside the async task, where nothing logs it. The window is short, which is why it is rare — not
 * why the public method may be handed a missing id and hand it on.</p>
 */
public class RoleSyncMissingIdTest {

    private static final UUID PLAYER = UUID.fromString("5e8c2a71-3b46-4d09-9f27-b1e6c4a8d035");
    private static final String ROLE_ID = "888888888888888888";
    private static final String DISCORD_ID = "777777777777777777";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private RoleSyncManager roleSync;
    private DiscordService api;

    @BeforeEach
    public void openManager() throws Exception {
        MockBukkit.mock();
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("rolesync-missing-id-test"));
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);

        final Map<String, String> groups = new HashMap<>();
        groups.put("moderator", ROLE_ID);
        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.getRoleSyncGroups()).thenReturn(groups);
        when(settings.getRoleSyncRoles()).thenReturn(new HashMap<String, String>());
        when(settings.isRoleSyncPrimaryGroupOnly()).thenReturn(false);
        when(settings.isRoleSyncRemoveGroups()).thenReturn(true);
        when(settings.isRoleSyncRemoveRoles()).thenReturn(true);
        when(plugin.getSettings()).thenReturn(settings);

        final IEssence ess = mock(IEssence.class);
        when(plugin.getEss()).thenReturn(ess);
        final EssenceDiscord module = mock(EssenceDiscord.class);
        when(module.isEnabled()).thenReturn(true);
        final PluginLoader loader = mock(PluginLoader.class);
        when(loader.createRegisteredListeners(any(Listener.class), any(Plugin.class)))
                .thenReturn(Collections.<Class<? extends org.bukkit.event.Event>,
                        java.util.Set<org.bukkit.plugin.RegisteredListener>>emptyMap());
        when(module.getPluginLoader()).thenReturn(loader);
        when(plugin.getPlugin()).thenReturn(module);
        // The scheduler runs the task where it is submitted, so a throw lands in this case instead of on a thread.
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        });
        final PermissionsHandler permissions = mock(PermissionsHandler.class);
        when(ess.getPermissionsHandler()).thenReturn(permissions);
        when(permissions.getGroups(any(OfflinePlayer.class))).thenReturn(Collections.singletonList("moderator"));
        when(permissions.getGroups()).thenReturn(Collections.singletonList("moderator"));

        final InteractionRole role = mock(InteractionRole.class);
        when(role.getId()).thenReturn(ROLE_ID);
        when(role.getName()).thenReturn("Moderator");
        when(role.canInteract()).thenReturn(true);

        this.api = mock(DiscordService.class);
        when(plugin.getApi()).thenReturn(this.api);
        when(this.api.getRole(ROLE_ID)).thenReturn(role);
        when(this.api.getMemberById(any(String.class)))
                .thenReturn(CompletableFuture.<InteractionMember>completedFuture(null));

        this.storage = new AccountStorage(plugin);
        when(plugin.getAccountStorage()).thenReturn(this.storage);
        this.roleSync = new RoleSyncManager(plugin);
    }

    @AfterEach
    public void closeManager() {
        this.storage.shutdown();
        try {
            DiscordTestTeardown.settleAsyncWork(MockBukkit.getMock());
        } finally {
            // Unmock even when the settle fails: a class that leaked work has to fail for itself, and an
            // unmock skipped here leaves the mock standing so the next class dies on "Already mocking" and
            // blames a class that did nothing wrong.
            MockBukkit.unmock();
        }
    }

    @Test
    public void aSyncWithNoDiscordIdNeitherAsksDiscordNorThrows() {
        assertDoesNotThrow(() -> this.roleSync.sync(PLAYER, null),
                "the role sync for " + PLAYER + " with no Discord account to sync against threw out of the call: the"
                        + " null id reached the api inside an async task, where nothing logs it");

        verify(this.api, never()).getMemberById(isNull());
        verify(this.api, never()).getMemberById(any(String.class));
    }

    @Test
    public void aSyncWithADiscordIdStillAsksDiscord() {
        this.roleSync.sync(PLAYER, DISCORD_ID);

        verify(this.api, times(1)).getMemberById(DISCORD_ID);
    }
}
