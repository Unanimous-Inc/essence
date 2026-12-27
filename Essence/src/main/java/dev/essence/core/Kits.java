package dev.essence.core;

import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigNodes;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

import static dev.essence.core.I18n.capitalCase;
import static dev.essence.core.I18n.tlLiteral;

public class Kits implements IConf {
    private final IEssence ess;
    private final EssenceConfiguration rootConfig;
    /** The kits being served, built whole and published with one assignment. */
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    /**
     * The configuration this store is serving right now, which is what a config browser shows rather than the bytes on
     * disk.
     *
     * @return the live configuration
     */
    public EssenceConfiguration getConfig() {
        return this.rootConfig;
    }

    public Kits(final IEssence essence) {
        this.ess = essence;
        this.rootConfig = new EssenceConfiguration(new File(essence.getDataFolder(), "kits.yml"), "/kits.yml");

        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        rootConfig.load();
        parseKits();
    }

    /**
     * Parses and validates {@code kits.yml} and every file in the {@code kits} folder into a candidate, leaving the
     * kits the plugin is serving untouched.
     *
     * <p>A kit is validated with the rules {@link Kit} applies when it hands the kit out: a delay has to be a number
     * and the item list has to be lines of text. A kit that breaks either is refused here, by file and key, instead of
     * failing at the claim with {@code kitError2}.</p>
     *
     * @return the candidate
     * @throws ConfigCandidateException when a file does not parse or a kit cannot be read as written
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode rootCandidate = this.rootConfig.readCandidateOrEmpty();
        final Map<String, EssenceConfiguration> sources = new HashMap<>();
        final Map<String, Map<String, Object>> kits = new LinkedHashMap<>();
        final List<ConfigProblem> problems = new ArrayList<>();
        this.collect(rootCandidate, this.rootConfig, sources, kits, problems);

        final File kitsFolder = new File(this.ess.getDataFolder(), "kits");
        final Map<String, EssenceConfiguration> live = this.liveConfigurations();
        final File[] files = kitsFolder.isDirectory() ? kitsFolder.listFiles() : null;
        if (files != null) {
            for (final File file : files) {
                if (!file.getName().endsWith(".yml")) {
                    continue;
                }
                final EssenceConfiguration known = live.get(file.getName());
                final EssenceConfiguration source = known == null ? new EssenceConfiguration(file) : known;
                try {
                    this.collect(source.readCandidate(), source, sources, kits, problems);
                } catch (final ConfigCandidateException refused) {
                    problems.addAll(refused.problems());
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new ConfigCandidateException(problems);
        }
        return new Candidate(rootCandidate, sources, kits);
    }

    /**
     * The checks {@link #readCandidate()} applies to {@code kits.yml}, run over a tree without changing anything: a kit
     * has to be a section, its delay a number and its item list lines of text.
     *
     * <p>This is what lets an editor refuse a kit entry before the file is written. The rules are the ones
     * {@link Kit} applies when it hands the kit out, so a refused edit is refused for the reason the claim itself
     * would have given, and an entry nobody will read differently - a command with a slash, a coordinate, a colour
     * code - is accepted here because the reader accepts it.</p>
     *
     * @param candidate the tree a write would produce
     * @return the problems, empty when this store would read the whole tree
     */
    public List<ConfigProblem> problemsIn(final CommentedConfigurationNode candidate) {
        final List<ConfigProblem> problems = new ArrayList<>();
        this.collect(candidate, this.rootConfig, new HashMap<String, EssenceConfiguration>(),
                new LinkedHashMap<String, Map<String, Object>>(), problems);
        return problems;
    }

    /**
     * Makes a candidate this store already validated the kits the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many entries {@code kits.yml} changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.rootConfig.getRootNode(), candidate.root);
        this.rootConfig.swap(candidate.root);
        this.snapshot = new Snapshot(candidate.sources, candidate.kits);
        return counts;
    }

    private void collect(final CommentedConfigurationNode root, final EssenceConfiguration source,
                         final Map<String, EssenceConfiguration> sources,
                         final Map<String, Map<String, Object>> kits, final List<ConfigProblem> problems) {
        final CommentedConfigurationNode section = root.node("kits");
        if (section.virtual() || !section.isMap()) {
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : section.childrenMap().entrySet()) {
            final String name = normaliseKitKey(String.valueOf(entry.getKey()));
            final CommentedConfigurationNode kit = entry.getValue();
            final String path = "kits." + entry.getKey();
            if (!kit.isMap()) {
                problems.add(ConfigProblem.of(source.getFile(), path, "a section of kit settings",
                        ConfigNodes.describe(kit)));
                continue;
            }
            final Map<String, Object> values = ConfigurateUtil.getRawMap(kit);
            validateKit(source.getFile(), path, values, problems);
            kits.put(name, values);
            sources.put(name, source);
        }
    }

    private static void validateKit(final File file, final String path, final Map<String, Object> values,
                                    final List<ConfigProblem> problems) {
        if (values.containsKey("delay") && !(values.get("delay") instanceof Number)) {
            problems.add(ConfigProblem.of(file, path + ".delay", "a number of seconds",
                    String.valueOf(values.get("delay"))));
        }
        final Object items = values.get("items");
        if (items == null) {
            return;
        }
        if (!(items instanceof List)) {
            problems.add(ConfigProblem.of(file, path + ".items", "a list of item lines", String.valueOf(items)));
            return;
        }
        for (final Object item : (List<?>) items) {
            if (!(item instanceof String)) {
                problems.add(ConfigProblem.of(file, path + ".items", "item lines of text", String.valueOf(item)));
                return;
            }
        }
    }

    /**
     * The configuration instances the running kits were loaded through, by file name, so a candidate parse of a kits
     * file waits for the same queued write the {@code /createkit} that wrote it registered on.
     *
     * @return the live instances by file name
     */
    private Map<String, EssenceConfiguration> liveConfigurations() {
        final Map<String, EssenceConfiguration> live = new HashMap<>();
        for (final EssenceConfiguration source : this.snapshot.sources.values()) {
            live.put(source.getFile().getName(), source);
        }
        return live;
    }

    /** A parsed, validated set of kits waiting for the tick that swaps it in. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Map<String, EssenceConfiguration> sources;
        private final Map<String, Map<String, Object>> kits;

        private Candidate(final CommentedConfigurationNode root, final Map<String, EssenceConfiguration> sources,
                          final Map<String, Map<String, Object>> kits) {
            this.root = root;
            this.sources = Collections.unmodifiableMap(sources);
            this.kits = Collections.unmodifiableMap(kits);
        }
    }

    /** One immutable set of kits, built whole and published with a single assignment. */
    private static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(Collections.<String, EssenceConfiguration>emptyMap(),
                Collections.<String, Map<String, Object>>emptyMap());
        private final Map<String, EssenceConfiguration> sources;
        private final Map<String, Map<String, Object>> kits;

        private Snapshot(final Map<String, EssenceConfiguration> sources,
                         final Map<String, Map<String, Object>> kits) {
            this.sources = sources;
            this.kits = kits;
        }
    }

    public File getFile() {
        return rootConfig.getFile();
    }

    private static void parseKit(final String kitName, final CommentedConfigurationNode kitSection,
                                 final EssenceConfiguration parentConfig,
                                 final Map<String, EssenceConfiguration> sources,
                                 final Map<String, Map<String, Object>> kits) {
        if (kitSection.isMap()) {
            final String effectiveKitName = normaliseKitKey(kitName);
            sources.put(effectiveKitName, parentConfig);
            kits.put(effectiveKitName, ConfigurateUtil.getRawMap(kitSection));
        }
    }

    private void parseKits() {
        final Map<String, EssenceConfiguration> sources = new HashMap<>();
        final Map<String, Map<String, Object>> kits = new LinkedHashMap<>();

        // Kits from kits.yml file
        final CommentedConfigurationNode fileKits = this.rootConfig.getSection("kits");
        if (fileKits != null) {
            for (final Map.Entry<String, CommentedConfigurationNode> kitEntry : ConfigurateUtil.getMap(fileKits).entrySet()) {
                parseKit(kitEntry.getKey(), kitEntry.getValue(), this.rootConfig, sources, kits);
            }
        }

        // Kits from kits subdirectory
        final File kitsFolder = new File(this.ess.getDataFolder(), "kits");
        if (kitsFolder.isDirectory()) {
            final File[] kitsFiles = kitsFolder.listFiles();
            // A folder the process cannot list answers null rather than an empty array, and that must cost the kits
            // in kits.yml nothing, exactly as an unreadable warps folder does not abort the warps reload.
            if (kitsFiles != null) {
                for (final File kitFile : kitsFiles) {
                    if (kitFile.getName().endsWith(".yml")) {
                        this.parseKitFile(kitFile, sources, kits);
                    }
                }
            }
        }
        this.snapshot = new Snapshot(Collections.unmodifiableMap(sources), Collections.unmodifiableMap(kits));
    }

    /**
     * Adds the kits one file in the {@code kits} folder declares, skipping a file this store cannot read.
     *
     * <p>Shaped like {@link Warps#reloadConfig()}'s per-file load: a file that fails is named on the console once and
     * the rest of the folder still loads. {@link EssenceConfiguration#load()} already refuses a file that does not
     * parse without throwing, so this guards the rest of the read - whatever a future change to it can raise - and
     * keeps one unusable file from costing the kits beside it.</p>
     *
     * @param kitFile the {@code .yml} file to read
     * @param sources where the kits were declared, filled in for the names in this file
     * @param kits    the kit values, filled in from this file
     */
    private void parseKitFile(final File kitFile, final Map<String, EssenceConfiguration> sources,
                              final Map<String, Map<String, Object>> kits) {
        try {
            final EssenceConfiguration kitConfig = new EssenceConfiguration(kitFile);
            kitConfig.load();
            final CommentedConfigurationNode subFolderKits = kitConfig.getSection("kits");
            if (subFolderKits != null) {
                final Map<String, CommentedConfigurationNode> declared = ConfigurateUtil.getMap(subFolderKits);
                for (final Map.Entry<String, CommentedConfigurationNode> kitEntry : declared.entrySet()) {
                    parseKit(kitEntry.getKey(), kitEntry.getValue(), kitConfig, sources, kits);
                }
            }
        } catch (final RuntimeException ex) {
            Essence.getWrappedLogger().log(Level.SEVERE, AdventureUtil.getAdventureFacet().miniToLegacy(
                    tlLiteral("loadKitError", kitFile.getName())), ex);
        }
    }

    /**
     * Should be used for EssenceUpgrade conversions <b>only</b>.
     */
    public EssenceConfiguration getRootConfig() {
        return rootConfig;
    }

    public Set<String> getKitKeys() {
        return this.snapshot.kits.keySet();
    }

    public Map<String, Object> getKit(final String name) {
        if (name != null) {
            return this.snapshot.kits.get(normaliseKitKey(name));
        }
        return null;
    }

    /**
     * The key a kit is stored under.
     *
     * <p>{@link #addKit} writes a name with its separators replaced by underscores, and the store keys kits the same
     * way, so a hand-written {@code starter.pvp:} in {@code kits.yml} is listed and claimed as {@code starter_pvp}.
     * Keying a file's spelling verbatim made that kit visible in {@code /kit}'s list and impossible to claim:
     * {@code /kit starter.pvp} was looked up as {@code starter_pvp} and found nothing.</p>
     *
     * @param name the name as it is spelled on the command line or in the file
     * @return the name the store holds it under
     */
    private static String normaliseKitKey(final String name) {
        return name.toLowerCase(Locale.ENGLISH).replace('.', '_').replace('/', '_');
    }

    // Tries to find an existing kit name that matches the given name, ignoring case. Returns null if no match.
    public String matchKit(final String name) {
        if (name != null) {
            for (final String kitName : this.snapshot.kits.keySet()) {
                if (kitName.equalsIgnoreCase(name)) {
                    return kitName;
                }
            }
        }
        return null;
    }

    /**
     * Writes a kit and then serves it.
     *
     * <p>The file is written on the calling thread before the store is rebuilt from it, which is the order
     * {@link #removeKitIfPresent} keeps and this method did not: the store was rebuilt from the config that had not
     * reached the disk and the write was queued behind a seam that only logs a refusal, so `/createkit` reported a
     * kit that {@code kits.yml} never held and the next start lost it. A refused write puts the section back and
     * throws, so the caller can say the kit was not created.</p>
     *
     * @throws IllegalStateException if {@code kits.yml} refused the write
     */
    public void addKit(String name, final List<String> lines, final long delay) {
        name = name.replace('.', '_').replace('/', '_').toLowerCase(Locale.ENGLISH);
        final CommentedConfigurationNode kits = this.rootConfig.getSection("kits");
        final CommentedConfigurationNode stored = kits == null ? null : kits.copy();
        this.rootConfig.setProperty("kits." + name + ".delay", delay);
        this.rootConfig.setProperty("kits." + name + ".items", lines);
        try {
            this.rootConfig.writeNow();
        } catch (final ConfigurateException refused) {
            if (kits != null && stored != null) {
                kits.from(stored);
            }
            throw new IllegalStateException("kits.yml refused the write of kit " + name + ": " + refused.getMessage(), refused);
        }
        parseKits();
    }

    /**
     * The delay in seconds a kit was stored with.
     *
     * @param name the kit name
     * @return the delay, or 0 when the kit or its delay is missing
     */
    public long kitDelay(final String name) {
        final Map<String, Object> kit = getKit(name);
        if (kit == null) {
            return 0L;
        }
        final Object raw = kit.get("delay");
        return raw instanceof Number ? ((Number) raw).longValue() : 0L;
    }

    /**
     * The item lines a kit was stored with.
     *
     * @param name the kit name
     * @return the lines, empty when the kit or its items are missing
     */
    public List<String> kitItems(final String name) {
        final List<String> items = new ArrayList<>();
        final Map<String, Object> kit = getKit(name);
        if (kit == null) {
            return items;
        }
        final Object raw = kit.get("items");
        if (raw instanceof List) {
            for (final Object entry : (List<?>) raw) {
                items.add(entry instanceof String ? (String) entry : String.valueOf(entry));
            }
        }
        return items;
    }

    /**
     * Changes the delay in seconds of an existing kit.
     *
     * @param name  the kit name
     * @param delay the new delay
     * @return true when the kit exists
     * @throws IllegalStateException when kits.yml refused the write
     */
    public boolean setKitDelay(final String name, final long delay) {
        final String kitName = this.matchKit(name);
        if (kitName == null) {
            return false;
        }
        this.writeExistingKit(kitName, this.kitItems(kitName), delay);
        return true;
    }

    /**
     * Appends one item line to an existing kit.
     *
     * @param name the kit name
     * @param line the item line
     * @return true when the kit exists
     * @throws IllegalStateException when kits.yml refused the write
     */
    public boolean addKitLine(final String name, final String line) {
        final String kitName = this.matchKit(name);
        if (kitName == null) {
            return false;
        }
        final List<String> items = new ArrayList<>(this.kitItems(kitName));
        items.add(line);
        this.writeExistingKit(kitName, items, this.kitDelay(kitName));
        return true;
    }

    /**
     * Replaces one item line of an existing kit.
     *
     * @param name  the kit name
     * @param index the zero-based item index
     * @param line  the new item line
     * @return true when the kit and index exist
     * @throws IllegalStateException when kits.yml refused the write
     */
    public boolean setKitLine(final String name, final int index, final String line) {
        final String kitName = this.matchKit(name);
        if (kitName == null) {
            return false;
        }
        final List<String> items = new ArrayList<>(this.kitItems(kitName));
        if (index < 0 || index >= items.size()) {
            return false;
        }
        items.set(index, line);
        this.writeExistingKit(kitName, items, this.kitDelay(kitName));
        return true;
    }

    /**
     * Removes one item line from an existing kit, refusing the last remaining line.
     *
     * @param name  the kit name
     * @param index the zero-based item index
     * @return true when the line was removed
     * @throws IllegalStateException when kits.yml refused the write
     */
    public boolean removeKitLine(final String name, final int index) {
        final String kitName = this.matchKit(name);
        if (kitName == null) {
            return false;
        }
        final List<String> items = new ArrayList<>(this.kitItems(kitName));
        if (index < 0 || index >= items.size() || items.size() <= 1) {
            return false;
        }
        items.remove(index);
        this.writeExistingKit(kitName, items, this.kitDelay(kitName));
        return true;
    }

    private void writeExistingKit(final String kitName, final List<String> items, final long delay) {
        final EssenceConfiguration config = this.snapshot.sources.get(kitName);
        if (config == null) {
            throw new IllegalStateException("cannot edit kit " + kitName + ": it has no configuration");
        }
        final CommentedConfigurationNode kits = config.getSection("kits");
        if (kits == null) {
            throw new IllegalStateException("cannot edit kit " + kitName + ": the config has no kits section");
        }
        String configuredKey = kitName;
        for (final Object key : kits.childrenMap().keySet()) {
            if (normaliseKitKey(String.valueOf(key)).equals(kitName)) {
                configuredKey = String.valueOf(key);
                break;
            }
        }
        final CommentedConfigurationNode stored = kits.copy();
        config.setProperty("kits." + configuredKey + ".delay", delay);
        config.setProperty("kits." + configuredKey + ".items", items);
        try {
            config.writeNow();
        } catch (final ConfigurateException refused) {
            kits.from(stored);
            throw new IllegalStateException("kits.yml refused the write of kit " + kitName + ": "
                    + refused.getMessage(), refused);
        }
        this.parseKits();
    }

    /**
     * Removes a kit, ignoring a name that matches none.
     *
     * <p>This is the 1.0.5 signature. {@link #removeKitIfPresent(String)} is the same removal and says
     * whether there was anything to remove; this one exists because a plugin compiled against 1.0.4 calls
     * {@code removeKit(String)V}, and changing a return type does not break that call at compile time —
     * it breaks it at the first invocation, with {@code NoSuchMethodError}.</p>
     *
     * @param name the kit to remove
     * @deprecated use {@link #removeKitIfPresent(String)}, which reports whether anything was removed
     */
    @Deprecated
    public void removeKit(final String name) {
        removeKitIfPresent(name);
    }

    /**
     * Removes a kit from whichever config declares it, and returns whether anything was removed.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code kits.yml} may spell the kit
     * {@code Starter:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve
     * to a virtual node, remove nothing and let the save write the kit back.</p>
     *
     * <p>{@code false} means exactly one thing: no kit of that name exists. A kit that does exist but
     * cannot be taken out of the config throws instead, so a caller that only looks at the boolean is
     * never told "not found" about a kit that is still there.</p>
     *
     * @param name the kit to remove
     * @return true if a kit was removed, false if no kit of that name existed
     */
    public boolean removeKitIfPresent(final String name) {
        if (name == null) {
            return false;
        }

        String kitName = matchKit(name);
        if (kitName == null) {
            kitName = matchKit(name.replace('.', '_').replace('/', '_'));
        }
        if (kitName == null) {
            return false;
        }

        final EssenceConfiguration config = this.snapshot.sources.get(kitName);
        if (config == null) {
            return false;
        }

        final CommentedConfigurationNode kits = config.getSection("kits");
        final CommentedConfigurationNode stored = kits == null ? null : kits.copy();
        removeConfiguredKit(config, kitName);
        try {
            // The removal is served by rebuilding the store from the config, so the file has to hold the removal first:
            // a queued write that the disk refused only logged, and `/delkit` dropped a kit the next start brought back.
            config.writeNow();
        } catch (final ConfigurateException refused) {
            if (kits != null && stored != null) {
                kits.from(stored);
            }
            throw new IllegalStateException("kits.yml refused the removal of kit " + kitName + ": "
                    + refused.getMessage(), refused);
        }
        parseKits();
        return true;
    }

    private static void removeConfiguredKit(final EssenceConfiguration config, final String kitName) {
        final CommentedConfigurationNode kits = config.getSection("kits");
        if (kits == null) {
            throw new IllegalStateException("cannot remove kit " + kitName + ": the config has no kits section");
        }

        Object configuredKey = null;
        for (final Object key : kits.childrenMap().keySet()) {
            if (normaliseKitKey(String.valueOf(key)).equals(kitName)) {
                configuredKey = key;
                break;
            }
        }
        if (configuredKey == null) {
            throw new IllegalStateException("cannot remove kit " + kitName + ": it is loaded but not in the config");
        }

        try {
            kits.node(configuredKey).set(null);
        } catch (final SerializationException ex) {
            Essence.getWrappedLogger().log(Level.SEVERE, ex.getMessage(), ex);
            throw new IllegalStateException("cannot remove kit " + kitName + " from the config", ex);
        }
    }

    public String listKits(final dev.essence.legacy.api.IEssence ess, final User user) throws Exception {
        try {
            final StringBuilder list = new StringBuilder();
            for (final String kitItem : this.snapshot.kits.keySet()) {
                if (user == null) {
                    list.append(" ").append(capitalCase(kitItem));
                } else if (user.isAuthorized("essence.kits." + kitItem.toLowerCase(Locale.ENGLISH))) {
                    String cost = "";
                    String name = capitalCase(kitItem);
                    final BigDecimal costPrice = new Trade("kit-" + kitItem.toLowerCase(Locale.ENGLISH), ess).getCommandCost(user);
                    if (costPrice.signum() > 0) {
                        cost = user.playerTl("kitCost", NumberUtil.displayCurrency(costPrice, ess));
                    }

                    final Kit kit = new Kit(kitItem, ess);
                    final double nextUse = kit.getNextUse(user);
                    if (nextUse == -1 && ess.getSettings().isSkippingUsedOneTimeKitsFromKitList()) {
                        continue;
                    } else if (nextUse != 0) {
                        name = user.playerTl("kitDelay", name);
                    }

                    list.append(" ").append(name).append(cost);
                }
            }
            return list.toString().trim();
        } catch (final Exception ex) {
            throw new TranslatableException(ex, "kitError");
        }

    }
}
