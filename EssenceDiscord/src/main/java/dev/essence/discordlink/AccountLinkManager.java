package dev.essence.discordlink;

import dev.essence.core.IEssenceModule;
import com.google.common.base.Preconditions;
import dev.essence.legacy.api.IUser;
import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.discordlink.DiscordLinkService;
import dev.essence.discordlink.rolesync.RoleSyncManager;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class AccountLinkManager implements IEssenceModule, DiscordLinkService {
    private static final char[] CODE_CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    private final DiscordLink ess;
    private final AccountStorage storage;
    private final RoleSyncManager roleSyncManager;

    private final Map<String, UUID> codeToUuidMap = new ConcurrentHashMap<>();

    public AccountLinkManager(DiscordLink ess, AccountStorage storage, RoleSyncManager roleSyncManager) {
        this.ess = ess;
        this.storage = storage;
        this.roleSyncManager = roleSyncManager;
    }

    public String createCode(final UUID uuid) throws IllegalArgumentException {
        final Optional<Map.Entry<String, UUID>> prevCode = codeToUuidMap.entrySet().stream().filter(stringUUIDEntry -> stringUUIDEntry.getValue().equals(uuid)).findFirst();
        if (prevCode.isPresent()) {
            throw new IllegalArgumentException(prevCode.get().getKey());
        }

        final String code = generateCode();

        codeToUuidMap.put(code, uuid);
        return code;
    }

    public UUID getPendingUUID(final String code) {
        return codeToUuidMap.remove(code);
    }

    @Override
    public String getDiscordId(final UUID uuid) {
        return storage.getDiscordId(uuid);
    }

    public IUser getUser(final String discordId) {
        final UUID uuid = getUUID(discordId);
        if (uuid == null) {
            return null;
        }
        return ess.getEss().getUser(uuid);
    }

    @Override
    public UUID getUUID(final String discordId) {
        return storage.getUUID(discordId);
    }

    @Override
    public boolean unlinkAccount(InteractionMember member) {
        Preconditions.checkNotNull(member, "member cannot be null");

        return isLinked(member.getId()) && removeAccount(member, DiscordLinkStatusChangeEvent.Cause.UNSYNC_API);
    }

    public boolean removeAccount(final InteractionMember member, final DiscordLinkStatusChangeEvent.Cause cause) {
        final UUID uuid = getUUID(member.getId());
        if (storage.remove(member.getId())) {
            dev.essence.core.metrics.MetricsAccess.increment(ess.getEss(), dev.essence.core.metrics.MetricsCatalog.KEY_DISCORD_UNLINKED);
            ensureAsync(() -> {
                final IUser user = ess.getEss().getUser(uuid);
                ensureSync(() -> ess.getServer().getPluginManager().callEvent(new DiscordLinkStatusChangeEvent(user, member, member.getId(), false, cause)));

                roleSyncManager.unSync(uuid, member.getId());
            });
            return true;
        }
        return false;
    }

    @Override
    public boolean unlinkAccount(UUID uuid) {
        Preconditions.checkNotNull(uuid, "uuid cannot be null");

        if (!isLinked(uuid)) {
            return false;
        }

        // Answered by the write rather than before it: storage.remove writes on this thread and throws when the disk
        // refuses, so a caller that is told true has a removal on disk, and one that is not keeps its link.
        return removeAccount(uuid, DiscordLinkStatusChangeEvent.Cause.UNSYNC_API);
    }

    public boolean removeAccount(final IUser user, final DiscordLinkStatusChangeEvent.Cause cause) {
        final UUID uuid = user.getBase() != null ? user.getBase().getUniqueId() : user.getUUID();
        return removeAccount(uuid, cause);
    }

    /**
     * Removes the link a uuid holds, whether or not that player is connected.
     *
     * <p>The link lives in the store, not on the player, so an offline player is the ordinary case here: the removal
     * writes the store, drops the roles the link was granted and increments the unlink metric either way. The status
     * event fires when the user object exists and names a member; a removal with no loaded user is silent to that
     * event and nothing else.</p>
     *
     * @param uuid the player whose link is removed
     * @param cause the cause carried by the status event when the removal is announced
     * @return true when a link was removed
     */
    public boolean removeAccount(final UUID uuid, final DiscordLinkStatusChangeEvent.Cause cause) {
        final String id = getDiscordId(uuid);
        if (storage.remove(uuid)) {
            dev.essence.core.metrics.MetricsAccess.increment(ess.getEss(), dev.essence.core.metrics.MetricsCatalog.KEY_DISCORD_UNLINKED);
            final IUser user = ess.getEss().getUser(uuid);
            if (user != null && id != null) {
                ess.getApi().getMemberById(id).thenAccept(member -> ensureSync(() ->
                        ess.getServer().getPluginManager().callEvent(new DiscordLinkStatusChangeEvent(user, member, id, false, cause))));
            }

            if (id != null) {
                ensureAsync(() -> roleSyncManager.unSync(uuid, id));
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean linkAccount(UUID uuid, InteractionMember member) {
        Preconditions.checkNotNull(uuid, "uuid cannot be null");
        Preconditions.checkNotNull(member, "member cannot be null");

        if (isLinked(uuid) || isLinked(member.getId())) {
            return false;
        }

        registerAccount(uuid, member, DiscordLinkStatusChangeEvent.Cause.SYNC_API);
        return true;
    }

    public void registerAccount(final UUID uuid, final InteractionMember member, final DiscordLinkStatusChangeEvent.Cause cause) {
        this.tryRegisterAccount(uuid, member, cause);
    }

    /**
     * Links the pair unless either side is already linked to something else, and says whether it did.
     *
     * <p>The caller checks whether the player is linked before it asks for this write, and nothing made those two
     * steps atomic: two redemptions of one code could both pass the check and both write. The check is repeated here,
     * under the same lock as the write, so the answer the caller got is still true when it lands - and the answer is
     * returned, because a caller that is not told about the refusal tells the player the link happened.</p>
     *
     * @param uuid the player the code was issued for
     * @param member the Discord account redeeming it
     * @param cause the cause carried by the status event when the link is made
     * @return true when the pair is now linked, false when an existing link refused it
     */
    public synchronized boolean tryRegisterAccount(final UUID uuid, final InteractionMember member, final DiscordLinkStatusChangeEvent.Cause cause) {
        final String playerLink = storage.getDiscordId(uuid);
        if (playerLink != null && !playerLink.equals(member.getId())) {
            return false;
        }
        final UUID memberLink = storage.getUUID(member.getId());
        if (memberLink != null && !memberLink.equals(uuid)) {
            return false;
        }
        storage.add(uuid, member.getId());
        dev.essence.core.metrics.MetricsAccess.increment(ess.getEss(), dev.essence.core.metrics.MetricsCatalog.KEY_DISCORD_LINKED);
        ensureAsync(() -> roleSyncManager.sync(uuid, member.getId()));
        ensureAsync(() -> {
            final IUser user = ess.getEss().getUser(uuid);
            ensureSync(() -> ess.getServer().getPluginManager().callEvent(new DiscordLinkStatusChangeEvent(user, member, member.getId(), true, cause)));
        });
        return true;
    }

    private void ensureSync(final Runnable runnable) {
        if (ess.getServer().isPrimaryThread()) {
            runnable.run();
            return;
        }
        ess.getEss().scheduleSyncDelayedTask(runnable);
    }

    private void ensureAsync(final Runnable runnable) {
        if (!ess.getServer().isPrimaryThread()) {
            runnable.run();
            return;
        }
        ess.getEss().runTaskAsynchronously(runnable);
    }

    private String generateCode() {
        final char[] code = new char[8];
        final Random random = ThreadLocalRandom.current();

        for (int i = 0; i < 8; i++) {
            code[i] = CODE_CHARACTERS[random.nextInt(CODE_CHARACTERS.length)];
        }
        final String result = new String(code);

        if (codeToUuidMap.containsKey(result)) {
            // If this happens, buy a lottery ticket.
            return generateCode();
        }
        return result;
    }

    @Override
    public Map<String, String> getAllLinkedPlayers() {
        return Collections.unmodifiableMap(storage.getRawStorageMap());
    }
}
