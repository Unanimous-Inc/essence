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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a role sync the manager could not start is reported rather than dropped in silence.
 *
 * <p>{@code RoleSyncManager#sync} and {@code #unSync} ask the five-permit {@code syncSemaphore} for a permit before they
 * touch Discord, and a refusal — five lookups already in flight for longer than the five-second wait — returned without
 * a log line and without a retry on that call. The pair is retried only by the resync walk, which visits fifty pairs per
 * pass, so a member who linked while the permits were taken learns their roles are synced and stays ungranted for
 * however long the walk takes to come round. Nothing anywhere said the grant was skipped.</p>
 */
public class RoleSyncSemaphoreDropTest {

    private static final UUID PLAYER = UUID.fromString("d1f4b8c2-5a37-4e19-8b62-9c0d3e7a51f8");
    private static final String DISCORD_ID = "777777777777777777";
    private static final int PERMITS = 5;

    @TempDir
    File dataFolder;

    private final List<String> warnings = new ArrayList<>();
    private final List<UUID> blockingPlayers = new ArrayList<>();
    private final Map<String, CompletableFuture<InteractionMember>> lookups = new HashMap<>();
    private AccountStorage storage;
    private RoleSyncManager roleSync;

    @BeforeEach
    public void openManager() throws Exception {
        MockBukkit.mock();
        final Logger logger = Logger.getLogger("rolesync-semaphore-test");
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(final LogRecord record) {
                warnings.add(record.getLevel() + " " + record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });

        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(logger);
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);

        final Map<String, String> groups = new HashMap<>();
        groups.put("moderator", "888888888888888888");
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
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        });
        final PermissionsHandler permissions = mock(PermissionsHandler.class);
        when(ess.getPermissionsHandler()).thenReturn(permissions);
        when(permissions.getGroups(any(OfflinePlayer.class))).thenReturn(Collections.singletonList("moderator"));
        when(permissions.getGroups()).thenReturn(Collections.singletonList("moderator"));

        final InteractionRole role = mock(InteractionRole.class);
        when(role.getId()).thenReturn("888888888888888888");
        when(role.getName()).thenReturn("Moderator");
        when(role.canInteract()).thenReturn(true);

        final DiscordService api = mock(DiscordService.class);
        when(plugin.getApi()).thenReturn(api);
        when(api.getRole("888888888888888888")).thenReturn(role);
        // Every lookup is held open, so each sync that gets a permit keeps it: five of them take the whole semaphore.
        when(api.getMemberById(any(String.class))).thenAnswer(invocation ->
                this.lookups.computeIfAbsent(invocation.<String>getArgument(0), key -> new CompletableFuture<>()));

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
    public void aSyncTheManagerCouldNotStartIsReportedNotDropped() {
        this.holdEveryPermit();
        final UUID late = UUID.fromString("2b7d9e14-8c05-4f36-a91d-6e7c8b2f0453");

        this.roleSync.sync(late, "999999999999999999");

        assertEquals(1, this.warningsNamed(late), "the role sync for " + late + " was dropped without a word: the log said"
                + " " + this.warnings + ", and the player who linked while five lookups were in flight is ungranted until"
                + " the resync walk comes round to them, with nothing saying so");
        assertTrue(this.lastWarning().contains(late.toString()),
                "the dropped sync was reported without naming the player it was for: " + this.warnings);
    }

    @Test
    public void aSyncTheManagerStartedIsNotReported() {
        final UUID early = UUID.fromString("9c3a6f27-1d84-4b50-a6e9-7f2d5c8b13a4");

        this.roleSync.sync(early, "999999999999999999");

        assertEquals(0, this.warningsNamed(early), "a sync that started was reported as dropped: " + this.warnings);
    }

    private void holdEveryPermit() {
        for (int i = 0; i < PERMITS; i++) {
            final UUID player = UUID.fromString(String.format("00000000-0000-4000-8000-%012d", i));
            this.blockingPlayers.add(player);
            this.roleSync.sync(player, String.format("1111111111111111%02d", i));
        }
        assertEquals(PERMITS, this.lookups.size(),
                "the fixture could not start " + PERMITS + " lookups, so no permit is held below: " + this.lookups.keySet());
    }

    private long warningsNamed(final UUID player) {
        return this.warnings.stream().filter(line -> line.startsWith(Level.WARNING.getName()) && line.contains(player.toString())).count();
    }

    private String lastWarning() {
        return this.warnings.isEmpty() ? "" : this.warnings.get(this.warnings.size() - 1);
    }
}
