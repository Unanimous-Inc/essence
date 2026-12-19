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

import dev.essence.core.IEssence;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.api.v2.services.discord.DiscordService;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discordlink.AccountStorage;
import dev.essence.discordlink.DiscordLink;
import dev.essence.discordlink.DiscordLinkSettings;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins that a role sync which throws before its future exists does not spend one of the five permits that gate every
 * sync for the whole server.
 *
 * <p>{@code RoleSyncManager} holds five permits and lets fifty links sync at a time; the permit is released when the
 * member lookup's future finishes. JDA parses the id before it returns a future, so a stored id that is not a snowflake
 * throws on the calling thread and never reaches that release: five such ids - a hand-edited or migrated
 * {@code accounts.json} is enough - and every later sync waits five seconds for a permit, gives up silently, and role
 * sync stops for every player without a single line in the log.</p>
 */
public class RoleSyncPermitTest {

    private static final UUID PLAYER = UUID.fromString("6f2a1c58-9b47-4d1e-8a03-5c7b2e9d14f6");
    private static final String MALFORMED_ID = "not-a-snowflake";
    private static final String DISCORD_ID = "666666666666666666";

    private DiscordService api;
    private RoleSyncManager manager;

    @BeforeEach
    public void openSync() {
        MockBukkit.mock();

        final DiscordLink link = mock(DiscordLink.class);
        final EssenceDiscord plugin = mock(EssenceDiscord.class);
        when(link.getPlugin()).thenReturn(plugin);
        when(plugin.getName()).thenReturn("EssenceDiscord");
        when(plugin.isEnabled()).thenReturn(true);
        when(plugin.getPluginLoader()).thenReturn(MockBukkit.createMockPlugin("EssenceDiscord").getPluginLoader());

        final IEssence ess = mock(IEssence.class);
        when(link.getEss()).thenReturn(ess);
        when(link.getServer()).thenReturn(Bukkit.getServer());
        when(link.getLogger()).thenReturn(Logger.getLogger("role-sync-permit-test"));

        this.api = mock(DiscordService.class);
        when(link.getApi()).thenReturn(this.api);

        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.getRoleSyncGroups()).thenReturn(Collections.<String, String>emptyMap());
        when(settings.getRoleSyncRoles()).thenReturn(Collections.<String, String>emptyMap());
        when(settings.isRoleSyncPrimaryGroupOnly()).thenReturn(true);
        when(settings.getRoleSyncResyncDelay()).thenReturn(1);
        when(link.getSettings()).thenReturn(settings);
        when(link.getAccountStorage()).thenReturn(mock(AccountStorage.class));

        final PermissionsHandler permissions = mock(PermissionsHandler.class);
        when(permissions.getGroups()).thenReturn(Collections.singletonList("default"));
        when(permissions.getGroup(any(OfflinePlayer.class))).thenReturn("default");
        when(permissions.getGroups(any(OfflinePlayer.class))).thenReturn(Collections.singletonList("default"));
        when(ess.getPermissionsHandler()).thenReturn(permissions);
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            ((Runnable) invocation.getArgument(0)).run();
            return mock(BukkitTask.class);
        });
        when(ess.runTaskTimerAsynchronously(any(Runnable.class), anyLong(), anyLong())).thenReturn(mock(BukkitTask.class));

        this.manager = new RoleSyncManager(link);
    }

    @AfterEach
    public void closeSync() {
        MockBukkit.unmock();
    }

    @Test
    public void aSyncThatThrowsDoesNotSpendItsPermit() {
        when(this.api.getMemberById(anyString())).thenThrow(new IllegalArgumentException("not a snowflake"));

        this.syncAndSwallow(MALFORMED_ID);

        when(this.api.getMemberById(DISCORD_ID)).thenReturn(CompletableFuture.completedFuture(null));
        this.syncAndSwallow(DISCORD_ID);

        verify(this.api).getMemberById(DISCORD_ID);
    }

    @Test
    public void fiveSyncsThatThrowDoNotStopRoleSyncForEveryoneElse() {
        when(this.api.getMemberById(anyString())).thenThrow(new IllegalArgumentException("not a snowflake"));
        for (int i = 0; i < 5; i++) {
            this.syncAndSwallow(MALFORMED_ID);
        }

        when(this.api.getMemberById(DISCORD_ID)).thenReturn(CompletableFuture.completedFuture(null));
        this.syncAndSwallow(DISCORD_ID);

        verify(this.api).getMemberById(DISCORD_ID);
    }

    /**
     * Runs one sync the way the scheduler does: a lookup that throws on the calling thread surfaces as a logged
     * exception from the async task, not as a throw at the caller, so the permit leak has to be observed from the next
     * sync rather than from this one.
     *
     * @param discordId the id the sync looks up
     */
    private void syncAndSwallow(final String discordId) {
        try {
            this.manager.sync(PLAYER, discordId);
        } catch (final RuntimeException loggedByTheScheduler) {
            // Bukkit logs what an async task throws; the sync call itself reports nothing to its caller.
        }
    }
}
