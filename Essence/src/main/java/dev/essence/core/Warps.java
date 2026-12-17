package dev.essence.core;

import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.InvalidNameException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;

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
    private final Map<StringIgnoreCase, EssenceConfiguration> warpPoints = new HashMap<>();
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

    @Override
    public void setWarp(final String name, final Location loc) throws Exception {
        setWarp(null, name, loc);
    }

    @Override
    public void setWarp(final IUser user, final String name, final Location loc) throws Exception {
        final String filename = StringUtil.sanitizeFileName(name);
        EssenceConfiguration conf = warpPoints.get(new StringIgnoreCase(name));
        if (conf == null) {
            final File confFile = new File(warpsFolder, filename + ".yml");
            if (confFile.exists()) {
                throw new TranslatableException("similarWarpExist");
            }
            conf = new EssenceConfiguration(confFile);
            conf.load();
            warpPoints.put(new StringIgnoreCase(name), conf);
        }
        conf.setProperty(null, loc);
        conf.setProperty("name", name);
        if (user != null) {
            conf.setProperty("lastowner", user.getBase().getUniqueId().toString());
        }
        conf.save();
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
