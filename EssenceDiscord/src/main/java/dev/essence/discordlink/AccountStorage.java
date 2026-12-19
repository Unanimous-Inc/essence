package dev.essence.discordlink;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.common.collect.Maps;
import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

public class AccountStorage {
    private final Gson gson = new Gson();
    private final DiscordLink plugin;
    private final File accountFile;
    private final BiMap<String, String> uuidToDiscordIdMap;
    private final AtomicBoolean mapDirty = new AtomicBoolean(false);
    private final ScheduledExecutorService executorService = Executors.newSingleThreadScheduledExecutor();

    public AccountStorage(final DiscordLink plugin) throws IOException {
        this.plugin = plugin;
        this.accountFile = new File(plugin.getDataFolder(), "accounts.json");
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            throw new IOException("Unable to create account file!");
        }
        if (!accountFile.exists() && !accountFile.createNewFile()) {
            throw new IOException("Unable to create account file!");
        }
        try (final Reader reader = new FileReader(accountFile)) {
            final Map<String, String> map = gson.fromJson(reader, new TypeToken<Map<String, String>>() {}.getType());
            uuidToDiscordIdMap = map == null ? Maps.synchronizedBiMap(HashBiMap.create()) : Maps.synchronizedBiMap(HashBiMap.create(map));
        }

        executorService.scheduleWithFixedDelay(() -> {
            if (!mapDirty.compareAndSet(true, false)) {
                return;
            }

            if (plugin.getEss().getSettings().isDebug()) {
                plugin.getLogger().log(Level.INFO, "Saving linked discord accounts to disk...");
            }

            final Map<String, String> clone;
            clone = new HashMap<>(uuidToDiscordIdMap);
            try (final Writer writer = new FileWriter(accountFile)) {
                gson.toJson(clone, writer);
            } catch (IOException e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to save link accounts!", e);
                mapDirty.set(true); // mark the map as dirty and pray it fixes itself :D
            }
        }, 10, 10, TimeUnit.SECONDS);
    }

    public BiMap<String, String> getRawStorageMap() {
        return HashBiMap.create(uuidToDiscordIdMap);
    }

    public void add(final UUID uuid, final String discordId) {
        final String key = uuid.toString();
        final String previous = uuidToDiscordIdMap.get(key);
        // forcePut keeps values unique, so it also drops whoever held this Discord id: that row has to come back
        // too, or a refused write leaves memory missing a player whose link is still on disk.
        final String evicted = uuidToDiscordIdMap.inverse().get(discordId);
        uuidToDiscordIdMap.forcePut(key, discordId);
        persistOrRestore(() -> {
            if (previous == null) {
                uuidToDiscordIdMap.remove(key);
            } else {
                uuidToDiscordIdMap.forcePut(key, previous);
            }
            if (evicted != null && !evicted.equals(key)) {
                uuidToDiscordIdMap.forcePut(evicted, discordId);
            }
        });
    }

    public boolean remove(final UUID uuid) {
        final String key = uuid.toString();
        final String previous = uuidToDiscordIdMap.get(key);
        if (previous == null) {
            return false;
        }
        uuidToDiscordIdMap.remove(key);
        persistOrRestore(() -> uuidToDiscordIdMap.forcePut(key, previous));
        return true;
    }

    public boolean remove(final String discordId) {
        final String key = uuidToDiscordIdMap.inverse().get(discordId);
        if (key == null) {
            return false;
        }
        final String previous = uuidToDiscordIdMap.remove(key);
        persistOrRestore(() -> {
            if (previous != null) {
                uuidToDiscordIdMap.forcePut(key, previous);
            }
        });
        return true;
    }

    public UUID getUUID(final String discordId) {
        final String uuid = uuidToDiscordIdMap.inverse().get(discordId);
        return uuid == null ? null : UUID.fromString(uuid);
    }

    public String getDiscordId(final UUID uuid) {
        return uuidToDiscordIdMap.get(uuid.toString());
    }

    /**
     * Writes the file the store makes a link real in, and undoes the change in memory when the write is refused.
     *
     * <p>A caller that announced the link first would leave the player told, the roles synced and no row on disk,
     * which nothing can reconcile after a restart: the write happens before the caller is answered, and a refused
     * write is thrown at it rather than logged by a later task.</p>
     *
     * @param restore what to undo in memory when the file could not be written
     */
    private void persistOrRestore(final Runnable restore) {
        try {
            synchronized (this) {
                final Map<String, String> snapshot = new HashMap<>(uuidToDiscordIdMap);
                try (final Writer writer = new FileWriter(accountFile)) {
                    gson.toJson(snapshot, writer);
                }
                mapDirty.set(false);
            }
        } catch (final IOException e) {
            restore.run();
            throw new UncheckedIOException("Unable to save the linked Discord accounts", e);
        }
    }

    public void queueSave() {
        mapDirty.set(true);
    }

    public void shutdown() {
        try {
            executorService.shutdown();
            if (!executorService.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().log(Level.SEVERE, "Timed out while saving!");
                executorService.shutdownNow();
            }
            if (mapDirty.get()) {
                try (final Writer writer = new FileWriter(accountFile)) {
                    gson.toJson(uuidToDiscordIdMap, writer);
                }
            }
        } catch (InterruptedException | IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to shutdown link accounts save!", e);
            executorService.shutdownNow();
        }
    }
}
