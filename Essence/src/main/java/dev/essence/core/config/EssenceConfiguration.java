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
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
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
    /** How long {@link #blockingSave()} waits for the primary thread to take a snapshot before taking it itself. */
    private static final long PRIMARY_THREAD_WAIT_MS = 5000L;
    private static final long PRIMARY_THREAD_POLL_MS = 1L;
    /** The plugin whose scheduler carries a snapshot that has to be taken off the calling thread; set on enable. */
    private static volatile Plugin primaryThreadOwner;
    /** Writes queued on {@link #getExecutor()} for one file, keyed by canonical path. The counter and the monitor a
     * write takes are per instance, but the file is not: a configuration built for a file another instance already
     * owns cannot see its queued writes, which is how a user record rebuilt after a cache eviction parsed bytes the
     * evicted instance was about to replace. An entry lives only as long as it counts something, because a server
     * touches a file for every player it has ever loaded and an entry that outlived its writes would be one per file
     * for the life of the process. */
    private static final ConcurrentMap<String, FileWrites> FILE_WRITES = new ConcurrentHashMap<>();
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

    /** Serialises this configuration's marshalling - the save hook and the copy it hands the write queue. */
    private final Object marshalLock = new Object();
    private final AtomicInteger pendingWrites = new AtomicInteger(0);
    private final AtomicBoolean transaction = new AtomicBoolean(false);
    private Class<?> resourceClass = EssenceConfiguration.class;
    protected final File configFile;
    private final YamlConfigurationLoader loader;
    private final String fileKey;
    private final String templateName;
    private final String header;
    private CommentedConfigurationNode configurationNode;
    private volatile File unparseableBackup;
    private volatile ConfigProblem parseProblem;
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
        this.header = header;
        this.loader = loaderOver(configFile);
        this.templateName = templateName;
        this.fileKey = canonicalPathOf(configFile);
    }

    /**
     * Builds a loader over one file with the options and shape every configuration of this plugin is read with, so a
     * candidate parse sees the same bytes the running loader would.
     *
     * @param file the file to read and write
     * @return the loader for that file
     */
    private YamlConfigurationLoader loaderOver(final File file) {
        return YamlConfigurationLoader.builder()
                .defaultOptions(opts -> opts
                        .header(this.header)
                        .serializers(SERIALIZERS))
                .headerMode(HeaderMode.PRESET)
                .nodeStyle(NodeStyle.BLOCK)
                .indent(2)
                .file(file)
                .build();
    }

    /**
     * Returns the path that identifies this configuration's file in {@link #FILE_WRITES}, so two instances built over
     * one file share an entry whatever route the caller took to the file.
     *
     * @param file the file the configuration reads and writes
     * @return the file's canonical path, or its absolute path when the canonical one cannot be resolved
     */
    private static String canonicalPathOf(final File file) {
        try {
            return file.getCanonicalPath();
        } catch (IOException e) {
            return file.getAbsolutePath();
        }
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
     * Returns a {@code <file>.broken.<epoch>} copy an older Essence version left beside this file when it could not be
     * parsed, or {@code null} when there is none.
     * <p>
     * This version never moves an unparseable file: a file that does not parse stays exactly where the operator put
     * it, and {@link #getParseProblem()} says why it was not read. The method survives its old purpose only so the
     * copy an older version already made can still be reported, and that copy is the one file that is gone from the
     * path the operator is editing.
     *
     * @return the legacy copy beside this file, or null when this version is the only one that has run here
     */
    public File getUnparseableConfigBackup() {
        return this.unparseableBackup;
    }

    /**
     * Returns why the last {@link #load()} could not read this file, or {@code null} when it read it.
     *
     * @return the failure the last load hit, naming the file and the line, column and expectation the parser gave
     */
    public ConfigProblem getParseProblem() {
        return this.parseProblem;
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
        this.underQueuedWrites(() -> {
            this.loadUnderFileMonitor();
            return Boolean.TRUE;
        });
    }

    /**
     * Parses this configuration's file into a node the caller may validate, without touching the node the plugin is
     * running on.
     *
     * <p>This is what a reload reads: a file that does not parse is refused here and the running configuration keeps
     * the node of its last good load, so a reload of a broken edit cannot leave the server half on values nobody
     * wrote. {@link #load()} stays the startup path, which sets an unparseable file aside instead.</p>
     *
     * @return the parsed candidate, never null
     * @throws ConfigCandidateException when the file is missing or does not parse, naming the file, line and
     *                                  expectation
     */
    public synchronized CommentedConfigurationNode readCandidate() throws ConfigCandidateException {
        final CandidateParse attempt = this.underQueuedWrites(this::parseCandidate);
        if (attempt.problem != null) {
            throw new ConfigCandidateException(attempt.problem);
        }
        return attempt.node;
    }

    /**
     * Parses this configuration's file into a candidate, reading a file that does not exist as an empty one.
     *
     * <p>{@link #load()} reads a missing file that way: a store the plugin has never written is empty rather than
     * broken. A reload of such a store must say the same thing, or every server that never used a feature would be
     * told its file could not be reloaded.</p>
     *
     * @return the parsed candidate, or an empty node when the file has never been written
     * @throws ConfigCandidateException when the file exists and does not parse, naming file, line and expectation
     */
    public synchronized CommentedConfigurationNode readCandidateOrEmpty() throws ConfigCandidateException {
        if (!this.configFile.isFile()) {
            return this.loader.createNode();
        }
        return this.readCandidate();
    }

    /**
     * Merges a candidate this configuration already parsed into the node the plugin is running on, without replacing
     * that node or this configuration.
     *
     * <p>This is the opposite of {@link #swap(CommentedConfigurationNode)}: the file whose reload is a merge rather than
     * a snapshot keeps the same node object, so anything holding it — and the getters that read it on every call —
     * observes the merged values. A key the candidate no longer has is removed from the running node, so a value the
     * operator deleted does not survive the merge.</p>
     *
     * @param candidate the node {@link #readCandidate()} returned
     */
    public void merge(final CommentedConfigurationNode candidate) {
        // The marshal lock as well as the file's monitor: a write's snapshot copies the running node holding that lock
        // and nothing else, so a merge that wrote into the node without it left the copy iterating children this was
        // removing. Two threads met inside configurationNode.copy() that way and the copy lost its write with a
        // ConcurrentModificationException. The order is writeNow's - the file's monitor, then the marshal lock - so a
        // queued write and a reload can never take each other's monitors the wrong way round.
        synchronized (this.loader) {
            synchronized (this.marshalLock) {
                if (this.configurationNode == null) {
                    this.configurationNode = candidate.copy();
                } else {
                    final Map<Object, ? extends CommentedConfigurationNode> incoming = candidate.childrenMap();
                    for (final Object key : new ArrayList<>(this.configurationNode.childrenMap().keySet())) {
                        if (!incoming.containsKey(key)) {
                            try {
                                this.configurationNode.node(key).set(null);
                            } catch (final SerializationException impossible) {
                                throw new IllegalStateException("could not remove " + key + " from " + this.configFile, impossible);
                            }
                        }
                    }
                    for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : incoming.entrySet()) {
                        copyInto(entry.getValue(), this.configurationNode.node(entry.getKey()));
                    }
                }
                this.unparseableBackup = null;
                this.parseProblem = null;
            }
        }
    }

    /** Copies one node's value into another, recursively for a section, so the candidate's nodes stay its own. */
    private static void copyInto(final CommentedConfigurationNode from, final CommentedConfigurationNode to) {
        final Map<Object, ? extends CommentedConfigurationNode> children = from.childrenMap();
        try {
            if (from.comment() != null) {
                to.comment(from.comment());
            }
            if (children.isEmpty()) {
                to.set(from.raw());
                return;
            }
            for (final Object key : new ArrayList<>(to.childrenMap().keySet())) {
                if (!children.containsKey(key)) {
                    to.node(key).set(null);
                }
            }
            for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : children.entrySet()) {
                copyInto(entry.getValue(), to.node(entry.getKey()));
            }
        } catch (final SerializationException impossible) {
            throw new IllegalStateException("could not merge a configuration value into the running node", impossible);
        }
    }

    /**
     * Makes a candidate this configuration already parsed and validated the node the plugin runs on. Callers do this
     * on the server thread so no reader sees a node that has not been through validation.
     *
     * @param candidate the node {@link #readCandidate()} returned
     */
    public void swap(final CommentedConfigurationNode candidate) {
        // The same two monitors as merge, in writeNow's order: a snapshot copying the node this replaces must not read
        // it while the field changes under it.
        synchronized (this.loader) {
            synchronized (this.marshalLock) {
                this.configurationNode = candidate;
                this.unparseableBackup = null;
            }
        }
    }

    private CandidateParse parseCandidate() {
        if (!this.configFile.isFile()) {
            return CandidateParse.failed(ConfigProblem.missing(this.configFile));
        }
        try {
            return CandidateParse.parsed(this.loaderOver(this.configFile).load());
        } catch (final ParsingException e) {
            return CandidateParse.failed(ConfigProblem.parseFailure(this.configFile, e));
        } catch (final ConfigurateException e) {
            return CandidateParse.failed(ConfigProblem.of(this.configFile, null, "a readable YAML document", e.getMessage()));
        }
    }

    /**
     * Runs one read against the same file under the monitor protocol {@link #load()} documents, so a candidate parse
     * waits for a queued write exactly as a load does and no write can register between the wait and the read.
     *
     * @param body the read to run while no write to this file is queued or in flight
     * @param <T> what the read returns
     * @return what the read returned
     */
    private <T> T underQueuedWrites(final MonitoredRead<T> body) {
        while (true) {
            final FileWrites writes = this.writesFor();
            synchronized (writes) {
                // An entry that counts nothing is dropped, so between writesFor() and this monitor the write this
                // load would have waited for can have finished and taken the entry with it. The count on that entry
                // then belongs to no write of this file, and waiting on it would let the load parse past a write that
                // registered on the entry that replaced it.
                if (FILE_WRITES.get(this.fileKey) != writes) {
                    continue;
                }
                // A write another instance queued for this file is not visible in this instance's counter, so without
                // this wait the parse below reads the bytes that write is about to replace. Holding the file's entry
                // across the parse also keeps a new write from starting under it. This instance's own writes are left
                // to loadUnderFileMonitor, which aborts and keeps the node the write came from instead of waiting for
                // it.
                if (this.pendingWrites.get() == 0) {
                    writes.awaitSettled();
                    // The write this load waited for may have been the last one counted, in which case it dropped the
                    // entry on its way out and a later write has registered on its replacement, which this load has
                    // never seen.
                    if (FILE_WRITES.get(this.fileKey) != writes) {
                        continue;
                    }
                }
                final T result;
                synchronized (this.loader) {
                    result = body.read();
                }
                // The parse is over and no write can register on this entry until the monitor is released, so an
                // entry that still counts nothing is done with: a load for a file with no queued write creates one
                // and nothing else would ever remove it.
                if (writes.countsNothing()) {
                    FILE_WRITES.remove(this.fileKey, writes);
                }
                return result;
            }
        }
    }

    /** One read that has to run while no write to the file is queued or in flight. */
    private interface MonitoredRead<T> {
        T read();
    }

    /** What a candidate parse found: a node, or the reason the file was refused. */
    private static final class CandidateParse {
        private final CommentedConfigurationNode node;
        private final ConfigProblem problem;

        private CandidateParse(final CommentedConfigurationNode node, final ConfigProblem problem) {
            this.node = node;
            this.problem = problem;
        }

        private static CandidateParse parsed(final CommentedConfigurationNode node) {
            return new CandidateParse(node, null);
        }

        private static CandidateParse failed(final ConfigProblem problem) {
            return new CandidateParse(null, problem);
        }
    }

    /**
     * Returns this configuration's entry in {@link #FILE_WRITES}, creating it if this file has no write queued yet.
     *
     * @return the shared write record for this configuration's file
     */
    private FileWrites writesFor() {
        return FILE_WRITES.computeIfAbsent(this.fileKey, FileWrites::new);
    }

    /**
     * Counts a write about to be submitted against this file's entry, replacing an entry that was dropped between the
     * lookup and the count so the load this write has to hold back is waiting on the entry the write registered on.
     *
     * @return the shared write record this write was counted on, to be ended when the write has run
     */
    private FileWrites registerWrite() {
        while (true) {
            final FileWrites writes = this.writesFor();
            synchronized (writes) {
                if (FILE_WRITES.get(this.fileKey) != writes) {
                    continue;
                }
                writes.begin();
                return writes;
            }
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
            this.parseProblem = null;
            configurationNode = loader.load();
        } catch (final ParsingException e) {
            // The file stays exactly where the operator put it. Moving it aside is half of the damage rather than the
            // safety net: their file disappears from the path they are editing, so their next save writes a fresh
            // file that looks correct and is empty.
            this.parseProblem = ConfigProblem.parseFailure(configFile, e);
            if (configurationNode == null) {
                // The first read of this file, so there is nothing to keep: the store runs on the defaults it is
                // about to be told about. Every later read keeps the node of the last good load instead, so a reload
                // of a file that was broken since cannot put a running store on values nobody wrote - a typo in
                // kits.yml must not empty the kits in memory while the operator is still editing the file.
                configurationNode = loader.createNode();
            }
            Essence.getWrappedLogger().log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(
                    tlLiteral("failedToParseConfigInPlace", configFile.toString(), this.parseProblem.describe())),
                    e.getCause());
            // This version makes no copy, and only a file that failed is worth looking beside: scanning every folder
            // on every load would cost one listing per player record.
            this.unparseableBackup = legacyBackupBeside(configFile);
            if (this.unparseableBackup != null) {
                Essence.getWrappedLogger().log(Level.WARNING, AdventureUtil.getAdventureFacet().miniToLegacy(
                        tlLiteral("legacyConfigBackupFound", configFile.toString(), this.unparseableBackup.getName())));
            }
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

    /**
     * Finds a {@code <file>.broken.<epoch>} copy an older version left beside this file, to report it without deleting
     * it. This version makes no new copies.
     *
     * @param file the file that was just loaded
     * @return the copy an older version made, or null when there is none
     */
    private static File legacyBackupBeside(final File file) {
        final File folder = file.getParentFile();
        if (folder == null) {
            return null;
        }
        final File[] siblings = folder.listFiles();
        if (siblings == null) {
            return null;
        }
        final String prefix = file.getName() + ".broken.";
        File newest = null;
        for (final File sibling : siblings) {
            if (sibling.isFile() && sibling.getName().startsWith(prefix)
                    && (newest == null || sibling.getName().compareTo(newest.getName()) > 0)) {
                newest = sibling;
            }
        }
        return newest;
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
            takeSnapshotOnPrimaryThread(false);
        }
    }

    public synchronized void blockingSave() {
        takeSnapshotOnPrimaryThread(true);
        flushPendingWrites();
    }

    /**
     * Writes this configuration's current node to its file on the calling thread and reports a write the disk refused.
     *
     * <p>{@link #save()} answers whether the calling thread was the primary one, not whether the bytes landed: the
     * write is handed to the queue, and a queue that fails only logs. A store that publishes a value once the file
     * holds it - a jail cell that {@code /jails} must not list before a restart would find it - needs the answer.
     * The write runs under the file's own monitor, which is the one a queued write and a load also take, so it cannot
     * interleave with either.</p>
     *
     * <p>The save hook runs first, as it does for a queued write: for a user file the hook is what turns the holder into
     * the node, so a write that skipped it would put the file back to its load-time contents and lose every field
     * changed since - the opposite of what a store asks for when it refuses to serve a value before the write.</p>
     *
     * <p>The hook runs <em>inside</em> the file's monitor rather than before it. Run outside, two writes to one file
     * marshalled into the same node at once - {@code /essence homes delete} walks every user on the async pool while a
     * join flow rewrites that player's file - and the two met inside {@link CommentedConfigurationNode#copy()}, which
     * threw a {@code ConcurrentModificationException} at whichever write arrived second. Holding the monitor across the
     * marshalling and the write makes one call one critical section. It does not merge two writes taken from different
     * snapshots, so a field another writer changed in between can still be overwritten.</p>
     *
     * @throws ConfigurateException when the file could not be written, so the caller can refuse the edit
     */
    public void writeNow() throws ConfigurateException {
        synchronized (this.loader) {
            synchronized (this.marshalLock) {
                if (this.saveHook != null) {
                    this.saveHook.run();
                }
                if (!this.isWritable()) {
                    throw new ConfigurateException("the configuration of " + this.configFile.getName() + " is closed");
                }
                this.loader.save(this.configurationNode.copy());
            }
        }
    }

    /**
     * Writes now and answers the refusal instead of throwing it, for a caller compiled outside this module.
     *
     * <p>The addon jars are built against this module's classes alone and Configurate is shaded into the jar rather
     * than exported, so an addon cannot name the checked type {@link #writeNow()} declares and cannot call it. This
     * overload keeps the answer for them, so a store in an addon that serves a value only once the file holds it still
     * learns whether the disk refused.</p>
     *
     * @param subject what the write is for, named in the log line when the disk refuses it
     * @return true when the file was written, false when it was refused
     */
    public boolean writeNow(final String subject) {
        try {
            this.writeNow();
            return true;
        } catch (final ConfigurateException ex) {
            Essence.getWrappedLogger().log(Level.WARNING,
                    subject + " could not be written to " + this.configFile.getName() + ": " + ex.getMessage(), ex);
            return false;
        }
    }

    /**
     * Runs the save hook and copies the node, on one thread at a time for this configuration.
     *
     * <p>The hook writes the node and the copy walks it, so two marshals of one configuration at once - a queued save
     * taken off the primary thread by {@link #takeSnapshotOnPrimaryThread}'s fallbacks meeting a write-through - threw
     * {@code ConcurrentModificationException} inside {@code configurationNode.copy()} and lost whichever write arrived
     * second. The lock is not the file's monitor: a queued snapshot waits only while another marshal runs, never while
     * a write to disk does, so {@code save()} on the primary thread cannot stall a tick behind a file write.</p>
     *
     * @return the snapshot the caller writes
     */
    private CommentedConfigurationNode marshalled() {
        synchronized (this.marshalLock) {
            if (this.saveHook != null) {
                this.saveHook.run();
            }
            return this.configurationNode.copy();
        }
    }

    /**
     * Serialises the holder into a snapshot on the server's primary thread, then leaves the write to
     * {@link #delaySave()} on the write queue.
     * <p>
     * The snapshot has to be taken where the data is mutated. A holder's {@code Map} fields are Configurate
     * {@code LinkedHashMap}s, and the serialisation walks them, so taking it on the calling thread made a save that
     * came from the async pool (a player join's {@code delayedJoin}, a quit's {@code dispose}) iterate a holder the
     * primary thread was mutating at the same time: a {@code ConcurrentModificationException} inside the write path,
     * which loses the save. The bytes still leave the primary thread - {@link ConfigurationSaveTask} writes an
     * already-taken snapshot - so a save never stalls the server on disk I/O.
     *
     * @param wait whether the caller needs the snapshot taken before this returns
     */
    private void takeSnapshotOnPrimaryThread(final boolean wait) {
        if (isPrimaryThread()) {
            delaySave();
            return;
        }
        final Plugin owner = primaryThreadOwner;
        if (owner == null || !owner.isEnabled()) {
            // Nothing to hop to - a configuration used outside a running server, or one being disabled. Take the
            // snapshot here rather than dropping the save.
            delaySave();
            return;
        }
        try {
            if (!wait) {
                Bukkit.getScheduler().runTask(owner, this::delaySave);
                return;
            }
            final CompletableFuture<Object> taken = new CompletableFuture<>();
            final BukkitTask task = Bukkit.getScheduler().runTask(owner, () -> {
                try {
                    delaySave();
                } finally {
                    taken.complete(new Object());
                }
            });
            final long deadline = System.currentTimeMillis() + PRIMARY_THREAD_WAIT_MS;
            while (!taken.isDone() && !task.isCancelled() && System.currentTimeMillis() < deadline) {
                Thread.sleep(PRIMARY_THREAD_POLL_MS);
            }
            if (taken.isDone()) {
                return;
            }
            Essence.getWrappedLogger().log(Level.WARNING, "taking the snapshot of " + this.configFile.getName()
                    + " on the calling thread: the primary thread did not run it in time");
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (final RuntimeException noScheduler) {
            // The scheduler refused the task (a disabled plugin, or a test server that does not tick): fall through
            // and take the snapshot here.
        }
        delaySave();
    }

    private static boolean isPrimaryThread() {
        try {
            return Bukkit.isPrimaryThread();
        } catch (final RuntimeException noServer) {
            return true;
        }
    }

    /**
     * Installs the plugin whose scheduler runs a snapshot that {@link #save()} was asked to take from another thread.
     *
     * @param plugin the running plugin, or {@code null} to take every snapshot on the calling thread
     */
    public static void setPrimaryThreadOwner(final Plugin plugin) {
        primaryThreadOwner = plugin;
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
        // The snapshot is taken here, on the primary thread, so the write queue only ever serialises a node this thread
        // had already stopped writing to.
        final CommentedConfigurationNode snapshot = this.marshalled();

        final FileWrites writes = this.registerWrite();
        this.pendingWrites.incrementAndGet();
        try {
            getExecutor().submit(new ConfigurationSaveTask(this.loader, () -> snapshot, this::isWritable, this.pendingWrites, writes::end));
        } catch (RejectedExecutionException rex) {
            try {
                synchronized (this.loader) {
                    if (this.isWritable()) {
                        this.loader.save(snapshot);
                    }
                }
            } catch (ConfigurateException e) {
                Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            } finally {
                this.pendingWrites.decrementAndGet();
                writes.end();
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
        // Once the queue is gone a write still counted for a file can never land, so a load waiting for it would wait
        // for ever. Releasing every entry is what keeps a reload on the shutdown path from hanging; the next save
        // creates a fresh entry next to the fresh executor getExecutor() builds.
        for (final FileWrites writes : FILE_WRITES.values()) {
            writes.abandon();
        }
        FILE_WRITES.clear();
    }

    /**
     * The writes queued for one file, by every {@link EssenceConfiguration} built over it. A load holds the entry
     * across its parse, so an entry is also the file's monitor: no write can register while a load is reading, and no
     * load can read while a counted write is still to run. The entry drops out of {@link #FILE_WRITES} as soon as it
     * counts nothing, under the same monitor that guards the count.
     */
    private static final class FileWrites {
        /** How long one wait slice is, so a waiter rechecks the abandoned flag instead of sleeping through a release. */
        private static final long WAIT_SLICE_MILLIS = 1000L;
        private final String key;
        private int queued;
        private boolean abandoned;

        FileWrites(final String key) {
            this.key = key;
        }

        /** Counts a write that is about to be submitted, so a load that starts now waits for it. */
        synchronized void begin() {
            if (!this.abandoned) {
                this.queued++;
            }
        }

        /** Counts a write that has run, or was dropped by the queue, so a waiting load may stop waiting. */
        synchronized void end() {
            if (this.abandoned || this.queued == 0) {
                return;
            }
            this.queued--;
            if (this.queued == 0) {
                // Dropped here, inside the monitor that guards the count, so no thread can see this file as uncounted
                // and as having an entry at the same time. Removing it after the notify would let a load parse on the
                // strength of a zero count while a write registered on the entry that replaced this one.
                FILE_WRITES.remove(this.key, this);
                notifyAll();
            }
        }

        /** Whether this entry is still in the map with no write counted against it, which is when it is done. */
        synchronized boolean countsNothing() {
            return this.queued == 0;
        }

        /** Releases every waiter and stops counting, because the queue that would have run the writes is gone. */
        synchronized void abandon() {
            this.abandoned = true;
            this.queued = 0;
            notifyAll();
        }

        /**
         * Waits until every write counted for this file has run. Waits in slices and keeps the interrupt for the caller
         * rather than abandoning the parse with an interrupt flag it did not ask to see.
         */
        synchronized void awaitSettled() {
            boolean interrupted = false;
            while (this.queued > 0 && !this.abandoned) {
                try {
                    this.wait(WAIT_SLICE_MILLIS);
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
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
