package dev.essence.discordlink.rolesync;

import dev.essence.core.UUIDPlayer;
import com.google.common.collect.BiMap;
import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.discordlink.DiscordLink;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class RoleSyncManager implements Listener {
    private final DiscordLink ess;
    private final Map<String, InteractionRole> groupToRoleMap = new HashMap<>();
    private final Map<String, String> roleIdToGroupMap = new HashMap<>();
    private final Semaphore syncSemaphore = new Semaphore(5);
    private BukkitTask syncTask;
    private int syncCursor = 0;
    private boolean started = false;

    public RoleSyncManager(final DiscordLink ess) {
        this.ess = ess;
        onReload();
    }

    /**
     * Registers the join listener and starts the walk that resyncs the store a slice at a time.
     *
     * <p>Wiring lives here rather than in the constructor so that {@link #shutdown()} has something to undo and a
     * second {@link #start()} cannot register the listener twice.</p>
     */
    public void start() {
        if (this.started) {
            return;
        }
        this.started = true;
        Bukkit.getPluginManager().registerEvents(this, this.ess.getPlugin());
        this.syncTask = this.ess.getEss().runTaskTimerAsynchronously(() -> {
            if (groupToRoleMap.isEmpty() && roleIdToGroupMap.isEmpty()) {
                return;
            }

            final BiMap<String, String> uuidToDiscordCopy = ess.getAccountStorage().getRawStorageMap();
            if (uuidToDiscordCopy.isEmpty()) {
                syncCursor = 0;
                return;
            }

            final List<Map.Entry<String, String>> entries = new ArrayList<>(uuidToDiscordCopy.entrySet());
            final int size = entries.size();
            if (syncCursor >= size) {
                syncCursor = 0;
            }

            final int start = syncCursor;
            final int end = Math.min(start + 50, size);
            syncCursor = end >= size ? 0 : end;

            final Map<String, InteractionRole> groupToRoleMapCopy = new HashMap<>(groupToRoleMap);
            final Map<String, String> roleIdToGroupMapCopy = new HashMap<>(roleIdToGroupMap);
            final boolean primaryOnly = ess.getSettings().isRoleSyncPrimaryGroupOnly();
            final boolean removeGroups = ess.getSettings().isRoleSyncRemoveGroups();
            final boolean removeRoles = ess.getSettings().isRoleSyncRemoveRoles();
            for (int i = start; i < end; i++) {
                final Map.Entry<String, String> entry = entries.get(i);
                sync(new UUIDPlayer(UUID.fromString(entry.getKey())), entry.getValue(), groupToRoleMapCopy, roleIdToGroupMapCopy, primaryOnly, removeGroups, removeRoles);
            }
        }, 0, ess.getSettings().getRoleSyncResyncDelay() * 1200L);
    }

    public void shutdown() {
        HandlerList.unregisterAll(this);
        if (this.syncTask != null) {
            this.syncTask.cancel();
            this.syncTask = null;
        }
        this.started = false;
    }

    /**
     * Syncs the roles for one linked pair.
     *
     * <p>A missing id is refused before anything is scheduled: {@code onJoin} reads {@code isLinked} and
     * {@code getDiscordId} as two steps, so a link removed between them arrives here with no account, and the lookup
     * that would follow asks Discord for a member without an id and throws where nothing sees it. The other caller,
     * {@code AccountLinkManager#tryRegisterAccount}, passes the id of the member it just linked.</p>
     *
     * @param uuid the player whose roles are synced
     * @param discordId the Discord account the link store holds for them, or null when there is no such link
     */
    public void sync(final UUID uuid, final String discordId) {
        if (discordId == null || discordId.isEmpty()) {
            return;
        }
        final Map<String, InteractionRole> groupToRoleMapCopy = new HashMap<>(groupToRoleMap);
        final Map<String, String> roleIdToGroupMapCopy = new HashMap<>(roleIdToGroupMap);
        final boolean primaryOnly = ess.getSettings().isRoleSyncPrimaryGroupOnly();
        final boolean removeGroups = ess.getSettings().isRoleSyncRemoveGroups();
        final boolean removeRoles = ess.getSettings().isRoleSyncRemoveRoles();
        sync(new UUIDPlayer(uuid), discordId, groupToRoleMapCopy, roleIdToGroupMapCopy, primaryOnly, removeGroups, removeRoles);
    }

    public void sync(final Player player, final String discordId, final Map<String, InteractionRole> groupToRoleMap, final Map<String, String> roleIdToGroupMap,
                     final boolean primaryOnly, final boolean removeGroups, final boolean removeRoles) {
        final List<String> groups = primaryOnly ?
                Collections.singletonList(ess.getEss().getPermissionsHandler().getGroup(player)) : ess.getEss().getPermissionsHandler().getGroups(player);
        ess.getEss().runTaskAsynchronously(() -> {
            if (!this.acquireSyncPermit("sync", player.getUniqueId(), discordId)) {
                return;
            }
            ess.getApi().getMemberById(discordId).thenCompose(member -> {
                // The lookup is where time passes, and the pair it was asked for can be gone by the time it answers:
                // a sync that still writes roles here gives them back to an account the store no longer links, and
                // because the store no longer holds the pair, no later pass takes them away again.
                if (!isStillLinked(player.getUniqueId(), discordId)) {
                    return CompletableFuture.completedFuture(null);
                }

                if (member == null) {
                    if (ess.getSettings().isUnlinkOnLeave()) {
                        ess.getLinkManager().removeAccount(ess.getEss().getUser(player), DiscordLinkStatusChangeEvent.Cause.UNSYNC_LEAVE);
                    } else {
                        ess.getEss().runTaskAsynchronously(() -> unSync(player.getUniqueId(), discordId));
                    }
                    return CompletableFuture.completedFuture(null);
                }

                final List<InteractionRole> toAdd = new ArrayList<>();
                final List<InteractionRole> toRemove = new ArrayList<>();

                for (final Map.Entry<String, InteractionRole> entry : groupToRoleMap.entrySet()) {
                    if (groups.contains(entry.getKey()) && !member.hasRole(entry.getValue())) {
                        toAdd.add(entry.getValue());
                    } else if (removeRoles && !groups.contains(entry.getKey()) && member.hasRole(entry.getValue())) {
                        toRemove.add(entry.getValue());
                    }
                }

                for (final Map.Entry<String, String> entry : roleIdToGroupMap.entrySet()) {
                    if (member.hasRole(entry.getKey()) && !groups.contains(entry.getValue())) {
                        ess.getEss().getPermissionsHandler().addToGroup(player, entry.getValue());
                    } else if (removeGroups && !member.hasRole(entry.getKey()) && groups.contains(entry.getValue())) {
                        ess.getEss().getPermissionsHandler().removeFromGroup(player, entry.getValue());
                    }
                }

                if (toAdd.isEmpty() && toRemove.isEmpty()) {
                    return CompletableFuture.completedFuture(null);
                }

                return ess.getApi()
                        .modifyMemberRoles(member, toAdd, toRemove)
                        .exceptionally(e -> {
                            ess.getLogger().log(Level.WARNING, "Failed to modify Discord roles for " + player.getUniqueId() + " / " + discordId, e);
                            return null;
                        });
            }).exceptionally(e -> {
                ess.getLogger().log(Level.WARNING, "Failed to fetch Discord member for " + player.getUniqueId() + " / " + discordId, e);
                return null;
            }).whenComplete((unused, throwable) -> syncSemaphore.release());
        });
    }

    /**
     * Takes one of the five permits a Discord lookup needs, and says so when it cannot.
     *
     * <p>A refusal used to return without a line: the grant or the removal then waits for the resync walk, which visits
     * fifty pairs per pass, so the member whose roles were skipped has nothing anywhere naming them.</p>
     *
     * @param what the operation that was skipped, for the warning
     * @param uuid the player whose roles were not synced
     * @param discordId the Discord account they are linked to
     * @return true when the caller may go ahead and touch Discord
     */
    private boolean acquireSyncPermit(final String what, final UUID uuid, final String discordId) {
        final boolean acquired;
        try {
            acquired = this.syncSemaphore.tryAcquire(5, TimeUnit.SECONDS);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            this.ess.getLogger().log(Level.WARNING, "The Discord role " + what + " for " + uuid + " / " + discordId
                    + " was interrupted before it started; the resync walk retries it", e);
            return false;
        }
        if (!acquired) {
            this.ess.getLogger().warning("The Discord role " + what + " for " + uuid + " / " + discordId
                    + " was skipped because five lookups were already in flight; the resync walk retries it");
        }
        return acquired;
    }

    public void unSync(final UUID uuid, final String discordId) {
        final boolean removeGroups = ess.getSettings().isRoleSyncRemoveGroups();
        final boolean removeRoles = ess.getSettings().isRoleSyncRemoveRoles();
        if (!removeGroups && !removeRoles) {
            return;
        }

        final Map<String, InteractionRole> groupToRoleMapCopy = new HashMap<>(groupToRoleMap);
        final Map<String, String> roleIdToGroupMapCopy = new HashMap<>(roleIdToGroupMap);

        final Player player = new UUIDPlayer(uuid);

        if (removeGroups) {
            for (final String group : roleIdToGroupMapCopy.values()) {
                ess.getEss().getPermissionsHandler().removeFromGroup(player, group);
            }
        }

        if (!removeRoles) {
            return;
        }

        ess.getEss().runTaskAsynchronously(() -> {
            if (!this.acquireSyncPermit("unsync", uuid, discordId)) {
                return;
            }
            ess.getApi().getMemberById(discordId).thenCompose(member -> {
                // Check if the member is no longer in the guild (null), they don't have any roles anyway.
                if (member == null) {
                    return CompletableFuture.completedFuture(null);
                }
                return ess.getApi().modifyMemberRoles(member, null, groupToRoleMapCopy.values()).exceptionally(e -> {
                    ess.getLogger().log(Level.WARNING, "Failed to remove Discord roles for " + uuid + " / " + discordId, e);
                    return null;
                });
            }).exceptionally(e -> {
                ess.getLogger().log(Level.WARNING, "Failed to fetch Discord member for unsync " + uuid + " / " + discordId, e);
                return null;
            }).whenComplete((unused, throwable) -> syncSemaphore.release());
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        ess.getEss().runTaskAsynchronously(() -> {
            if (ess.getLinkManager().isLinked(event.getPlayer().getUniqueId())) {
                sync(event.getPlayer().getUniqueId(), ess.getLinkManager().getDiscordId(event.getPlayer().getUniqueId()));
            }
        });
    }

    public void onReload() {
        groupToRoleMap.clear();
        roleIdToGroupMap.clear();

        final List<String> groups = ess.getEss().getPermissionsHandler().getGroups();

        for (final Map.Entry<String, String> entry : ess.getSettings().getRoleSyncGroups().entrySet()) {
            if (isExampleRole(entry.getValue())) {
                continue;
            }

            final String group = entry.getKey();
            final InteractionRole role = ess.getApi().getRole(entry.getValue());
            if (!groups.contains(group)) {
                ess.getLogger().warning(ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkInvalidGroup", group, entry.getValue(), groups)));
                continue;
            }
            if (role == null) {
                ess.getLogger().warning(ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkInvalidRole", entry.getValue(), group)));
                continue;
            }

            if (role.isManaged() || role.isPublicRole()) {
                ess.getLogger().warning(ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkInvalidRoleManaged", role.getName(), role.getId())));
                continue;
            }

            if (!role.canInteract()) {
                ess.getLogger().warning(ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkInvalidRoleInteract", role.getName(), role.getId())));
                continue;
            }

            groupToRoleMap.put(group, role);
        }

        for (final Map.Entry<String, String> entry : ess.getSettings().getRoleSyncRoles().entrySet()) {
            if (isExampleRole(entry.getKey())) {
                continue;
            }

            final InteractionRole role = ess.getApi().getRole(entry.getKey());
            final String group = entry.getValue();
            if (role == null) {
                ess.getLogger().warning(ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkInvalidRole", entry.getKey(), group)));
                continue;
            }
            if (!groups.contains(group)) {
                ess.getLogger().warning(ess.getEss().getAdventureFacet().miniToLegacy(tlLiteral("discordLinkInvalidGroup", group, entry.getKey(), groups)));
                continue;
            }

            roleIdToGroupMap.put(role.getId(), group);
        }
    }

    /**
     * Whether the store still holds exactly this player and this Discord account.
     *
     * @param uuid the player the pair was read from
     * @param discordId the Discord account the pair named
     * @return true when that is still the stored link
     */
    private boolean isStillLinked(final UUID uuid, final String discordId) {
        return discordId != null && discordId.equals(ess.getAccountStorage().getDiscordId(uuid));
    }

    private boolean isExampleRole(final String role) {
        return role.equals("0") || role.equals("11111111111111111") || role.equals("22222222222222222") || role.equals("33333333333333333");
    }
}
