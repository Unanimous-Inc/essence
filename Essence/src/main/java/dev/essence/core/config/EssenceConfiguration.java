package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.config.annotations.DeleteIfIncomplete;
import dev.essence.core.config.annotations.DeleteOnEmpty;
import dev.essence.core.config.entities.CommandCooldown;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.config.processors.DeleteIfIncompleteProcessor;
import dev.essence.core.config.processors.DeleteOnEmptyProcessor;
import dev.essence.core.config.serializers.BigDecimalTypeSerializer;
import dev.essence.core.config.serializers.CommandCooldownSerializer;
import dev.essence.core.config.serializers.LocationTypeSerializer;
import dev.essence.core.config.serializers.MailMessageSerializer;
import dev.essence.core.config.serializers.MaterialTypeSerializer;
import dev.essence.api.v2.services.mail.MailMessage;
import org.bukkit.Location;
import org.bukkit.Material;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.loader.HeaderMode;
import org.spongepowered.configurate.loader.ParsingException;
import org.spongepowered.configurate.objectmapping.ObjectMapper;
import org.spongepowered.configurate.serialize.SerializationException;
import org.spongepowered.configurate.serialize.TypeSerializerCollection;
import org.spongepowered.configurate.yaml.NodeStyle;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceConfiguration {
    private static volatile ExecutorService EXECUTOR_SERVICE = Executors.newSingleThreadExecutor();
    private static final ObjectMapper.Factory MAPPER_FACTORY = ObjectMapper.factoryBuilder()
            .addProcessor(DeleteOnEmpty.class, (data, value) -> new DeleteOnEmptyProcessor())
            .addProcessor(DeleteIfIncomplete.class, (data, value) -> new DeleteIfIncompleteProcessor())
            .build();
    private static final TypeSerializerCollection SERIALIZERS = TypeSerializerCollection.defaults().childBuilder()
            .registerAnnotatedObjects(MAPPER_FACTORY)
            .register(BigDecimal.class, new BigDecimalTypeSerializer())
            .register(LazyLocation.class, new LocationTypeSerializer())
            .register(Material.class, new MaterialTypeSerializer())
            .register(CommandCooldown.class, new CommandCooldownSerializer())
            .register(MailMessage.class, new MailMessageSerializer())
            .build();

    private final AtomicInteger pendingWrites = new AtomicInteger(0);
    private final AtomicBoolean transaction = new AtomicBoolean(false);
    private Class<?> resourceClass = EssenceConfiguration.class;
    protected final File configFile;
    private final YamlConfigurationLoader loader;
    private final String templateName;
    private CommentedConfigurationNode configurationNode;
    private volatile File unparseableBackup;
    private Runnable saveHook;
    /** Guarded by {@link #loader}: a write that already holds that monitor and one that has to wait for it disagree about
     * whether this configuration's file still belongs to it. */
    private boolean deleted;

    public EssenceConfiguration(final File configFile) {
        this(configFile, null);
    }

    public EssenceConfiguration(final File configFile, final String templateName) {
        this(configFile, templateName, (String) null);
    }

    public EssenceConfiguration(final File configFile, final String templateName, final Class<?> resourceClass) {
        this(configFile, templateName, (String) null);
        this.resourceClass = resourceClass;
    }

    public EssenceConfiguration(final File configFile, final String templateName, final String header) {
        this.configFile = configFile;
        this.loader = YamlConfigurationLoader.builder()
                .defaultOptions(opts -> opts
                        .header(header)
                        .serializers(SERIALIZERS))
                .headerMode(HeaderMode.PRESET)
                .nodeStyle(NodeStyle.BLOCK)
                .indent(2)
                .file(configFile)
                .build();
        this.templateName = templateName;
    }

    public CommentedConfigurationNode getRootNode() {
        return configurationNode;
    }

    public void setRootHolder(final Class<?> holderClass, final Object holder) {
        try {
            getRootNode().set(holderClass, holder);
        } catch (SerializationException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, "Error while saving user config: " + configFile.getName(), e);
            throw new RuntimeException(e);
        }
    }

    public File getFile() {
        return configFile;
    }

    /**
     * Returns where the last {@link #load()} put the file that could not be parsed, or {@code null} when that load
     * parsed cleanly. The file is moved out of the way so the load that follows reads defaults, and this is the path
     * the admin has to fix.
     *
     * @return the copy the unparseable file was renamed to, the file itself when it could not be moved, or null
     */
    public File getUnparseableConfigBackup() {
        return this.unparseableBackup;
    }

    public void setProperty(String path, final Location location) {
        setInternal(path, LazyLocation.fromLocation(location));
    }

    public LazyLocation getLocation(final String path) {
        final CommentedConfigurationNode node = path == null ? getRootNode() : getSection(path);
        if (node == null) {
            return null;
        }

        try {
            return node.get(LazyLocation.class);
        } catch (SerializationException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            return null;
        }
    }

    public Map<String, LazyLocation> getLocationSectionMap(final String path) {
        final CommentedConfigurationNode node = getSection(path);
        final Map<String, LazyLocation> result = new HashMap<>();
        for (final Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(node).entrySet()) {
            final CommentedConfigurationNode jailNode = entry.getValue();
            try {
                result.put(entry.getKey().toLowerCase(Locale.ENGLISH), jailNode.get(LazyLocation.class));
            } catch (SerializationException e) {
                Essence.getWrappedLogger().log(Level.WARNING, "Error serializing key " + entry.getKey(), e);
            }
        }
        return result;
    }

    public void setProperty(final String path, final List<?> list) {
        setInternal(path, list);
    }

    public <T> void setExplicitList(final String path, final List<T> list, final Type type) {
        try {
            toSplitRoot(path, configurationNode).set(type, list);
        } catch (SerializationException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
        }
    }

    public <T> List<T> getList(final String path, Class<T> type) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return new ArrayList<>();
        }
        try {
            final List<T> list = node.getList(type);
            if (list == null) {
                return new ArrayList<>();
            }
            return list;
        } catch (SerializationException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            return new ArrayList<>();
        }
    }

    public boolean isList(String path) {
        final CommentedConfigurationNode node = getInternal(path);
        return node != null && node.isList();
    }

    public void setProperty(final String path, final String value) {
        setInternal(path, value);
    }

    public String getString(final String path, final String def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        return node.getString();
    }

    public void setProperty(final String path, final boolean value) {
        setInternal(path, value);
    }

    public boolean getBoolean(final String path, final boolean def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        return node.getBoolean();
    }

    public boolean isBoolean(final String path) {
        final CommentedConfigurationNode node = getInternal(path);
        return node != null && node.raw() instanceof Boolean;
    }

    public void setProperty(final String path, final long value) {
        setInternal(path, value);
    }

    public long getLong(final String path, final long def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        return node.getLong();
    }

    public void setProperty(final String path, final int value) {
        setInternal(path, value);
    }

    public int getInt(final String path, final int def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        return node.getInt();
    }

    public void setProperty(final String path, final double value) {
        setInternal(path, value);
    }

    public double getDouble(final String path, final double def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        return node.getDouble();
    }

    public void setProperty(final String path, final float value) {
        setInternal(path, value);
    }

    public float getFloat(final String path, final float def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        return node.getFloat();
    }

    public void setProperty(final String path, final BigDecimal value) {
        setInternal(path, value);
    }

    public BigDecimal getBigDecimal(final String path, final BigDecimal def) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null) {
            return def;
        }
        try {
            return node.get(BigDecimal.class);
        } catch (SerializationException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            return def;
        }
    }

    public void setRaw(final String path, final Object value) {
        setInternal(path, value);
    }

    public Object get(final String path) {
        final CommentedConfigurationNode node = getInternal(path);
        return node == null ? null : node.raw();
    }

    public CommentedConfigurationNode getSection(final String path) {
        final CommentedConfigurationNode node = toSplitRoot(path, configurationNode);
        if (node.virtual()) {
            return null;
        }
        return node;
    }

    public CommentedConfigurationNode newSection() {
        return loader.createNode();
    }

    public Set<String> getKeys() {
        return ConfigurateUtil.getKeys(configurationNode);
    }

    public Map<String, CommentedConfigurationNode> getMap() {
        return ConfigurateUtil.getMap(configurationNode);
    }

    public Map<String, String> getStringMap(String path) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node == null || !node.isMap()) {
            return Collections.emptyMap();
        }

        final Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<Object, CommentedConfigurationNode> entry : node.childrenMap().entrySet()) {
            map.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue().rawScalar()));
        }
        return map;
    }

    public void removeProperty(String path) {
        final CommentedConfigurationNode node = getInternal(path);
        if (node != null) {
            try {
                node.set(null);
            } catch (SerializationException e) {
                Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            }
        }
    }

    private void setInternal(final String path, final Object value) {
        try {
            toSplitRoot(path, configurationNode).set(value);
        } catch (SerializationException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
        }
    }

    private CommentedConfigurationNode getInternal(final String path) {
        final CommentedConfigurationNode node = toSplitRoot(path, configurationNode);
        if (node.virtual()) {
            return null;
        }
        return node;
    }

    public boolean hasProperty(final String path) {
        return !toSplitRoot(path, configurationNode).isNull();
    }

    public CommentedConfigurationNode toSplitRoot(String path, final CommentedConfigurationNode node) {
        if (path == null) {
            return node;
        }
        path = path.startsWith(".") ? path.substring(1) : path;
        return node.node(path.contains(".") ? path.split("\\.") : new Object[]{path});
    }

    public synchronized void load() {
        // The queued-write counter and the file are read under the file's own monitor, which a queued write takes
        // before it decrements that counter and rewrites the file: checking the counter outside it lets a load land
        // between a write's decrement and its write, parse the file the write is about to replace, and take the
        // deleted entry back out of it. A server reload right after a store delete restored the deleted entry that
        // way; the fixture in ModerationCommandsTest saw it as a jail cell surviving its own teardown.
        synchronized (this.loader) {
            this.loadUnderFileMonitor();
        }
    }

    private void loadUnderFileMonitor() {
        if (pendingWrites.get() != 0) {
            Essence.getWrappedLogger().log(Level.INFO, "Parsing config file {0} has been aborted due to {1} current pending write(s).", new Object[]{configFile, pendingWrites.get()});
            return;
        }

        if (configFile.getParentFile() != null && !configFile.getParentFile().exists()) {
            if (!configFile.getParentFile().mkdirs()) {
                Essence.getWrappedLogger().log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("failedToCreateConfig", configFile.toString())));
                return;
            }
        }

        if (!configFile.exists()) {
            if (legacyFileExists()) {
                convertLegacyFile();
            } else if (altFileExists()) {
                convertAltFile();
            } else if (templateName != null) {
                try (final InputStream is = resourceClass.getResourceAsStream(templateName)) {
                    Essence.getWrappedLogger().log(Level.INFO, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("creatingConfigFromTemplate", configFile.toString())));
                    Files.copy(is, configFile.toPath());
                } catch (IOException e) {
                    Essence.getWrappedLogger().log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("failedToWriteConfig", configFile.toString())), e);
                }
            }
        }

        try {
            this.unparseableBackup = null;
            configurationNode = loader.load();
        } catch (final ParsingException e) {
            final File broken = new File(configFile.getAbsolutePath() + ".broken." + System.currentTimeMillis());
            this.unparseableBackup = configFile.renameTo(broken) ? broken : configFile;
            // The node still holds the settings of the last successful load; replace it so the server really runs on
            // the defaults the admin is about to be told about instead of silently keeping the old values.
            configurationNode = loader.createNode();
            Essence.getWrappedLogger().log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(
                    tlLiteral("failedToParseConfig", configFile.toString(), this.unparseableBackup.toString())), e.getCause());
            return;
        } catch (final ConfigurateException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
        } finally {
            // Something is wrong! We need a node! I hope the backup worked!
            if (configurationNode == null) {
                configurationNode = loader.createNode();
            }
        }
    }

    public boolean legacyFileExists() {
        return false;
    }

    public void convertLegacyFile() {

    }

    public boolean altFileExists() {
        return false;
    }

    public void convertAltFile() {

    }

    /**
     * Begins a transaction.
     * <p>
     * A transaction informs Essence to pause the saving of data. This is should be used when
     * bulk operations are being done and data shouldn't be saved until after the transaction has
     * been completed.
     */
    public void startTransaction() {
        transaction.set(true);
    }

    public void stopTransaction() {
        stopTransaction(false);
    }

    public void stopTransaction(final boolean blocking) {
        transaction.set(false);
        if (blocking) {
            blockingSave();
        } else {
            save();
        }
    }

    public boolean isTransaction() {
        return transaction.get();
    }

    public void setSaveHook(Runnable saveHook) {
        this.saveHook = saveHook;
    }

    public synchronized void save() {
        if (!transaction.get()) {
            delaySave();
        }
    }

    public synchronized void blockingSave() {
        delaySave();
        flushPendingWrites();
    }

    /**
     * Waits until every write already handed to {@link #save()} has run on the write queue. A save scheduled while
     * this waits may still run after it returns.
     */
    public static void flushPendingWrites() {
        try {
            getExecutor().submit(() -> {}).get();
        } catch (final InterruptedException | ExecutionException e) {
            Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
        }
    }

    /**
     * Deletes this configuration's file and closes the configuration, so a write that {@link #save()} already
     * scheduled cannot put the file back after the delete. A closed configuration drops every later save, so the
     * caller has to drop it from whatever keeps it.
     *
     * @return true when the file is gone afterwards, whether it was deleted now or had not been written yet
     */
    public boolean deleteFile() {
        synchronized (this.loader) {
            this.deleted = true;
            final File file = this.configFile;
            if (!file.exists() || file.delete()) {
                return true;
            }
            // The file outlived the delete: keep the configuration open so the data it holds is not lost as well.
            this.deleted = false;
            return false;
        }
    }

    private void delaySave() {
        if (this.saveHook != null) {
            this.saveHook.run();
        }

        this.pendingWrites.incrementAndGet();
        try {
            getExecutor().submit(new ConfigurationSaveTask(this.loader, () -> this.configurationNode.copy(), this::isWritable, this.pendingWrites));
        } catch (RejectedExecutionException rex) {
            try {
                synchronized (this.loader) {
                    if (this.isWritable()) {
                        this.loader.save(this.configurationNode.copy());
                    }
                }
            } catch (ConfigurateException e) {
                Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            } finally {
                this.pendingWrites.decrementAndGet();
            }
        }
    }

    private boolean isWritable() {
        return !this.deleted;
    }

    public static void shutdownExecutor() {
        final ExecutorService exec = EXECUTOR_SERVICE;
        exec.shutdown();
        try {
            if (!exec.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                exec.shutdownNow();
            }
        } catch (InterruptedException ignored) {
            exec.shutdownNow();
        }
    }

    /**
     * The queue every {@link #save()} hands its write to. Package-visible so a test can hold a write back and drive
     * the delete that races it, instead of racing the thread.
     */
    static synchronized ExecutorService getExecutor() {
        if (EXECUTOR_SERVICE == null || EXECUTOR_SERVICE.isShutdown() || EXECUTOR_SERVICE.isTerminated()) {
            EXECUTOR_SERVICE = Executors.newSingleThreadExecutor();
        }
        return EXECUTOR_SERVICE;
    }
}
