package dev.essence.core;

import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.InvalidNameException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Warps implements IConf, dev.essence.legacy.api.IWarps {
    /** The category a warp is filed under when its file names none. */
    public static final String DEFAULT_CATEGORY = "default";

    private Map<StringIgnoreCase, EssenceConfiguration> warpPoints = new HashMap<>();
    private final File warpsFolder;

    public Warps(final File dataFolder) {
        warpsFolder = new File(dataFolder, "warps");
        if (!warpsFolder.exists()) {
            warpsFolder.mkdirs();
        }
        reloadConfig();
    }

    @Override
    public boolean isEmpty() {
        return warpPoints.isEmpty();
    }

    @Override
    public boolean isWarp(String name) {
        return warpPoints.containsKey(new StringIgnoreCase(name));
    }

    /**
     * Resolves the spelling this store holds a warp under, whatever case the caller typed.
     *
     * <p>Lookups here are case-insensitive, but everything configured about a warp is not: {@code /warp} lists and
     * tab-completes the stored spelling, so the per-warp permission node an operator grants and the warp's trade
     * name are both spelled the way the store holds the warp. A caller that built either from the argument it was
     * handed would ask for a node nobody was shown, and on a permission backend that keys on the exact node it
     * would refuse a warp the sender does hold.</p>
     *
     * <p>A name no warp answers to comes back unchanged: existence is {@link #isWarp(String)}'s answer, and a caller
     * that has not asked still gets its refusal from the warp lookup that follows.</p>
     *
     * @param name the warp name as typed
     * @return the stored spelling, or {@code name} when no warp has that name
     */
    @Override
    public String canonicalName(final String name) {
        for (final StringIgnoreCase stored : this.warpPoints.keySet()) {
            if (stored.getString().equalsIgnoreCase(name)) {
                return stored.getString();
            }
        }
        return name;
    }

    @Override
    public Collection<String> getList() {
        final List<String> keys = new ArrayList<>();
        for (final StringIgnoreCase stringIgnoreCase : warpPoints.keySet()) {
            keys.add(stringIgnoreCase.getString());
        }
        keys.sort(String.CASE_INSENSITIVE_ORDER);
        return keys;
    }

    @Override
    public Location getWarp(final String warp) throws WarpNotFoundException {
        final EssenceConfiguration conf = warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            throw new WarpNotFoundException();
        }

        final Location loc = conf.getLocation(null).location();
        if (loc == null) {
            throw new WarpNotFoundException();
        }
        return loc;
    }

    /**
     * The category a warp is filed under, or {@code default} when its file names none.
     *
     * @param warp the warp name
     * @return the category id in lower case
     */
    public String getCategory(final String warp) {
        final String value = this.meta(warp, "category");
        if (value == null || value.trim().isEmpty()) {
            return DEFAULT_CATEGORY;
        }
        return value.trim().toLowerCase(Locale.ENGLISH);
    }

    /**
     * The material name a warp's icon is drawn with.
     *
     * @param warp the warp name
     * @return the material name, or null when the warp's file names none
     */
    public String getIcon(final String warp) {
        final String value = this.meta(warp, "icon");
        return value == null || value.trim().isEmpty() ? null : value.trim().toUpperCase(Locale.ENGLISH);
    }

    /**
     * The title a warp is shown under in the menu.
     *
     * @param warp the warp name
     * @return the title, or null when the warp's file names none
     */
    public String getTitle(final String warp) {
        final String value = this.meta(warp, "title");
        return value == null || value.isEmpty() ? null : value;
    }

    /**
     * Writes a warp's category, icon and title into the warp's own file.
     *
     * <p>The file is written before the store reports the change, and a refused write puts the file's previous
     * contents back, so a category the disk would not keep never becomes the one the plugin serves.</p>
     *
     * @param warp the warp name
     * @param category the category id, or null to clear it
     * @param icon the material name, or null to clear it
     * @param title the displayed title, or null to clear it
     * @throws IllegalArgumentException when no warp has that name
     * @throws IllegalStateException when the warp's file refused the write
     */
    public void setWarpMeta(final String warp, final String category, final String icon, final String title) {
        final EssenceConfiguration conf = this.warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            throw new IllegalArgumentException("no warp is named " + warp);
        }
        final CommentedConfigurationNode held = conf.getRootNode().copy();
        conf.setProperty("category", category);
        conf.setProperty("icon", icon);
        conf.setProperty("title", title);
        try {
            conf.writeNow();
        } catch (final ConfigurateException refused) {
            conf.swap(held);
            throw new IllegalStateException("the warp file for " + warp + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    private String meta(final String warp, final String key) {
        final EssenceConfiguration conf = this.warpPoints.get(new StringIgnoreCase(warp));
        return conf == null ? null : conf.getString(key, null);
    }

    @Override
    public String getWarpWorld(final String warp) {
        final EssenceConfiguration conf = warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            return null;
        }
        final LazyLocation recorded = conf.getLocation(null);
        if (recorded == null) {
            return null;
        }
        final String worldName = recorded.worldName();
        if (worldName != null && !worldName.isEmpty()) {
            return worldName;
        }
        return recorded.world();
    }

    /**
     * The category a warp was filed under, or an empty string when it names none.
     *
     * @param warp the warp name
     * @return the category
     */
    public String getWarpCategory(final String warp) {
        final EssenceConfiguration conf = this.warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            return "";
        }
        final String category = conf.getString("category", "");
        return category == null ? "" : category;
    }

    /**
     * The permission node a warp names, or an empty string when it has none of its own.
     *
     * @param warp the warp name
     * @return the node
     */
    public String getWarpPermission(final String warp) {
        final EssenceConfiguration conf = this.warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            return "";
        }
        final String permission = conf.getString("permission", "");
        return permission == null ? "" : permission;
    }

    /**
     * Sets or clears the category a warp is filed under.
     *
     * @param warp     the warp name
     * @param category the category, or an empty string to clear it
     * @return true when the warp exists
     * @throws IllegalStateException when the warp file refused the write
     */
    public boolean setWarpCategory(final String warp, final String category) {
        return this.writeWarpField(warp, "category", category);
    }

    /**
     * Sets or clears the permission node required to use a warp.
     *
     * @param warp       the warp name
     * @param permission the node, or an empty string to clear it
     * @return true when the warp exists
     * @throws IllegalStateException when the warp file refused the write
     */
    public boolean setWarpPermission(final String warp, final String permission) {
        return this.writeWarpField(warp, "permission", permission);
    }

    private boolean writeWarpField(final String warp, final String field, final String value) {
        final EssenceConfiguration conf = this.warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            return false;
        }
        final CommentedConfigurationNode held = conf.getRootNode().copy();
        final String trimmed = value == null ? "" : value.trim();
        conf.setProperty(field, trimmed.isEmpty() ? null : trimmed);
        try {
            conf.writeNow();
        } catch (final ConfigurateException refused) {
            conf.swap(held);
            throw new IllegalStateException("the warp file for " + warp + " could not be written: "
                    + refused.getMessage(), refused);
        }
        return true;
    }

    @Override
    public void setWarp(final String name, final Location loc) throws Exception {
        setWarp(null, name, loc);
    }

    @Override
    public void setWarp(final IUser user, final String name, final Location loc) throws Exception {
        final String filename = StringUtil.sanitizeFileName(name);
        final StringIgnoreCase key = new StringIgnoreCase(name);
        EssenceConfiguration conf = this.warpPoints.get(key);
        if (conf == null) {
            final File confFile = new File(this.warpsFolder, filename + ".yml");
            if (confFile.exists()) {
                throw new TranslatableException("similarWarpExist");
            }
            conf = new EssenceConfiguration(confFile);
            conf.load();
        }
        // What the file holds before this call, so a write the disk refuses can put it back: the three properties
        // below are written before the file is, and a refused write that left them in place served a location, a name
        // and an owner the file did not have until the next start read it over.
        final CommentedConfigurationNode held = conf.getRootNode().copy();
        conf.setProperty(null, loc);
        conf.setProperty("name", name);
        if (user != null) {
            conf.setProperty("lastowner", user.getBase().getUniqueId().toString());
        }
        try {
            // The warp file is the warp: serving one whose write the disk refused answers `/setwarp` and `/warp` for a
            // warp the next start does not have, or for an old location the operator believes they replaced.
            conf.writeNow();
        } catch (final ConfigurateException refused) {
            conf.swap(held);
            throw new IllegalStateException("the warp file for " + name + " could not be written: "
                    + refused.getMessage(), refused);
        }
        // An existing warp keeps the key it was loaded under, which is what getList names it by, and a put of an
        // equal-but-differently-spelled key would swap only the value: the old entry has to go so the listing and
        // canonicalName report the spelling this call stored.
        this.warpPoints.remove(key);
        this.warpPoints.put(key, conf);
    }

    @Override
    public UUID getLastOwner(final String warp) throws WarpNotFoundException {
        final EssenceConfiguration conf = warpPoints.get(new StringIgnoreCase(warp));
        if (conf == null) {
            throw new WarpNotFoundException();
        }
        UUID uuid = null;
        try {
            uuid = UUID.fromString(conf.getString("lastowner", null));
        } catch (final Exception ignored) {
        }
        return uuid;
    }

    /**
     * Clears the recorded last owner of every warp it names, so a player whose Essence data was reset no longer owns
     * a warp.
     *
     * <p>The record is removed through the configuration the running warp was loaded through, so a
     * {@link #getLastOwner(String)} asked a moment later answers null instead of the owner that was just cleared, and
     * the write is queued like every other warp change. A warp file whose record is not a UUID is left alone: it is
     * not this player's to clear.</p>
     *
     * @param owner the player whose ownership records to remove
     * @return how many warps were changed
     */
    public int clearLastOwner(final UUID owner) {
        if (owner == null) {
            return 0;
        }
        int cleared = 0;
        for (final EssenceConfiguration conf : this.warpPoints.values()) {
            final String recorded = conf.getString("lastowner", null);
            if (recorded == null) {
                continue;
            }
            try {
                if (!owner.equals(UUID.fromString(recorded))) {
                    continue;
                }
            } catch (final IllegalArgumentException notAUuid) {
                continue;
            }
            conf.setProperty("lastowner", (String) null);
            try {
                // The count this returns is what `/essence resetdata` reads back to the operator, so a record whose
                // file refused the write must neither be counted nor dropped from the store.
                conf.writeNow();
            } catch (final ConfigurateException refused) {
                conf.setProperty("lastowner", recorded);
                throw new IllegalStateException("the owner record in " + conf.getFile().getName()
                        + " could not be cleared: " + refused.getMessage(), refused);
            }
            cleared++;
        }
        return cleared;
    }

    @Override
    public void removeWarp(final String name) throws Exception {
        final EssenceConfiguration conf = warpPoints.get(new StringIgnoreCase(name));
        if (conf == null) {
            throw new TranslatableException("warpNotExist");
        }
        if (!conf.deleteFile()) {
            throw new TranslatableException("warpDeleteError");
        }
        warpPoints.remove(new StringIgnoreCase(name));
    }

    @Override
    public final void reloadConfig() {
        // A warp file the map already holds a configuration for has to be reloaded through that instance: the counter
        // of queued writes lives on the instance that scheduled the write, so a fresh instance cannot see a /setwarp
        // write that has not replaced the file yet and parses the previous contents back.
        final Map<String, EssenceConfiguration> liveConfigs = new HashMap<>();
        for (final EssenceConfiguration conf : warpPoints.values()) {
            liveConfigs.put(conf.getFile().getAbsolutePath(), conf);
        }
        warpPoints.clear();

        final File[] listOfFiles = warpsFolder.listFiles();
        if (listOfFiles != null) {
            for (final File listOfFile : listOfFiles) {
                final String filename = listOfFile.getName();
                if (listOfFile.isFile() && filename.endsWith(".yml")) {
                    EssenceConfiguration conf = liveConfigs.remove(listOfFile.getAbsolutePath());
                    if (conf == null) {
                        conf = new EssenceConfiguration(listOfFile);
                    }
                    loadWarp(conf, filename);
                }
            }
        }

        // A warp whose write is still queued has no file to list yet. Loading its live configuration keeps the node
        // while that write is pending and drops it once the file is really gone, so a hand-deleted file still goes.
        for (final EssenceConfiguration conf : liveConfigs.values()) {
            loadWarp(conf, conf.getFile().getName());
        }
    }

    /**
     * Parses and validates every file in the {@code warps} folder into a candidate, leaving the warps the plugin is
     * serving untouched.
     *
     * <p>Each file is read through the configuration instance the running warp was loaded through, so a candidate parse
     * waits for a queued {@code /setwarp} write exactly as {@link #reloadConfig()} does. A file missing its name or its
     * world is refused by file and key; today that file is skipped silently and the warp disappears until the next
     * successful reload.</p>
     *
     * @return the candidate
     * @throws ConfigCandidateException when a warp file does not parse or holds no name or world
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final List<LoadedWarp> loaded = new ArrayList<>();
        final List<ConfigProblem> problems = new ArrayList<>();
        final Map<String, EssenceConfiguration> live = new HashMap<>();
        for (final EssenceConfiguration conf : this.warpPoints.values()) {
            live.put(conf.getFile().getAbsolutePath(), conf);
        }

        final File[] files = this.warpsFolder.listFiles();
        if (files != null) {
            for (final File file : files) {
                if (!file.isFile() || !file.getName().endsWith(".yml")) {
                    continue;
                }
                EssenceConfiguration conf = live.remove(file.getAbsolutePath());
                if (conf == null) {
                    conf = new EssenceConfiguration(file);
                }
                this.readWarp(conf, loaded, problems);
            }
        }

        // A warp whose write is still queued has no file to list yet; its live configuration is read after the write
        // lands, and a warp whose file is really gone is dropped instead of being reported as a broken file.
        for (final EssenceConfiguration conf : live.values()) {
            if (!conf.getFile().isFile()) {
                continue;
            }
            this.readWarp(conf, loaded, problems);
        }

        if (!problems.isEmpty()) {
            throw new ConfigCandidateException(problems);
        }
        return new Candidate(loaded);
    }

    /**
     * Makes a candidate this store already validated the warps the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many warps the candidate added, changed and removed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final Map<StringIgnoreCase, EssenceConfiguration> rebuilt = new HashMap<>();
        int added = 0;
        int changed = 0;
        for (final LoadedWarp warp : candidate.loaded) {
            final EssenceConfiguration running = this.warpPoints.get(new StringIgnoreCase(warp.name));
            if (running == null) {
                added++;
            } else if (!ConfigDiff.between(running.getRootNode(), warp.node).isEmpty()) {
                changed++;
            }
            warp.source.swap(warp.node);
            rebuilt.put(new StringIgnoreCase(warp.name), warp.source);
        }
        int removed = 0;
        for (final StringIgnoreCase existing : this.warpPoints.keySet()) {
            if (!rebuilt.containsKey(existing)) {
                removed++;
            }
        }
        this.warpPoints = rebuilt;
        return ChangeCounts.of(added, changed, removed);
    }

    private void readWarp(final EssenceConfiguration conf, final List<LoadedWarp> loaded,
                          final List<ConfigProblem> problems) {
        final CommentedConfigurationNode node;
        try {
            node = conf.readCandidate();
        } catch (final ConfigCandidateException refused) {
            if (!conf.getFile().isFile()) {
                return;
            }
            problems.addAll(refused.problems());
            return;
        }
        final File file = conf.getFile();
        // getString(String) refuses a null default, so an absent key is read as empty and reported as missing.
        final String name = node.node("name").getString("");
        if (name == null || name.trim().isEmpty()) {
            problems.add(ConfigProblem.of(file, "name", "the warp's name", "nothing"));
            return;
        }
        final String world = node.node("world").getString("");
        if (world == null || world.trim().isEmpty()) {
            problems.add(ConfigProblem.of(file, "world", "the name of the world it teleports to", "nothing"));
            return;
        }
        loaded.add(new LoadedWarp(name, conf, node));
    }

    /** One warp a candidate parse loaded, with the node and the instance that has to swap it in. */
    private static final class LoadedWarp {
        private final String name;
        private final EssenceConfiguration source;
        private final CommentedConfigurationNode node;

        private LoadedWarp(final String name, final EssenceConfiguration source, final CommentedConfigurationNode node) {
            this.name = name;
            this.source = source;
            this.node = node;
        }
    }

    /** A parsed, validated set of warps waiting for the tick that swaps it in. */
    public static final class Candidate {
        private final List<LoadedWarp> loaded;

        private Candidate(final List<LoadedWarp> loaded) {
            this.loaded = loaded;
        }
    }

    private void loadWarp(final EssenceConfiguration conf, final String filename) {
        try {
            conf.load();
            final String name = conf.getString("name", null);
            if (name != null && conf.hasProperty("world")) {
                warpPoints.put(new StringIgnoreCase(name), conf);
            }
        } catch (final Exception ex) {
            Essence.getWrappedLogger().log(Level.WARNING, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("loadWarpError", filename)), ex);
        }
    }

    /**
     * @deprecated This method relates to the abandoned 3.x storage refactor and is not implemented.
     */
    @Override
    @Deprecated
    public File getWarpFile(final String name) throws InvalidNameException {
        throw new UnsupportedOperationException("Not supported yet.");
    }

    @Override
    public int getCount() {
        return getList().size();
    }

    private static class StringIgnoreCase {
        private final String string;

        StringIgnoreCase(final String string) {
            this.string = string;
        }

        @Override
        public int hashCode() {
            return getString().toLowerCase(Locale.ENGLISH).hashCode();
        }

        @Override
        public boolean equals(final Object o) {
            if (o instanceof StringIgnoreCase) {
                return getString().equalsIgnoreCase(((StringIgnoreCase) o).getString());
            }
            return false;
        }

        public String getString() {
            return string;
        }
    }
}
