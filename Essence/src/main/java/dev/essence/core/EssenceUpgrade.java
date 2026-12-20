package dev.essence.core;

import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.EssenceUserConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.craftbukkit.BanLookup;
import dev.essence.core.spawn.SpawnLocations;
import dev.essence.core.userstorage.ModernUUIDCache;
import dev.essence.core.utils.StringUtil;
import com.google.common.base.Charsets;
import com.google.common.io.Files;
import com.google.gson.reflect.TypeToken;
import dev.essence.legacy.api.IEssence;
import dev.essence.api.v2.services.mail.MailMessage;
import nu.studer.java.util.OrderedProperties;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileFilter;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.regex.Pattern;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceUpgrade {
    public static final FileFilter YML_FILTER = pathname -> pathname.isFile() && pathname.getName().endsWith(".yml");
    private static final String PATTERN_CONFIG_UUID_REGEX = "(?mi)^uuid:\\s*([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\s*$";
    private static final Pattern PATTERN_CONFIG_UUID = Pattern.compile(PATTERN_CONFIG_UUID_REGEX);
    private static final String PATTERN_CONFIG_NAME_REGEX = "(?mi)^lastAccountName:\\s*[\"\']?(\\w+)[\"\']?\\s*$";
    private static final Pattern PATTERN_CONFIG_NAME = Pattern.compile(PATTERN_CONFIG_NAME_REGEX);
    private final transient IEssence ess;
    private final transient EssenceConfiguration doneFile;

    EssenceUpgrade(final IEssence essence) {
        ess = essence;
        if (!ess.getDataFolder().exists()) {
            ess.getDataFolder().mkdirs();
        }
        doneFile = new EssenceConfiguration(new File(ess.getDataFolder(), "upgrades-done.yml"));
        doneFile.load();
    }

    /**
     * The files of a folder the upgrade reads one by one, with a folder the process cannot list answering none of
     * them: {@link File#listFiles()} answers null there rather than an empty array, and every loop below used to walk
     * that null and take the start of the server down with it.
     *
     * @param folder the folder to list
     * @return its files, or an empty array when it cannot be listed
     */
    private static File[] listOrEmpty(final File folder) {
        final File[] files = folder.listFiles();
        return files == null ? new File[0] : files;
    }

    /**
     * The names inside a folder an upgrade reads one by one, with {@code null} when the folder cannot be listed.
     *
     * <p>{@link File#list()} answers null exactly as {@link File#listFiles()} does, and the userdata steps walked that
     * null through a for-each: a {@code NullPointerException} inside the one-time upgrade aborted the rest of the
     * upgrade and the enable, so the owner saw a plugin that would not start rather than a migration that had nothing
     * to do. A step whose folder cannot be listed says so once and skips itself; the markers file is left alone, so the
     * migration runs on the next start instead of being recorded done without having converted anything.</p>
     *
     * @param folder the folder to list
     * @param ess the plugin whose logger names the folder that could not be read
     * @return the names in that folder, or null when it cannot be listed
     */
    private static String[] listNamesOrNull(final File folder, final IEssence ess) {
        final String[] names = folder.list();
        if (names == null) {
            ess.getLogger().log(Level.WARNING, "Skipping the userdata upgrade: " + folder
                    + " cannot be listed, so there is nothing to convert from it. The upgrade runs again on the next start.");
        }
        return names;
    }

    private static void uuidFileConvert(final IEssence ess, final Boolean ignoreUFCache) {
        ess.getLogger().info("Starting Essence UUID userdata conversion");

        final File userdir = new File(ess.getDataFolder(), "userdata");
        if (!userdir.exists()) {
            return;
        }

        final String[] files = listNamesOrNull(userdir, ess);
        if (files == null) {
            return;
        }

        int countFiles = 0;
        int countFails = 0;
        int countEssCache = 0;
        int countBukkit = 0;

        ess.getLogger().info("Found " + files.length + " files to convert...");

        for (final String string : files) {
            if (!string.endsWith(".yml") || string.length() < 5) {
                continue;
            }

            final int showProgress = countFiles % 250;

            if (showProgress == 0) {
                ess.getLogger().info("Converted " + countFiles + "/" + files.length);
            }

            countFiles++;

            final String name = string.substring(0, string.length() - 4);
            final EssenceUserConfiguration config;
            UUID uuid = null;
            try {
                //noinspection ResultOfMethodCallIgnored
                UUID.fromString(name);
            } catch (final IllegalArgumentException ex) {
                final File file = new File(userdir, string);
                final EssenceConfiguration conf = new EssenceConfiguration(file);
                conf.load();
                conf.setProperty("lastAccountName", name);
                conf.save();

                final String uuidConf = ignoreUFCache ? "force-uuid" : "uuid";

                final String uuidString = conf.getString(uuidConf, null);

                //noinspection ConstantConditions
                for (int i = 0; i < 4; i++) {
                    try {
                        uuid = UUID.fromString(uuidString);
                        countEssCache++;
                        break;
                    } catch (final Exception ex2) {
                        if (conf.getBoolean("npc", false)) {
                            uuid = UUID.nameUUIDFromBytes(("NPC:" + (ess.getSettings().isSafeUsermap() ? StringUtil.safeString(name) : name)).getBytes(Charsets.UTF_8));
                            break;
                        }

                        final org.bukkit.OfflinePlayer player = ess.getServer().getOfflinePlayer(name);
                        uuid = player.getUniqueId();
                    }

                    //noinspection ConstantConditions
                    if (uuid != null) {
                        countBukkit++;
                        break;
                    }
                }

                //noinspection ConstantConditions
                if (uuid != null) {
                    conf.blockingSave();
                    config = new EssenceUserConfiguration(name, uuid, new File(userdir, uuid + ".yml"));
                    config.convertLegacyFile();
                    ess.getUsers().loadUncachedUser(uuid);
                    continue;
                }
                countFails++;
            }
        }

        ess.getLogger().info("Converted " + countFiles + "/" + countFiles + ".  Conversion complete.");
        ess.getLogger().info("Converted via cache: " + countEssCache + " :: Converted via lookup: " + countBukkit + " :: Failed to convert: " + countFails);
        if (countFails > 0) {
            ess.getLogger().info("Some files could not be converted. Restore the original userdata folder from backup and restart with a fresh conversion marker before trying again.");
        }
    }

    private void updateRandomTeleport() {
        if (doneFile.getBoolean("updateRandomTeleport", false)) {
            return;
        }

        final EssenceConfiguration config = ess.getRandomTeleport().getConfig();

        if (config.getRootNode() != null) {
            final LazyLocation center = config.getLocation("center");
            final Location centerLoc = center != null ? center.location() : null;
            if (center != null && centerLoc != null) {
                final double minRange = config.getDouble("min-range", Double.MIN_VALUE);
                final double maxRange = config.getDouble("max-range", Double.MIN_VALUE);
                for (final World world : ess.getServer().getWorlds()) {
                    final String propPrefix = "locations." + world.getName() + ".";
                    config.setProperty(propPrefix + "center", centerLoc);

                    if (minRange != Double.MIN_VALUE) {
                        config.setProperty(propPrefix + "min-range", minRange);
                    }
                    if (maxRange != Double.MIN_VALUE) {
                        config.setProperty(propPrefix + "max-range", maxRange);
                    }
                }
            }
            config.removeProperty("center");

            // The marker below is a claim that tpr.yml now holds the converted locations, so the write has to answer
            // before it is stamped: blockingSave() only logs a refusal, which left the legacy keys in the file and the
            // conversion marked done, never to run again. An unstamped marker is safe because a second run finds no
            // top-level center to convert and writes the same file back.
            if (!config.writeNow("the converted random teleport config")) {
                return;
            }
        }

        doneFile.setProperty("updateRandomTeleport", true);
        doneFile.save();
        ess.getLogger().info("Done converting random teleport config.");
    }

    private void convertMailList() {
        if (doneFile.getBoolean("updateUsersMailList", false)) {
            return;
        }

        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists() || !userdataFolder.isDirectory()) {
            return;
        }
        final String[] names = listNamesOrNull(userdataFolder, ess);
        if (names == null) {
            return;
        }
        boolean written = true;
        for (final String fileName : names) {
            final File file = new File(userdataFolder, fileName);
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration config = new EssenceConfiguration(file);
            try {
                config.load();
                if (config.hasProperty("mail") && config.isList("mail")) {
                    final ArrayList<MailMessage> messages = new ArrayList<>();
                    for (String mailStr : Collections.synchronizedList(config.getList("mail", String.class))) {
                        if (mailStr == null) {
                            continue;
                        }
                        messages.add(new MailMessage(false, true, null, null, 0L, 0L, mailStr));
                    }

                    config.removeProperty("mail");
                    config.setExplicitList("mail", messages, new TypeToken<List<MailMessage>>() {}.getType());
                    // The marker below claims every user file now holds the converted list, so the write has to answer
                    // before it is stamped: blockingSave() only logs a refusal. A file left in the old format reads as
                    // an empty inbox, and an unstamped marker is safe because a second run finds no string list to
                    // convert in the files that did take and writes them back unchanged.
                    if (!config.writeNow("the converted mail list of " + file.getName())) {
                        written = false;
                    }
                }
            } catch (RuntimeException ex) {
                ess.getLogger().log(Level.INFO, "File: " + file);
                throw ex;
            }
        }
        if (!written) {
            return;
        }
        doneFile.setProperty("updateUsersMailList", true);
        doneFile.save();
        ess.getLogger().info("Done converting mail list.");
    }

    private void convertStupidCamelCaseUserdataKeys() {
        if (doneFile.getBoolean("updateUsersStupidLegacyPathNames", false)) {
            return;
        }

        ess.getLogger().info("Attempting to migrate legacy userdata keys to Configurate");

        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists() || !userdataFolder.isDirectory()) {
            return;
        }
        final String[] names = listNamesOrNull(userdataFolder, ess);
        if (names == null) {
            return;
        }

        boolean written = true;
        for (final String fileName : names) {
            final File file = new File(userdataFolder, fileName);
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration config = new EssenceConfiguration(file);
            try {
                config.load();

                boolean changed = false;
                if (config.hasProperty("muteReason")) {
                    final String reason = config.getString("muteReason", null);
                    config.removeProperty("muteReason");
                    config.setProperty("mute-reason", reason);
                    changed = true;
                }

                if (config.hasProperty("ipAddress")) {
                    final String ip = config.getString("ipAddress", null);
                    config.removeProperty("ipAddress");
                    config.setProperty("ip-address", ip);
                    changed = true;
                }

                if (config.hasProperty("lastAccountName")) {
                    final String lastAccountName = config.getString("lastAccountName", null);
                    config.removeProperty("lastAccountName");
                    config.setProperty("last-account-name", lastAccountName);
                    changed = true;
                }

                if (config.hasProperty("acceptingPay")) {
                    final boolean isPay = config.getBoolean("acceptingPay", true);
                    config.removeProperty("acceptingPay");
                    config.setProperty("accepting-pay", isPay);
                    changed = true;
                }
                // as in convertMailList: the marker says every file now holds the converted keys, so the write has to
                // answer first. A file that needed nothing is not rewritten at all, which is what makes the second run
                // after a refusal leave it exactly as it was.
                if (changed && !config.writeNow("the converted user file " + file.getName())) {
                    written = false;
                }
            } catch (final RuntimeException ex) {
                ess.getLogger().log(Level.INFO, "File: " + file);
                throw ex;
            }
        }
        if (!written) {
            return;
        }
        doneFile.setProperty("updateUsersStupidLegacyPathNames", true);
        doneFile.save();
        ess.getLogger().info("Done converting legacy userdata keys to Configurate.");
    }

    /**
     * This migration cleans up unused files left behind by the chaos resulting from Vault's questionable economy
     * integration, and upstream Essence' rushed and untested 1.7.10 UUID support.
     * Both of these have been fixed in Essence as of 2.18.x and 2.19.x respectively, but the leftover userdata
     * files can reach into the tens of thousands and can cause excessive memory and storage usage, so this migration
     * relocates these files to a backup folder to be removed by the server owner at a later date.
     * <p>
     * To quote JRoy, who suffered immensely while trying to debug and fix various related issues:
     * <p>
     * "Essence decided when adding its initial support for UUIDs, it wanted an implementation which would cause
     * eternal pain and suffering for any person who dared touch any of the code in the future. This code that was made
     * was so bad, it managed to somehow not maintain any actual UUID support for any external integrations/plugins.
     * Up until 2.19.0 and 2.18.0 respectively, our Vault integration and entire Economy system was entirely based off
     * username strings, and thanks to Vault being a flawed standard, for some reason exposes account create to third
     * party plugins rather than letting the implementation handle it. That doesn't seem like a huge problem at the
     * surface, but there was one small problem: whoever made the Vault integration for Essence suffered a stroke in
     * the process of creating it. The implementation for the createAccount method, regardless of whether it was an
     * actual player or an NPC account (which the Vault spec NEVER accounted for but plugins just have to guess when
     * to support them), it would always create an NPC account. This caused any plugin integrating with Vault, creating
     * NPC accounts for pretty much every single player on the server. It still, to this day, amazes me how nobody saw
     * this code and didn't die without rewriting it; Or how everybody simply didn't stop using this plugin because how
     * awful that godforsaken code was. Anyways, this upgrade does its best to delete NPC accounts created by the
     * horrible economy code, as any operation which loads all user data into memory will load all these NPC accounts
     * and spam the console with warnings."
     */
    private void purgeBrokenNpcAccounts() {
        if (doneFile.getBoolean("updatePurgeBrokenNpcAccounts", false)) {
            return;
        }

        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists() || !userdataFolder.isDirectory()) {
            return;
        }
        final File[] userFiles = listOrEmpty(userdataFolder);
        if (userFiles.length == 0) {
            return;
        }
        final File backupFolder = new File(ess.getDataFolder(), "userdata-npc-backup");
        if (backupFolder.exists()) {
            ess.getLogger().info("NPC backup folder already exists; skipping NPC purge.");
            ess.getLogger().info("To finish purging broken NPC accounts, rename the \"plugins/Essence/userdata-npc-backup\" folder and restart your server.");
            return;
        } else if (!backupFolder.mkdir()) {
            ess.getLogger().info("Skipping NPC purge due to error creating backup folder.");
            return;
        }

        ess.getLogger().info("#===========================================================================#");
        ess.getLogger().info(" Essence will now purge any NPC accounts which were incorrectly created.");
        ess.getLogger().info(" Only NPC accounts with the default starting balance will be deleted. If");
        ess.getLogger().info(" they turn out to be valid NPC accounts, they will be re-created as needed.");
        ess.getLogger().info(" Any files deleted here will be backed up to the ");
        ess.getLogger().info(" \"plugins/Essence/userdata-npc-backup\" folder. If you notice any files");
        ess.getLogger().info(" have been purged incorrectly, you should restore it from the backup and");
        ess.getLogger().info(" report it to us on GitHub:");
        ess.getLogger().info(" https://github.com/Unanimous-Inc/essence/issues/new/choose");
        ess.getLogger().info("");
        ess.getLogger().info(" NOTE: This is a one-time process and will take several minutes if you have");
        ess.getLogger().info(" a lot of userdata files! If you interrupt this process, Essence will");
        ess.getLogger().info(" skip the process until you rename or remove the backup folder.");
        ess.getLogger().info("#===========================================================================#");

        final int totalUserFiles = userFiles.length;
        ess.getLogger().info("Found ~" + totalUserFiles + " files under \"plugins/Essence/userdata\"...");

        final AtomicInteger movedAccounts = new AtomicInteger(0);
        final AtomicInteger totalAccounts = new AtomicInteger(0);

        // Less spammy feedback for greater userdata counts, eg 100 files -> 5 seconds, 1k -> 7s, 10k -> 9s, 100k -> 11s, 1m -> 14s
        final long feedbackInterval = Math.min(15, 1 + Math.round(2.1 * Math.log10(userFiles.length)));

        final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        final ScheduledFuture<?> feedbackTask = executor.scheduleWithFixedDelay(
                () -> ess.getLogger().info("Scanned " + totalAccounts.get() + "/" + totalUserFiles + " accounts; moved " + movedAccounts.get() + " accounts"),
                5, feedbackInterval, TimeUnit.SECONDS);

        for (final File file : userFiles) {
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration config = new EssenceConfiguration(file);
            try {
                totalAccounts.incrementAndGet();
                config.load();

                if (config.getKeys().size() > 4) {
                    continue;
                }

                if (!config.getBoolean("npc", false)) {
                    continue;
                }

                final BigDecimal money = config.getBigDecimal("money", null);
                if (money == null || money.compareTo(ess.getSettings().getStartingBalance()) != 0) {
                    continue;
                }

                if (config.getKeys().size() == 4 && !config.hasProperty("last-account-name") && config.hasProperty("mail")) {
                    continue;
                }

                try {
                    //noinspection UnstableApiUsage
                    Files.move(file, new File(backupFolder, file.getName()));
                    movedAccounts.incrementAndGet();
                } catch (IOException e) {
                    ess.getLogger().log(Level.SEVERE, "Error while moving NPC file", e);
                }
            } catch (final RuntimeException ex) {
                ess.getLogger().log(Level.INFO, "File: " + file);
                feedbackTask.cancel(false);
                executor.shutdown();
                throw ex;
            }
        }
        feedbackTask.cancel(false);
        executor.shutdown();
        doneFile.setProperty("updatePurgeBrokenNpcAccounts", true);
        doneFile.save();

        ess.getLogger().info("#===========================================================================#");
        ess.getLogger().info(" Essence has finished purging NPC accounts.");
        ess.getLogger().info("");
        ess.getLogger().info(" Deleted accounts: " + movedAccounts);
        ess.getLogger().info(" Total accounts processed: " + totalAccounts);
        ess.getLogger().info("");
        ess.getLogger().info(" Purged accounts have been backed up to");
        ess.getLogger().info(" \"plugins/Essence/userdata-npc-backup\", and can be restored from there");
        ess.getLogger().info(" if needed. Please report any files which have been incorrectly deleted");
        ess.getLogger().info(" to us on GitHub:");
        ess.getLogger().info(" https://github.com/Unanimous-Inc/essence/issues/new/choose");
        ess.getLogger().info("#===========================================================================#");
    }

    private void convertIgnoreList() {
        final Pattern pattern = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
        if (doneFile.getBoolean("updateUsersIgnoreListUUID", false)) {
            return;
        }

        ess.getLogger().info("Attempting to migrate ignore list to UUIDs");

        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists() || !userdataFolder.isDirectory()) {
            return;
        }
        final File[] userFiles = listOrEmpty(userdataFolder);

        for (final File file : userFiles) {
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration config = new EssenceConfiguration(file);
            try {
                config.load();
                if (config.hasProperty("ignore")) {
                    final List<String> migratedIgnores = new ArrayList<>();
                    for (final String name : Collections.synchronizedList(config.getList("ignore", String.class))) {
                        if (name == null) {
                            continue;
                        }
                        if (pattern.matcher(name.trim()).matches()) {
                            ess.getLogger().info("Detected already migrated ignore list!");
                            return;
                        }
                        final User user = ess.getOfflineUser(name);
                        if (user != null && user.getBase() != null) {
                            migratedIgnores.add(user.getBase().getUniqueId().toString());
                        }
                    }
                    config.removeProperty("ignore");
                    config.setProperty("ignore", migratedIgnores);
                    config.blockingSave();
                }
            } catch (final RuntimeException ex) {
                ess.getLogger().log(Level.INFO, "File: " + file);
                throw ex;
            }
        }
        doneFile.setProperty("updateUsersIgnoreListUUID", true);
        doneFile.save();
        ess.getLogger().info("Done converting ignore list.");
    }

    public void convertKits() {
        if (Essence.TESTING) {
            return;
        }

        final Kits kits = ess.getKits();
        final EssenceConfiguration config = kits.getRootConfig();
        if (doneFile.getBoolean("kitsyml", false)) {
            return;
        }

        ess.getLogger().info("Attempting to convert old kits in config.yml to new kits.yml");

        final CommentedConfigurationNode section = ess.getSettings().getKitSection();
        if (section == null) {
            ess.getLogger().info("No kits found to migrate.");
            return;
        }

        final Map<String, Object> legacyKits = ConfigurateUtil.getRawMap(section);

        for (final Map.Entry<String, Object> entry : legacyKits.entrySet()) {
            ess.getLogger().info("Converting " + entry.getKey());
            config.setRaw("kits." + entry.getKey(), entry.getValue());
        }

        config.save();
        doneFile.setProperty("kitsyml", true);
        doneFile.save();
        ess.getLogger().info("Done converting kits.");
    }

    private void moveMotdRulesToFile(final String name) {
        if (doneFile.getBoolean("move" + name + "ToFile", false)) {
            return;
        }
        try {
            final File file = new File(ess.getDataFolder(), name + ".txt");
            if (file.exists()) {
                return;
            }
            final File configFile = new File(ess.getDataFolder(), "config.yml");
            if (!configFile.exists()) {
                return;
            }
            final EssenceConfiguration conf = new EssenceConfiguration(configFile);
            conf.load();
            final List<String> lines = conf.getList(name, String.class);
            if (lines != null && !lines.isEmpty()) {
                if (!file.createNewFile()) {
                    throw new IOException("Failed to create file " + file);
                }
                final PrintWriter writer = new PrintWriter(file);

                for (final String line : lines) {
                    writer.println(line);
                }
                writer.close();
            }
            doneFile.setProperty("move" + name + "ToFile", true);
            doneFile.save();
        } catch (final IOException e) {
            ess.getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("upgradingFilesError")), e);
        }
    }

    private void removeLinesFromConfig(final File file, final String regex, final String info) throws Exception {
        boolean needUpdate = false;
        final BufferedReader bReader = new BufferedReader(new FileReader(file));
        final File tempFile = File.createTempFile("essenceupgrade", ".tmp.yml", ess.getDataFolder());
        final BufferedWriter bWriter = new BufferedWriter(new FileWriter(tempFile));
        do {
            final String line = bReader.readLine();
            if (line == null) {
                break;
            }
            if (line.matches(regex)) {
                if (!needUpdate && info != null) {
                    bWriter.write(info, 0, info.length());
                    bWriter.newLine();
                }
                needUpdate = true;
            } else {
                if (line.endsWith("\r\n")) {
                    bWriter.write(line, 0, line.length() - 2);
                } else if (line.endsWith("\r") || line.endsWith("\n")) {
                    bWriter.write(line, 0, line.length() - 1);
                } else {
                    bWriter.write(line, 0, line.length());
                }
                bWriter.newLine();
            }
        } while (true);
        bReader.close();
        bWriter.close();
        if (needUpdate) {
            if (!file.renameTo(new File(file.getParentFile(), file.getName().concat("." + System.currentTimeMillis() + ".upgradebackup")))) {
                throw new Exception(tlLiteral("configFileMoveError"));
            }
            if (!tempFile.renameTo(file)) {
                throw new Exception(tlLiteral("configFileRenameError"));
            }
        } else {
            tempFile.delete();
        }
    }

    private void updateUsersPowerToolsFormat() {
        if (doneFile.getBoolean("updateUsersPowerToolsFormat", false)) {
            return;
        }
        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists() || !userdataFolder.isDirectory()) {
            return;
        }
        final File[] userFiles = listOrEmpty(userdataFolder);

        for (final File file : userFiles) {
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration config = new EssenceConfiguration(file);
            try {
                config.load();
                if (config.hasProperty("powertools")) {
                    final Map<String, Object> powertools = ConfigurateUtil.getRawMap(config.getSection("powertools"));
                    if (powertools.isEmpty()) {
                        continue;
                    }
                    for (final Map.Entry<String, Object> entry : powertools.entrySet()) {
                        if (entry.getValue() instanceof String) {
                            final List<String> temp = new ArrayList<>();
                            temp.add((String) entry.getValue());
                            powertools.put(entry.getKey(), temp);
                        }
                    }
                    config.setRaw("powertools", powertools);
                    config.blockingSave();
                }
            } catch (final RuntimeException ex) {
                ess.getLogger().log(Level.INFO, "File: " + file);
                throw ex;
            }
        }
        doneFile.setProperty("updateUsersPowerToolsFormat", true);
        doneFile.save();
    }

    private void updateUsersHomesFormat() {
        if (doneFile.getBoolean("updateUsersHomesFormat", false)) {
            return;
        }
        final File userdataFolder = new File(ess.getDataFolder(), "userdata");
        if (!userdataFolder.exists() || !userdataFolder.isDirectory()) {
            return;
        }
        final File[] userFiles = listOrEmpty(userdataFolder);

        for (final File file : userFiles) {
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration config = new EssenceConfiguration(file);
            try {

                config.load();
                if (config.hasProperty("home") && config.hasProperty("home.default")) {
                    final String defworld = config.getString("home.default", null);
                    final Location defloc = getFakeLocation(config.getRootNode(), "home.worlds." + defworld);
                    if (defloc != null) {
                        config.setProperty("homes.home", defloc);
                    }

                    final Set<String> worlds = ConfigurateUtil.getKeys(config.getSection("home.worlds"));
                    Location loc;
                    String worldName;

                    if (worlds.isEmpty()) {
                        continue;
                    }
                    for (final String world : worlds) {
                        if (defworld.equalsIgnoreCase(world)) {
                            continue;
                        }
                        loc = getFakeLocation(config.getRootNode(), "home.worlds." + world);
                        if (loc == null) {
                            continue;
                        }
                        worldName = loc.getWorld().getName().toLowerCase(Locale.ENGLISH);
                        config.setProperty("homes." + worldName, loc);
                    }
                    config.removeProperty("home");
                    config.blockingSave();
                }

            } catch (final RuntimeException ex) {
                ess.getLogger().log(Level.INFO, "File: " + file);
                throw ex;
            }
        }
        doneFile.setProperty("updateUsersHomesFormat", true);
        doneFile.save();
    }

    private void sanitizeAllUserFilenames() {
        if (doneFile.getBoolean("sanitizeAllUserFilenames", false)) {
            return;
        }
        final File usersFolder = new File(ess.getDataFolder(), "userdata");
        if (!usersFolder.exists()) {
            return;
        }
        final File[] listOfFiles = listOrEmpty(usersFolder);
        for (final File listOfFile : listOfFiles) {
            final String filename = listOfFile.getName();
            if (!listOfFile.isFile() || !filename.endsWith(".yml")) {
                continue;
            }
            final String sanitizedFilename = StringUtil.sanitizeFileName(filename.substring(0, filename.length() - 4)) + ".yml";
            if (sanitizedFilename.equals(filename)) {
                continue;
            }
            final File tmpFile = new File(listOfFile.getParentFile(), sanitizedFilename + ".tmp");
            final File newFile = new File(listOfFile.getParentFile(), sanitizedFilename);
            if (!listOfFile.renameTo(tmpFile)) {
                ess.getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("userdataMoveError", filename, sanitizedFilename)));
                continue;
            }
            if (newFile.exists()) {
                ess.getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("duplicatedUserdata", filename, sanitizedFilename)));
                continue;
            }
            if (!tmpFile.renameTo(newFile)) {
                ess.getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("userdataMoveBackError", sanitizedFilename, sanitizedFilename)));
            }
        }
        doneFile.setProperty("sanitizeAllUserFilenames", true);
        doneFile.save();
    }

    private World getFakeWorld(final String name) {
        final File bukkitDirectory = ess.getDataFolder().getParentFile().getParentFile();
        final File worldDirectory = new File(bukkitDirectory, name);
        if (worldDirectory.exists() && worldDirectory.isDirectory()) {
            return new FakeWorld(worldDirectory.getName(), World.Environment.NORMAL);
        }
        return null;
    }

    private Location getFakeLocation(final CommentedConfigurationNode config, final String path) {
        final String worldName = config.getString((path != null ? path + "." : "") + "world");
        if (worldName == null || worldName.isEmpty()) {
            return null;
        }
        final World world = getFakeWorld(worldName);
        if (world == null) {
            return null;
        }
        return new Location(world, config.node("x").getDouble(0), config.node("y").getDouble(0),
                config.node("z").getDouble(0), config.node("yaw").getFloat(0), config.node("pitch").getFloat(0));
    }

    private void deleteOldItemsCsv() {
        if (doneFile.getBoolean("deleteOldItemsCsv", false)) {
            return;
        }
        final File file = new File(ess.getDataFolder(), "items.csv");
        if (file.exists()) {
            try {
                final Set<BigInteger> oldconfigs = new HashSet<>();
                oldconfigs.add(new BigInteger("66ec40b09ac167079f558d1099e39f10", 16)); // sep 1
                oldconfigs.add(new BigInteger("34284de1ead43b0bee2aae85e75c041d", 16)); // crlf
                oldconfigs.add(new BigInteger("c33bc9b8ee003861611bbc2f48eb6f4f", 16)); // jul 24
                oldconfigs.add(new BigInteger("6ff17925430735129fc2a02f830c1daa", 16)); // crlf

                final MessageDigest digest = ManagedFile.getDigest();
                final BufferedInputStream bis = new BufferedInputStream(new FileInputStream(file));
                final byte[] buffer = new byte[1024];
                try (final DigestInputStream dis = new DigestInputStream(bis, digest)) {
                    while (dis.read(buffer) != -1) {
                    }
                }

                final BigInteger hash = new BigInteger(1, digest.digest());
                if (oldconfigs.contains(hash) && !file.delete()) {
                    throw new IOException("Could not delete file " + file);
                }
                doneFile.setProperty("deleteOldItemsCsv", true);
                doneFile.save();
            } catch (final IOException ex) {
                ess.getLogger().log(Level.SEVERE, ex.getMessage(), ex);
            }
        }
    }

    private void updateSpawnsToNewSpawnsConfig() {
        if (doneFile.getBoolean("updateSpawnsToNewSpawnsConfig", false)) {
            return;
        }
        final File configFile = new File(ess.getDataFolder(), "spawn.yml");
        if (configFile.exists()) {

            final EssenceConfiguration config = new EssenceConfiguration(configFile);
            try {
                config.load();
                if (!config.hasProperty("spawns")) {
                    for (final Map.Entry<String, CommentedConfigurationNode> entry : config.getMap().entrySet()) {
                        final Location loc = getFakeLocation(entry.getValue(), entry.getKey());
                        config.setProperty(entry.getKey(), loc);
                    }
                    if (!configFile.renameTo(new File(ess.getDataFolder(), "spawn.yml.old"))) {
                        throw new Exception(tlLiteral("fileRenameError", "spawn.yml"));
                    }
                    config.blockingSave();
                }
            } catch (final Exception ex) {
                ess.getLogger().log(Level.SEVERE, ex.getMessage(), ex);
            }
        }
        doneFile.setProperty("updateSpawnsToNewSpawnsConfig", true);
        doneFile.save();
    }

    private void updateJailsToNewJailsConfig() {
        if (doneFile.getBoolean("updateJailsToNewJailsConfig", false)) {
            return;
        }
        final File configFile = new File(ess.getDataFolder(), "jail.yml");
        if (configFile.exists()) {

            final EssenceConfiguration config = new EssenceConfiguration(configFile);
            try {
                config.load();
                if (!config.hasProperty("jails")) {
                    for (final Map.Entry<String, CommentedConfigurationNode> entry : config.getMap().entrySet()) {
                        final Location loc = getFakeLocation(entry.getValue(), entry.getKey());
                        config.setProperty(entry.getKey(), loc);
                    }
                    if (!configFile.renameTo(new File(ess.getDataFolder(), "jail.yml.old"))) {
                        throw new Exception(tlLiteral("fileRenameError", "jail.yml"));
                    }
                    config.blockingSave();
                }
            } catch (final Exception ex) {
                ess.getLogger().log(Level.SEVERE, ex.getMessage(), ex);
            }
        }
        doneFile.setProperty("updateJailsToNewJailsConfig", true);
        doneFile.save();
    }

    private void warnMetrics() {
        if (doneFile.getBoolean("warnMetrics", false)) {
            return;
        }
        doneFile.setProperty("warnMetrics", true);
        doneFile.save();
    }

    private void uuidFileChange() {
        if (doneFile.getBoolean("uuidFileChange", false)) {
            return;
        }

        final Boolean ignoreUFCache = doneFile.getBoolean("ignore-userfiles-cache", false);

        final File userdir = new File(ess.getDataFolder(), "userdata");
        if (!userdir.exists()) {
            return;
        }

        final String[] files = listNamesOrNull(userdir, ess);
        if (files == null) {
            return;
        }

        int countFiles = 0;
        int countReqFiles = 0;
        for (final String string : files) {
            if (!string.endsWith(".yml") || string.length() < 5) {
                continue;
            }

            countFiles++;

            final String name = string.substring(0, string.length() - 4);
            UUID uuid = null;

            try {
                uuid = UUID.fromString(name);
            } catch (final IllegalArgumentException ex) {
                countReqFiles++;
            }

            if (countFiles > 100) {
                break;
            }
        }

        if (countReqFiles < 1) {
            return;
        }

        ess.getLogger().info("#### Starting Essence UUID userdata conversion in a few seconds. ####");
        ess.getLogger().info("We recommend you take a backup of your server before upgrading from the old username system.");

        try {
            Thread.sleep(15000);
        } catch (final InterruptedException ex) {
            // NOOP
        }

        uuidFileConvert(ess, ignoreUFCache);

        doneFile.setProperty("uuidFileChange", true);
        doneFile.save();
    }

    private void banFormatChange() {
        if (doneFile.getBoolean("banFormatChange", false)) {
            return;
        }

        ess.getLogger().info("Starting Essence ban format conversion");

        final File userdir = new File(ess.getDataFolder(), "userdata");
        if (!userdir.exists()) {
            return;
        }

        final String[] files = listNamesOrNull(userdir, ess);
        if (files == null) {
            return;
        }

        int countFiles = 0;

        ess.getLogger().info("Found " + files.length + " files to convert...");

        for (final String string : files) {
            if (!string.endsWith(".yml") || string.length() < 5) {
                continue;
            }

            final int showProgress = countFiles % 250;

            if (showProgress == 0) {
                ess.getLogger().info("Converted " + countFiles + "/" + files.length);
            }

            countFiles++;
            final File pFile = new File(userdir, string);
            final EssenceConfiguration conf = new EssenceConfiguration(pFile);
            conf.load();

            final String banReason;
            long banTimeout;

            if (conf.hasProperty("ban.reason")) {
                banReason = conf.getString("ban.reason", null);
            } else {
                banReason = null;
            }

            final String playerName = conf.getString("lastAccountName", null);
            if (playerName != null && playerName.length() > 1 && banReason != null && banReason.length() > 1) {
                try {
                    if (conf.hasProperty("ban.timeout")) {
                        banTimeout = Long.parseLong(conf.getString("ban.timeout", null));
                    } else {
                        banTimeout = 0L;
                    }
                } catch (final NumberFormatException n) {
                    banTimeout = 0L;
                }

                if (BanLookup.isBanned(ess, playerName)) {
                    updateBan(playerName, banReason, banTimeout);
                }
            }
            conf.removeProperty("ban");
            conf.save();
        }

        doneFile.setProperty("banFormatChange", true);
        doneFile.save();
        ess.getLogger().info("Ban format update complete.");
    }

    private void updateBan(final String playerName, final String banReason, final Long banTimeout) {
        Bukkit.getBanList(BanList.Type.NAME).addBan(playerName, banReason, banTimeout == 0 ? null : new Date(banTimeout), Console.NAME);
    }

    private void generateUidCache() {
        if (doneFile.getBoolean("newUidCacheBuilt", false)) {
            return;
        }

        final File usermapFile = new File(ess.getDataFolder(), "usermap.bin");
        final File uidsFile = new File(ess.getDataFolder(), "uuids.bin");
        final File userdataFolder = new File(ess.getDataFolder(), "userdata");

        if (!userdataFolder.isDirectory() || usermapFile.exists() || uidsFile.exists()) {
            ess.getLogger().warning("Missing userdata folder, aborting");
            doneFile.setProperty("newUidCacheBuilt", true);
            doneFile.save();
            return;
        }

        try {
            if (!usermapFile.createNewFile() || !uidsFile.createNewFile()) {
                ess.getLogger().warning("Couldn't create usermap.bin or uuids.bin, aborting");
                return;
            }

            final Map<UUID, Long> uuids = new HashMap<>();
            final Map<String, UUID> nameToUuidMap = new HashMap<>();

            final File[] files = userdataFolder.listFiles(YML_FILTER);
            if (files != null) {
                for (final File file : files) {
                    try {
                        final String fileName = file.getName();
                        final UUID uuid = UUID.fromString(fileName.substring(0, fileName.length() - 4));
                        final EssenceConfiguration config = new EssenceConfiguration(file);
                        config.load();
                        String name = config.getString("last-account-name", null);
                        name = ess.getSettings().isSafeUsermap() ? StringUtil.safeString(name) : name;
                        final long time = config.getLong("timestamps.logout", 0L);

                        if (name != null) {
                            if (nameToUuidMap.containsKey(name)) {
                                final UUID oldUuid = nameToUuidMap.get(name);
                                if (oldUuid.version() < uuid.version() || oldUuid.version() == uuid.version() && uuids.get(oldUuid) < time) {
                                    ess.getLogger().warning("New UUID found for " + name + ": " + uuid + " (old: " + oldUuid + "). Replacing.");
                                    uuids.remove(oldUuid);
                                } else {
                                    ess.getLogger().warning("Found UUID for " + name + ": " + uuid + " (old: " + oldUuid + "). Skipping.");
                                    continue;
                                }
                            }

                            uuids.put(uuid, time);
                            nameToUuidMap.put(name, uuid);
                        }
                    } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
                    }
                }
            }

            if (!nameToUuidMap.isEmpty()) {
                ModernUUIDCache.writeNameUuidMap(usermapFile, nameToUuidMap);
            }

            if (!uuids.isEmpty()) {
                ModernUUIDCache.writeUuidCache(uidsFile, uuids.keySet());
            }

            doneFile.setProperty("newUidCacheBuilt", true);
            doneFile.save();
        } catch (final IOException e) {
            ess.getLogger().log(Level.SEVERE, "Error while generating initial uuids/names cache", e);
        }
    }

    public void upgradeLang() {
        if (doneFile.getBoolean("updateLegacyToAdventure", false)) {
            return;
        }

        ess.getLogger().log(Level.WARNING, "Beginning Adventure locale file conversion.");

        try {
            final File dataFolder = ess.getDataFolder();
            if (!dataFolder.exists() || !dataFolder.isDirectory()) {
                return;
            }

            final File backDir = new File(dataFolder, "msg-backups-" + System.currentTimeMillis());
            if (backDir.exists() || !backDir.mkdir()) {
                ess.getLogger().log(Level.SEVERE, "Unable to make msg-backups dir?!");
                return;
            }

            final File messagesDir = new File(dataFolder, "messages");
            //noinspection ResultOfMethodCallIgnored
            messagesDir.mkdir();

            final File[] files = dataFolder.listFiles();
            boolean isThereAtLeastOneBackup = false;
            if (files != null) {
                for (final File file : files) {
                    if (file.getName().endsWith(".properties")) {
                        final File newFile = new File(messagesDir, file.getName());
                        final File backup = new File(backDir, file.getName());
                        Files.move(file, backup);
                        isThereAtLeastOneBackup = true;
                        final OrderedProperties properties = new OrderedProperties();
                        properties.load(Files.newReader(backup, Charsets.UTF_8));
                        for (final String key : properties.stringPropertyNames()) {
                            final String value = properties.getProperty(key);
                            properties.setProperty(key, ess.getAdventureFacet().legacyToMini(ess.getAdventureFacet().escapeTags(value), true));
                        }
                        properties.store(Files.newWriter(newFile, Charsets.UTF_8), null);
                    }
                }
            }

            if (!isThereAtLeastOneBackup) {
                backDir.delete();
            }

            doneFile.setProperty("updateLegacyToAdventure", true);
            doneFile.save();
        } catch (final Throwable e) {
            ess.getLogger().log(Level.SEVERE, "Error while upgrading custom locales", e);
        }
    }

    public void beforeSettings() {
        if (Essence.TESTING) {
            return;
        }

        if (!ess.getDataFolder().exists()) {
            ess.getDataFolder().mkdirs();
        }
        moveMotdRulesToFile("motd");
        moveMotdRulesToFile("rules");
    }

    public void preModules() {
        if (Essence.TESTING) {
            return;
        }
        generateUidCache();
    }

    /**
     * Writes {@code worlds.yml} for a server that has never had one, naming the world this server already spawns in
     * as its default and listing no world of its own.
     *
     * <p>That is what makes the upgrade invisible: the default world is the one spawn resolution already lands in, so
     * a server that never opens the file keeps every behaviour it had, and every world stays unlisted, which means
     * nothing changes anything about it. A file an operator already has is never written over.</p>
     */
    public void seedWorldsYml() {
        if (Essence.TESTING) {
            return;
        }
        final String defaultWorld = this.spawnWorldName();
        if (!seedWorldsYmlOnce(ess.getDataFolder(), this.doneFile, defaultWorld)) {
            return;
        }
        ess.getLogger().log(Level.INFO, "Created " + new File(ess.getDataFolder(), Worlds.FILE_NAME)
                + " with " + (defaultWorld == null ? "no default world" : "default-world '" + defaultWorld + "'")
                + " and no world entry: nothing about this server changes until the file is edited.");
    }

    /**
     * The seeding step itself, separated from the plugin so the decision it makes - write once, never over an existing
     * file - can be exercised without a running server.
     *
     * @param dataFolder the plugin's data folder, which holds {@code worlds.yml}
     * @param doneFile the upgrade markers, which gain {@code worlds-yml-seeded}
     * @param defaultWorldName the world to record as the default, or null to record none
     * @return true when the file was written by this call
     */
    static boolean seedWorldsYmlOnce(final File dataFolder, final EssenceConfiguration doneFile,
                                     final String defaultWorldName) {
        if (doneFile.getBoolean("worlds-yml-seeded", false)) {
            return false;
        }
        final File file = new File(dataFolder, Worlds.FILE_NAME);
        if (!file.exists()) {
            try {
                Worlds.seed(file, defaultWorldName);
            } catch (final IOException failed) {
                // Left unmarked on purpose: the next start tries again rather than leaving the server with no file and
                // a marker that says it has one.
                Essence.getWrappedLogger().log(Level.WARNING, "Could not write " + file + ", so essence manages no "
                        + "world and no default world is set: " + failed.getMessage());
                return false;
            }
        }
        doneFile.setProperty("worlds-yml-seeded", true);
        doneFile.save();
        return file.exists();
    }

    /**
     * The world this server already sends players to at spawn, which is what {@code worlds.yml} records as its default
     * so that writing the file changes nothing: the world the warp named {@code spawn} points at, else the first
     * normal world, else nothing at all.
     *
     * @return the world name, or null when the server has neither
     */
    private String spawnWorldName() {
        final String warpWorld = ess.getWarps().getWarpWorld(SpawnLocations.DEFAULT_WARP);
        if (warpWorld != null && !warpWorld.isEmpty()) {
            return warpWorld;
        }
        for (final World world : ess.getServer().getWorlds()) {
            if (world.getEnvironment() == World.Environment.NORMAL) {
                return world.getName();
            }
        }
        return null;
    }

    public void afterSettings() {
        if (Essence.TESTING) {
            return;
        }

        sanitizeAllUserFilenames();
        updateUsersPowerToolsFormat();
        updateUsersHomesFormat();
        deleteOldItemsCsv();
        updateSpawnsToNewSpawnsConfig();
        updateJailsToNewJailsConfig();
        uuidFileChange();
        banFormatChange();
        warnMetrics();
        convertIgnoreList();
        convertStupidCamelCaseUserdataKeys();
        convertMailList();
        purgeBrokenNpcAccounts();
        updateRandomTeleport();
    }
}
