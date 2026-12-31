package dev.essence.core.geoip;

import com.ice.tar.TarEntry;
import com.ice.tar.TarInputStream;
import com.maxmind.geoip2.DatabaseReader;
import com.maxmind.geoip2.exception.AddressNotFoundException;
import com.maxmind.geoip2.exception.GeoIp2Exception;
import com.maxmind.geoip2.model.CityResponse;
import com.maxmind.geoip2.model.CountryResponse;
import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.User;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ModuleSettingChecks;
import org.bukkit.entity.Player;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;

import static dev.essence.core.I18n.tlLiteral;

/**
 * Geolocation on join and /whois, formerly the EssenceGeoIP addon.
 */
public class GeoIPListener implements Listener, IConf {
    private final File dataFolder;
    private final EssenceConfiguration config;
    private final transient Essence ess;
    /** The settings the reader is built from: a swap that moves one of them needs a new reader. */
    private static final List<String> READER_SETTINGS = Arrays.asList("database.show-cities", "enable-locale",
            "database.download-if-missing", "database.update.enable", "database.update.by-every-x-days");
    private volatile boolean reopening;
    private volatile boolean reopenPending;
    private final Object readerLock = new Object();
    private volatile boolean disabled;
    private DatabaseReader mmreader = null; // initialize maxmind geoip2 reader
    private File databaseFile;
    // A missing database is one configuration state, not one event per join.
    private boolean announcedMissingDatabase;

    /**
     * The live geoip.yml tree the plugin is serving.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    /**
     * Parses {@code geoip.yml} into a candidate without touching the settings the plugin serves.
     *
     * @return the candidate tree
     * @throws ConfigCandidateException when the file does not parse
     */
    public CommentedConfigurationNode readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode candidate = this.config.readCandidateOrEmpty();
        final List<ConfigProblem> problems = this.problemsIn(candidate);
        if (!problems.isEmpty()) {
            throw new ConfigCandidateException(problems);
        }
        return candidate;
    }

    /**
     * Makes a candidate this store already parsed the settings the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final CommentedConfigurationNode candidate) {
        final boolean readerMoved = readerSettingsMoved(this.config.getRootNode(), candidate);
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate);
        this.config.swap(candidate);
        if (readerMoved) {
            this.reopenReader();
        }
        return counts;
    }

    /**
     * The values a candidate {@code geoip.yml} holds that this module's settings cannot take.
     *
     * @param candidate the tree read from a draft
     * @return one problem per key whose value is not what the key accepts
     */
    public List<ConfigProblem> problemsIn(final CommentedConfigurationNode candidate) {
        return ModuleSettingChecks.problemsIn(candidate, this.config.getRootNode(),
                new File(this.dataFolder, "geoip.yml"));
    }

    /** Whether a swap changes a setting the database reader is chosen and built from. */
    private static boolean readerSettingsMoved(final CommentedConfigurationNode before,
                                               final CommentedConfigurationNode after) {
        for (final String key : READER_SETTINGS) {
            final String[] parts = key.split("\\.");
            if (!String.valueOf(before.node(parts).getString("")).equals(after.node(parts).getString(""))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rebuilds the database reader for the configuration now served, off the server thread. It reads the tree the
     * service accepted rather than the file again, so a later edit cannot slip under an earlier reload report.
     */
    private void reopenReader() {
        if (this.reopening) {
            // An edit while a rebuild runs has already swapped the tree: rebuild again from it, or the reader would
            // keep the type the earlier tree chose.
            this.reopenPending = true;
            return;
        }
        this.reopening = true;
        this.ess.getServer().getScheduler().runTaskAsynchronously(this.ess, () -> {
            try {
                do {
                    this.reopenPending = false;
                    if (this.disabled) {
                        return;
                    }
                    this.closeDatabaseReader();
                    if (this.prepareDatabaseFile()) {
                        this.applyReader();
                    }
                } while (this.reopenPending && !this.disabled);
            } finally {
                this.reopening = false;
            }
        });
    }

    public GeoIPListener(final Essence ess, final File dataFolder) {
        this.ess = ess;
        this.dataFolder = dataFolder;

        // The addon kept its settings in its own plugin folder. Carry an existing
        // config over to the core data folder instead of silently dropping it.
        final File newConfig = new File(dataFolder, "geoip.yml");
        final File legacyConfig = new File(dataFolder.getParentFile(), "EssenceGeoIP/config.yml");
        if (!newConfig.exists() && legacyConfig.isFile()) {
            try {
                Files.copy(legacyConfig.toPath(), newConfig.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            } catch (final IOException ex) {
                ess.getLogger().log(Level.WARNING, "Could not migrate the EssenceGeoIP config.", ex);
            }
        }
        // Reuse a database the addon already downloaded instead of asking for the licence key again.
        for (final String database : new String[] {"GeoIP2-City.mmdb", "GeoIP2-Country.mmdb"}) {
            final File oldDatabase = new File(dataFolder.getParentFile(), "EssenceGeoIP" + File.separator + database);
            final File newDatabase = new File(dataFolder, database);
            if (!newDatabase.exists() && oldDatabase.isFile()) {
                try {
                    Files.copy(oldDatabase.toPath(), newDatabase.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                } catch (final IOException ex) {
                    ess.getLogger().log(Level.WARNING, "Could not migrate " + database + ".", ex);
                }
            }
        }

        Logger.getLogger(com.fasterxml.jackson.databind.ext.Java7Support.class.getName()).setLevel(Level.SEVERE);
        this.config = new EssenceConfiguration(newConfig, "/geoip.yml", Essence.class);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDataLoad(final AsyncUserDataLoadEvent event) {
        // Already async so just jump right into it.
        this.delayedJoin(event.getUser().getBase());
    }

    private void delayedJoin(final Player player) {
        final User u = ess.getUser(player);
        if (u.isAuthorized("essence.geoip.hide") || player.getAddress() == null) {
            return;
        }
        final InetAddress address = player.getAddress().getAddress();
        final StringBuilder sb = new StringBuilder();

        if (this.mmreader == null) {
            // reloadConfig already named the setting at startup. Repeating it for every join turns the one line an
            // operator can act on into a copy per player, so say it once per loss: again only after a reader that
            // did answer has stopped.
            if (!this.announcedMissingDatabase) {
                this.announcedMissingDatabase = true;
                ess.getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("geoIpErrorOnJoin", u.getName())));
            }
            return;
        }
        this.announcedMissingDatabase = false;

        try {
            if (this.config.getBoolean("database.show-cities", false)) {
                final CityResponse response = this.mmreader.city(address);
                if (response == null) {
                    return;
                }
                final String city;
                final String region;
                final String country;
                city = response.getCity().getName();
                region = response.getMostSpecificSubdivision().getName();
                country = response.getCountry().getName();
                if (city != null) {
                    sb.append(city).append(", ");
                }
                if (region != null) {
                    sb.append(region).append(", ");
                }
                if (country != null) {
                    sb.append(country);
                }
            } else {
                final CountryResponse response = this.mmreader.country(address);
                final String country = response.getCountry().getName();
                if (country != null) {
                    sb.append(country);
                }
            }
        } catch (final AddressNotFoundException ex) {

            if (this.checkIfLocal(address)) {
                this.announceUnknown(u, player);
                return;
            }
            // GeoIP2 API forced this when address not found in their DB. jar will not complied without this.
            // TODO: Maybe, we can set a new custom msg about addr-not-found in messages.properties.
            ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("cantReadGeoIpDB")) + " " + ex.getLocalizedMessage());
        } catch (final IOException | GeoIp2Exception ex) {
            // GeoIP2 API forced this when address not found in their DB. jar will not complied without this.
            ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("cantReadGeoIpDB")) + " " + ex.getLocalizedMessage());
        }
        // A lookup that established nothing is not an answer: say unknown rather than announce an empty country and
        // store it for /whois to print later.
        final String location = sb.toString();
        if (location.isEmpty()) {
            this.announceUnknown(u, player);
            return;
        }
        if (this.config.getBoolean("show-on-whois", true)) {
            u.setGeoLocation(location);
        }
        if (this.config.getBoolean("show-on-login", true) && !u.isHidden()) {
            ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("geoipJoinFormat", u.getDisplayName(), location)));
            for (final Player onlinePlayer : player.getServer().getOnlinePlayers()) {
                final User user = ess.getUser(onlinePlayer);
                if (user.isAuthorized("essence.geoip.show")) {
                    user.sendTl("geoipJoinFormat", u.getDisplayName(), location);
                }
            }
        }
    }

    /**
     * Tells the players who watch geo announcements that this player's country is not known.
     *
     * @param user the player whose location could not be established
     * @param player the same player, as the source of the online player list
     */
    private void announceUnknown(final User user, final Player player) {
        for (final Player online : player.getServer().getOnlinePlayers()) {
            final User onlineUser = ess.getUser(online);
            if (onlineUser.isAuthorized("essence.geoip.show")) {
                onlineUser.sendTl("geoipCantFind", user.getDisplayName());
            }
        }
    }

    @Override
    public final void reloadConfig() {
        this.config.load();

        // detect and update the old config.yml. migrate from legacy GeoIP to GeoIP2.
        if (!this.config.hasProperty("enable-locale")) {
            this.config.setProperty("database.download-url", "https://download.maxmind.com/app/geoip_download?edition_id=GeoLite2-Country&license_key={LICENSEKEY}&suffix=tar.gz");
            this.config.setProperty("database.download-url-city", "https://download.maxmind.com/app/geoip_download?edition_id=GeoLite2-City&license_key={LICENSEKEY}&suffix=tar.gz");
            this.config.setProperty("database.license-key", "");
            this.config.setProperty("database.update.enable", true);
            this.config.setProperty("database.update.by-every-x-days", 30);
            this.config.setProperty("enable-locale", true);
            this.config.save();
            // delete old GeoIP.dat fiiles
            final File oldDatFile = new File(this.dataFolder, "GeoIP.dat");
            final File oldDatFileCity = new File(this.dataFolder, "GeoIP-City.dat");
            oldDatFile.delete();
            oldDatFileCity.delete();
        }

        // Only one reader may be open: release the previous database handle before the file
        // gets rewritten below or reopened, otherwise every reload leaks it and Windows keeps
        // the old mmdb locked, so a download would overwrite a file that is still in use.
        this.closeDatabaseReader();

        if (!this.prepareDatabaseFile()) {
            return;
        }
        this.applyReader();
    }

    /**
     * Picks the database file the configuration names and fetches it when it is missing or expired.
     *
     * @return true when the database file is on disk afterwards
     */
    private boolean prepareDatabaseFile() {
        if (this.config.getBoolean("database.show-cities", false)) {
            this.databaseFile = new File(this.dataFolder, "GeoIP2-City.mmdb");
        } else {
            this.databaseFile = new File(this.dataFolder, "GeoIP2-Country.mmdb");
        }
        if (!this.databaseFile.exists()) {
            if (this.config.getBoolean("database.download-if-missing", true)) {
                this.downloadDatabase();
            } else {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("cantFindGeoIpDB")));
                return false;
            }
        } else if (this.config.getBoolean("database.update.enable", true)) {
            // try to update expired mmdb files
            final long diff = new Date().getTime() - this.databaseFile.lastModified();
            if (diff / 24 / 3600 / 1000 > this.config.getLong("database.update.by-every-x-days", 30)) {
                this.downloadDatabase();
            }
        }
        return this.databaseFile.exists();
    }

    /**
     * Opens the reader for the database file and the options the configuration now serves.
     */
    private void applyReader() {
        final DatabaseReader built;
        try {
            // locale setting
            if (this.config.getBoolean("enable-locale", false)) {
                // Get geolocation based on Essence' locale. If the locale is not avaliable, use "en".
                String locale = ess.getI18n().getCurrentLocale().toString().replace('_', '-');
                // This fixes an inconsistency where Essence uses "zh" but MaxMind expects "zh-CN".
                if ("zh".equalsIgnoreCase(locale)) {
                    locale = "zh-CN";
                }
                built = new DatabaseReader.Builder(this.databaseFile).locales(Arrays.asList(locale, "en")).build();
            } else {
                built = new DatabaseReader.Builder(this.databaseFile).build();
            }
        } catch (final IOException ex) {
            ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("cantReadGeoIpDB")), ex);
            return;
        }
        this.publish(built);
    }

    /**
     * Makes a freshly built reader the one served, or closes it when the plugin is shutting down, so a rebuild that
     * finishes after {@link #onDisable()} cannot leave a database handle open.
     */
    private void publish(final DatabaseReader built) {
        final DatabaseReader previous;
        synchronized (this.readerLock) {
            if (this.disabled) {
                this.closeQuietly(built);
                return;
            }
            previous = this.mmreader;
            this.mmreader = built;
        }
        if (previous != null) {
            this.closeQuietly(previous);
        }
    }

    /**
     * Drops the current reader. The field is cleared first so no code path can ever see a
     * closed reader: a failed reopen leaves it null, which {@link #delayedJoin(Player)} handles.
     */
    private void closeDatabaseReader() {
        final DatabaseReader previous;
        synchronized (this.readerLock) {
            previous = this.mmreader;
            this.mmreader = null;
        }
        if (previous != null) {
            this.closeQuietly(previous);
        }
    }

    private void closeQuietly(final DatabaseReader reader) {
        try {
            reader.close();
        } catch (final IOException ex) {
            ess.getLogger().log(Level.WARNING, "Could not close the previous GeoIP database reader: " + ex.getMessage());
        }
    }

    /**
     * Releases the database file handle when the plugin shuts down, and keeps a rebuild still in flight from
     * publishing a reader afterwards.
     */
    public void onDisable() {
        final DatabaseReader previous;
        synchronized (this.readerLock) {
            this.disabled = true;
            previous = this.mmreader;
            this.mmreader = null;
        }
        if (previous != null) {
            this.closeQuietly(previous);
        }
    }

    private synchronized void downloadDatabase() {
        try {
            String url;
            if (this.config.getBoolean("database.show-cities", false)) {
                url = this.config.getString("database.download-url-city", null);
            } else {
                url = this.config.getString("database.download-url", null);
            }
            if (url == null || url.isEmpty()) {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("geoIpUrlEmpty")));
                return;
            }
            final String licenseKey = this.config.getString("database.license-key", "");
            if (licenseKey == null || licenseKey.isEmpty()) {
                ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("geoIpLicenseMissing")));
                return;
            }
            url = url.replace("{LICENSEKEY}", licenseKey);
            ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("downloadingGeoIp")));
            final URL downloadUrl = new URL(url);
            final URLConnection conn = downloadUrl.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.connect();
            InputStream input = conn.getInputStream();
            // The database is written beside the target and moved into place only once the copy has finished: a
            // connection that dies mid-copy must not leave a half-written mmdb where the next start trusts it, and an
            // update that fails must not truncate a database that was already working.
            final File temporary = new File(this.databaseFile.getParentFile(), this.databaseFile.getName() + ".tmp");
            final OutputStream output = new FileOutputStream(temporary);
            final byte[] buffer = new byte[2048];
            if (url.contains("gz")) {
                input = new GZIPInputStream(input);
                if (url.contains("tar.gz")) {
                    // The new GeoIP2 uses tar.gz to pack the db file along with some other txt. So it makes things a bit complicated here.
                    String filename;
                    final TarInputStream tarInputStream = new TarInputStream(input);
                    TarEntry entry;
                    while ((entry = tarInputStream.getNextEntry()) != null) {
                        if (!entry.isDirectory()) {
                            filename = entry.getName();
                            if (filename.substring(filename.length() - 5).equalsIgnoreCase(".mmdb")) {
                                input = tarInputStream;
                                break;
                            }
                        }
                    }
                }
            }
            int length = input.read(buffer);
            while (length >= 0) {
                output.write(buffer, 0, length);
                length = input.read(buffer);
            }
            output.close();
            input.close();
            Files.move(temporary.toPath(), this.databaseFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (final MalformedURLException ex) {
            new File(this.databaseFile.getParentFile(), this.databaseFile.getName() + ".tmp").delete();
            ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("geoIpUrlInvalid")), ex);
        } catch (final IOException ex) {
            // The partial copy goes, and whatever database was already in place is left exactly as it was.
            new File(this.databaseFile.getParentFile(), this.databaseFile.getName() + ".tmp").delete();
            ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("connectionFailed")), ex);
        }
    }

    private boolean checkIfLocal(final InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()) {
            return true;
        }

        // Double checks if address is defined on any interface
        try {
            return NetworkInterface.getByInetAddress(address) != null;
        } catch (final SocketException e) {
            return false;
        }
    }
}
