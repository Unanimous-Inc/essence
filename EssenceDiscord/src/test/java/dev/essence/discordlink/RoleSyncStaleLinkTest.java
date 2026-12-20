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
package dev.essence.discordlink;

import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.DiscordService;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.core.IEssence;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discordlink.rolesync.RoleSyncManager;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a role sync grants nothing once the link it was computed from is gone.
 *
 * <p>{@link RoleSyncManager#sync(UUID, String)} reads the pair, asks Discord for the member and only then writes the
 * roles and the permission groups. The lookup is where time passes: a player unlinks with {@code /unlink}, an operator
 * removes the link through the API, or the resync walk hands on a pair it snapshotted before the removal - and the sync
 * that was already in flight finishes after the un-sync has stripped the roles. Nothing re-reads the pair, so the late
 * write is the last one, and because the store no longer holds the pair no later pass takes the role back.</p>
 */
public class RoleSyncStaleLinkTest {

    private static final UUID PLAYER = UUID.fromString("c4a1f2d9-6b30-4e77-9d51-0f8b6a2c7e13");
    private static final String DISCORD_ID = "444444444444444444";
    private static final String GROUP = "moderator";
    private static final String ROLE_ID = "555555555555555555";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private AccountLinkManager accounts;
    private RoleSyncManager roleSync;
    private DiscordService api;
    private InteractionMember member;
    private InteractionRole role;
    private CompletableFuture<InteractionMember> syncLookup;
    private CompletableFuture<InteractionMember> unlinkLookup;
    private final List<Collection<InteractionRole>> rolesAdded = new ArrayList<>();
    private final List<Collection<InteractionRole>> rolesRemoved = new ArrayList<>();

    @BeforeEach
    public void openStore() throws Exception {
        MockBukkit.mock();
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("rolesync-stale-link-test"));
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);

        final Map<String, String> groups = new HashMap<>();
        groups.put(GROUP, ROLE_ID);
        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.getRoleSyncGroups()).thenReturn(groups);
        when(settings.getRoleSyncRoles()).thenReturn(new HashMap<String, String>());
        when(settings.isRoleSyncPrimaryGroupOnly()).thenReturn(false);
        when(settings.isRoleSyncRemoveGroups()).thenReturn(true);
        when(settings.isRoleSyncRemoveRoles()).thenReturn(true);
        when(plugin.getSettings()).thenReturn(settings);

        final IEssence ess = mock(IEssence.class);
        when(plugin.getEss()).thenReturn(ess);
        // The manager wires its listener in its constructor, so the fixture has to stand in for the loader behind it.
        final EssenceDiscord module = mock(EssenceDiscord.class);
        when(module.isEnabled()).thenReturn(true);
        final PluginLoader loader = mock(PluginLoader.class);
        when(loader.createRegisteredListeners(any(Listener.class), any(Plugin.class)))
                .thenReturn(Collections.<Class<? extends org.bukkit.event.Event>,
                        java.util.Set<org.bukkit.plugin.RegisteredListener>>emptyMap());
        when(module.getPluginLoader()).thenReturn(loader);
        when(plugin.getPlugin()).thenReturn(module);
        // A scheduler that runs the task where it is submitted: which thread the sync runs on is not this case's subject.
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        });
        final PermissionsHandler permissions = mock(PermissionsHandler.class);
        when(ess.getPermissionsHandler()).thenReturn(permissions);
        when(permissions.getGroups(any(OfflinePlayer.class))).thenReturn(Collections.singletonList(GROUP));
        when(permissions.getGroups()).thenReturn(Collections.singletonList(GROUP));

        this.role = mock(InteractionRole.class);
        when(this.role.getId()).thenReturn(ROLE_ID);
        when(this.role.getName()).thenReturn("Moderator");
        when(this.role.canInteract()).thenReturn(true);

        this.api = mock(DiscordService.class);
        when(plugin.getApi()).thenReturn(this.api);
        when(this.api.getRole(ROLE_ID)).thenReturn(this.role);
        this.syncLookup = new CompletableFuture<>();
        this.unlinkLookup = new CompletableFuture<>();
        when(this.api.getMemberById(DISCORD_ID)).thenReturn(this.syncLookup, this.unlinkLookup);
        when(this.api.modifyMemberRoles(any(InteractionMember.class), any(), any())).thenAnswer(invocation -> {
            this.rolesAdded.add(copied(invocation.getArgument(1)));
            this.rolesRemoved.add(copied(invocation.getArgument(2)));
            return CompletableFuture.completedFuture(null);
        });

        this.member = mock(InteractionMember.class);
        when(this.member.getId()).thenReturn(DISCORD_ID);
        when(this.member.hasRole(any(InteractionRole.class))).thenReturn(false);

        this.storage = new AccountStorage(plugin);
        this.roleSync = new RoleSyncManager(plugin);
        this.accounts = new AccountLinkManager(plugin, this.storage, this.roleSync);
        when(plugin.getAccountStorage()).thenReturn(this.storage);
        when(plugin.getLinkManager()).thenReturn(this.accounts);
    }

    @AfterEach
    public void closeStore() {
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
    public void aSyncAlreadyFetchingGrantsNothingOnceTheLinkIsGone() throws Exception {
        this.storage.add(PLAYER, DISCORD_ID);
        this.roleSync.sync(PLAYER, DISCORD_ID);

        this.accounts.removeAccount(PLAYER, DiscordLinkStatusChangeEvent.Cause.UNSYNC_PLAYER);
        this.unlinkLookup.complete(this.member);
        assertTrue(this.rolesRemoved.stream().anyMatch(removed -> removed.contains(this.role)),
                "the unlink never took the role away, so this case proved nothing about the sync that outlived it: "
                        + "the roles stripped were " + this.rolesRemoved);

        this.syncLookup.complete(this.member);

        assertTrue(this.rolesAdded.stream().noneMatch(added -> added.contains(this.role)),
                "a role sync that was still fetching the Discord member when the link was removed gave that account "
                        + "the moderator role: /unlink strips the roles and the store forgets the pair, so the sync's "
                        + "late write is the last one and nothing takes the role back until an operator does it by hand. "
                        + "Roles added after the unlink: " + this.rolesAdded);
    }

    private static Collection<InteractionRole> copied(final Collection<InteractionRole> roles) {
        return roles == null ? Collections.<InteractionRole>emptyList() : new ArrayList<>(roles);
    }
}
