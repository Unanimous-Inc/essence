/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.migration;

import dev.essence.core.Essence;
import dev.essence.core.IEssence;
import dev.essence.core.Jails;
import dev.essence.core.api.IWarps;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.core.Kits;
import dev.essence.core.Settings;
import dev.essence.core.Warps;
import dev.essence.core.Worth;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.config.holders.UserConfigHolder;
import dev.essence.core.userstorage.ModernUserMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.logging.Level;

/**
 * Imports an EssentialsX data folder into the folder this plugin serves, and says what it could not carry over.
 *
 * <p>Essence is a rebrand of EssentialsX 2.x, so the stores are the same files: {@code userdata/<uuid>.yml},
 * {@code warps/<name>.yml}, {@code kits.yml}, {@code jail.yml}, {@code worth.yml} and {@code config.yml}, written by
 * the same configuration readers and holding the same keys. {@code spawn.yml} is the one that is not the same file
 * here - this build serves a spawn as a warp - so its groups are translated rather than copied. What changed is the folder the plugin is handed
 * ({@code plugins/Essence} instead of {@code plugins/Essentials}), so an operator's data does not arrive on its own and
 * the README asks them to copy it by hand. A hand copy is where an install loses a kit, overwrites a newer config with
 * yesterday's, or silently keeps half a userdata folder - and nothing tells the operator which of those happened.</p>
 *
 * <p>This reads the source folder and merges it into the running stores instead of replacing them: a value the
 * operator already changed in Essence is kept and reported rather than overwritten, a record that already matches the
 * source is left byte-identical, and every value with no home in Essence is named in the report instead of being
 * dropped. A dry run walks the same code with every write suppressed, so its counts are the counts the real run
 * produces.</p>
 *
 * <p>The stores judge the import: kits are validated by {@link Kits#problemsIn(CommentedConfigurationNode)}, warp files
 * by the same reader {@link Warps#reloadConfig()} uses, jails by {@link Jails#reloadConfig()}, and a user file by the
 * {@link UserConfigHolder} that builds a player's record. A record the store would refuse is refused here with the
 * reason the store gives, instead of being written and lost on the next start.</p>
 */
public final class EssentialsMigration {

    /** The folders a run reads, named in the report the way an operator knows them. */
    public enum Subsystem {
        CONFIG("config.yml"),
        KITS("kits"),
        WARPS("warps"),
        JAILS("jails"),
        SPAWNS("spawn.yml"),
        WORTH("worth"),
        PLAYERS("userdata"),
        TEXT("text"),
        ITEMS("items.csv");

        private final String label;

        Subsystem(final String label) {
            this.label = label;
        }

        public String label() {
            return this.label;
        }
    }

    /** What one run did to one subsystem. */
    public static final class Counts {
        private int created;
        private int updated;
        private int unchanged;
        private int refused;

        public int created() {
            return this.created;
        }

        public int updated() {
            return this.updated;
        }

        public int unchanged() {
            return this.unchanged;
        }

        public int refused() {
            return this.refused;
        }

        private void createdOnce() {
            this.created++;
        }

        private void updatedOnce() {
            this.updated++;
        }

        private void unchangedOnce() {
            this.unchanged++;
        }

        private void refusedOnce() {
            this.refused++;
        }
    }

    /** One value the run could not carry over, with the reason it gave. */
    public static final class Refusal {
        private final Subsystem subsystem;
        private final String path;
        private final String value;
        private final String reason;

        Refusal(final Subsystem subsystem, final String path, final String value, final String reason) {
            this.subsystem = subsystem;
            this.path = path;
            this.value = value;
            this.reason = reason;
        }

        public Subsystem subsystem() {
            return this.subsystem;
        }

        public String path() {
            return this.path;
        }

        public String value() {
            return this.value;
        }

        public String reason() {
            return this.reason;
        }

        /** The line the report file and the console carry. */
        public String line() {
            final String held = this.value == null || this.value.isEmpty() ? "" : " = " + this.value;
            return this.subsystem.label() + "  " + this.path + held + "  - " + this.reason;
        }
    }

    /** Everything one run learned, whether or not it was allowed to write. */
    public static final class Report {
        private final File source;
        private final boolean dryRun;
        private final Map<Subsystem, Counts> counts = new EnumMap<>(Subsystem.class);
        private final List<Refusal> refusals = new ArrayList<>();
        private int backedUp;
        private File backupFolder;
        private File reportFile;

        Report(final File source, final boolean dryRun) {
            this.source = source;
            this.dryRun = dryRun;
        }

        public File source() {
            return this.source;
        }

        public boolean dryRun() {
            return this.dryRun;
        }

        public Counts counts(final Subsystem subsystem) {
            return this.counts.computeIfAbsent(subsystem, key -> new Counts());
        }

        public List<Refusal> refusals() {
            return this.refusals;
        }

        public int backedUp() {
            return this.backedUp;
        }

        public File backupFolder() {
            return this.backupFolder;
        }

        public File reportFile() {
            return this.reportFile;
        }

        /** True when the run wrote nothing, which a second run must also be able to say. */
        public boolean changedNothing() {
            for (final Counts held : this.counts.values()) {
                if (held.created() > 0 || held.updated() > 0) {
                    return false;
                }
            }
            return true;
        }

        private void refuse(final Subsystem subsystem, final String path, final Object value, final String reason) {
            this.counts(subsystem).refusedOnce();
            this.refusals.add(new Refusal(subsystem, path, value == null ? null : String.valueOf(value), reason));
        }
    }

    /** The pages this build reads as text: {@code /motd}, {@code /rules}, {@code /help}, {@code /book} and sign info. */
    private static final Set<String> TEXT_READERS = new HashSet<>(Arrays.asList("motd", "rules", "help", "book",
            "info"));

    /** The warp {@code SpawnLocations} falls back to, and so the one EssentialsX's {@code default} group becomes. */
    private static final String DEFAULT_SPAWN_WARP = "spawn";

    private static final String NOT_A_FOLDER = "it is not a folder";
    private static final String NO_CONFIG = "it has no config.yml";
    private static final String IS_ESSENCE = "its config.yml is an Essence config, not an EssentialsX one";
    private static final String NO_ESSENTIALSX_SETTINGS = "its config.yml holds no EssentialsX settings";

    private final IEssence ess;

    public EssentialsMigration(final IEssence ess) {
        this.ess = ess;
    }

    /**
     * Answers why a folder cannot be read as an EssentialsX install, or null when it can.
     *
     * <p>The distinction that matters is the one the operator cannot see: Essence and EssentialsX write the same
     * config keys, so a folder is told apart by what only one of them has. Essence writes the {@code selectors},
     * {@code metrics}, {@code sentry} and {@code watched-config-files} sections; EssentialsX writes
     * {@code nickname-prefix} and {@code ops-name-color} and none of those. A folder that is neither is refused rather
     * than merged as empty.</p>
     *
     * @param folder the folder named on the command line
     * @return the reason it cannot be imported, or null when it can
     */
    public static String whyNotEssentials(final File folder) {
        if (!folder.isDirectory()) {
            return NOT_A_FOLDER;
        }
        final File config = new File(folder, "config.yml");
        if (!config.isFile()) {
            return NO_CONFIG;
        }
        final EssenceConfiguration parsed = new EssenceConfiguration(config);
        parsed.load();
        final CommentedConfigurationNode root = parsed.getRootNode();
        if (!root.node("selectors").virtual() || !root.node("sentry").virtual()) {
            return IS_ESSENCE;
        }
        if (root.node("nickname-prefix").virtual() && root.node("ops-name-color").virtual()) {
            return NO_ESSENTIALSX_SETTINGS;
        }
        return null;
    }

    /**
     * Reads the source folder and merges it into this plugin's stores.
     *
     * @param source the EssentialsX data folder
     * @param dryRun true to count every change without writing any of them
     * @return what the run found and, on a real run, wrote
     */
    public Report run(final File source, final boolean dryRun) {
        final Report report = new Report(source, dryRun);
        if (!dryRun) {
            this.prepareBackups(report);
        }
        this.importConfig(report, source);
        this.importKits(report, source);
        this.importWarps(report, source);
        this.importSpawns(report, source);
        this.importJails(report, source);
        this.importWorth(report, source);
        this.importPlayers(report, source);
        this.importText(report, source);
        this.importItems(report, source);
        if (!dryRun) {
            this.writeReportFile(report);
        }
        return report;
    }

    /** Opens the folder this run keeps a copy of every file it overwrites in, once, and only when it overwrites. */
    private void prepareBackups(final Report report) {
        final File parent = new File(this.ess.getDataFolder(), "migration-backups");
        final File folder = new File(parent, Long.toString(System.currentTimeMillis(), 36));
        if (folder.isDirectory() || folder.mkdirs()) {
            report.backupFolder = folder;
        } else {
            Essence.getWrappedLogger().log(Level.WARNING, "Could not create " + folder
                    + ", so an import that overwrites a file will refuse instead of writing without a copy");
        }
    }

    /**
     * Copies a file this run is about to overwrite into the backup folder, keeping its place under the data folder.
     *
     * @param report the run
     * @param target the file about to be written
     * @param relative the path the copy is kept under, relative to the data folder
     * @return true when a copy was needed and is now held, or when the file does not exist yet
     */
    private boolean heldCopy(final Report report, final File target, final String relative) {
        if (!target.isFile()) {
            return true;
        }
        if (report.backupFolder == null) {
            return false;
        }
        final File copy = new File(report.backupFolder, relative);
        final File parent = copy.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return false;
        }
        try {
            Files.copy(target.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            report.backedUp++;
            return true;
        } catch (final IOException failed) {
            Essence.getWrappedLogger().log(Level.WARNING, "Could not back up " + target + " before overwriting it", failed);
            return false;
        }
    }

    private void importConfig(final Report report, final File source) {
        final File sourceFile = new File(source, "config.yml");
        if (!sourceFile.isFile()) {
            report.refuse(Subsystem.CONFIG, "config.yml", null, "the source folder holds no config.yml");
            return;
        }
        final EssenceConfiguration from = new EssenceConfiguration(sourceFile);
        from.load();
        final ConfigProblem problem = from.getParseProblem();
        if (problem != null) {
            report.refuse(Subsystem.CONFIG, "config.yml", null, problem.describe());
            return;
        }
        final CommentedConfigurationNode defaults = bundledResource("/config.yml");
        if (defaults == null) {
            report.refuse(Subsystem.CONFIG, "config.yml", null, "this build carries no default config.yml to measure a setting against");
            return;
        }
        final Settings settings = (Settings) this.ess.getSettings();
        final EssenceConfiguration target = settings.getConfig();
        final Map<String, Object> leaves = new LinkedHashMap<>();
        collectLeaves(from.getRootNode(), "", leaves);

        boolean written = false;
        for (final Map.Entry<String, Object> entry : leaves.entrySet()) {
            final String path = entry.getKey();
            final Object value = entry.getValue();
            final CommentedConfigurationNode known = nodeAt(defaults, path);
            if (known == null || known.virtual()) {
                report.refuse(Subsystem.CONFIG, path, value, "Essence has no setting of that name, so nothing reads it here");
                continue;
            }
            final CommentedConfigurationNode current = nodeAt(target.getRootNode(), path);
            if (current == null || current.virtual() || current.raw() == null) {
                // A dry run counts the change and leaves the running node alone: the settings this server is serving
                // are a value an operator reads back, and a dry run that moved one would have changed the server it
                // promised not to touch.
                if (!report.dryRun()) {
                    target.setRaw(path, value);
                }
                report.counts(Subsystem.CONFIG).createdOnce();
                written = true;
            } else if (sameValue(current.raw(), value)) {
                report.counts(Subsystem.CONFIG).unchangedOnce();
            } else if (sameValue(current.raw(), known.raw())) {
                if (!report.dryRun()) {
                    target.setRaw(path, value);
                }
                report.counts(Subsystem.CONFIG).updatedOnce();
                written = true;
            } else {
                report.refuse(Subsystem.CONFIG, path, value, "Essence is already set to '" + current.raw()
                        + "', which is not the default, so this import leaves it alone");
            }
        }
        if (written && !report.dryRun()) {
            if (!this.heldCopy(report, target.getFile(), "config.yml")) {
                report.refuse(Subsystem.CONFIG, "config.yml", null, "the file could not be backed up before overwriting it");
                return;
            }
            try {
                target.writeNow();
            } catch (final ConfigurateException refused) {
                report.counts(Subsystem.CONFIG).refusedOnce();
                report.refusals().add(new Refusal(Subsystem.CONFIG, "config.yml", null,
                        "the file could not be written: " + refused.getMessage()));
            }
        }
    }

    private void importKits(final Report report, final File source) {
        final Kits kits = (Kits) this.ess.getKits();
        final List<File> sources = new ArrayList<>();
        final File rootFile = new File(source, "kits.yml");
        if (rootFile.isFile()) {
            sources.add(rootFile);
        }
        final File folder = new File(source, "kits");
        final File[] named = folder.isDirectory() ? folder.listFiles() : null;
        if (named != null) {
            for (final File file : named) {
                if (file.isFile() && file.getName().endsWith(".yml")) {
                    sources.add(file);
                }
            }
        }
        final EssenceConfiguration target = kits.getRootConfig();
        boolean written = false;
        for (final File file : sources) {
            final EssenceConfiguration from = new EssenceConfiguration(file);
            from.load();
            final ConfigProblem problem = from.getParseProblem();
            if (problem != null) {
                report.refuse(Subsystem.KITS, file.getName(), null, problem.describe());
                continue;
            }
            final CommentedConfigurationNode section = from.getRootNode().node("kits");
            final Set<String> unusable = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (final ConfigProblem refused : kits.problemsIn(from.getRootNode())) {
                unusable.add(firstTwoSegments(refused.key()));
            }
            for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : section.childrenMap().entrySet()) {
                final String name = String.valueOf(entry.getKey());
                final Object value = entry.getValue().raw();
                if (value == null) {
                    report.refuse(Subsystem.KITS, name, null, "the kit holds no settings");
                    continue;
                }
                if (unusable.contains("kits." + name)) {
                    report.refuse(Subsystem.KITS, name, value, "Essence would not read this kit; ask for the same shape its own kits.yml documents");
                    continue;
                }
                final String existing = existingKitName(kits, name);
                if (existing == null) {
                    if (!report.dryRun()) {
                        target.setRaw("kits." + name, value);
                    }
                    report.counts(Subsystem.KITS).createdOnce();
                    written = true;
                    continue;
                }
                final Map<String, Object> held = kits.getKit(existing);
                if (sameValue(held, value)) {
                    report.counts(Subsystem.KITS).unchangedOnce();
                } else {
                    report.refuse(Subsystem.KITS, name, value, "Essence already has a kit named '" + existing + "' that differs");
                }
            }
        }
        if (written && !report.dryRun()) {
            if (!this.heldCopy(report, target.getFile(), "kits.yml")) {
                report.refuse(Subsystem.KITS, "kits.yml", null, "the file could not be backed up before overwriting it");
                return;
            }
            try {
                target.writeNow();
                kits.reloadConfig();
            } catch (final ConfigurateException refused) {
                report.refuse(Subsystem.KITS, "kits.yml", null, "the file could not be written: " + refused.getMessage());
            }
        }
    }

    private void importWarps(final Report report, final File source) {
        final File folder = new File(source, "warps");
        final File[] files = folder.isDirectory() ? folder.listFiles() : null;
        if (files == null) {
            return;
        }
        final File targetFolder = new File(this.ess.getDataFolder(), "warps");
        boolean written = false;
        for (final File file : files) {
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration from = new EssenceConfiguration(file);
            from.load();
            final ConfigProblem problem = from.getParseProblem();
            if (problem != null) {
                report.refuse(Subsystem.WARPS, file.getName(), null, problem.describe());
                continue;
            }
            final CommentedConfigurationNode root = from.getRootNode();
            final String name = root.node("name").getString("");
            final String world = root.node("world").getString("");
            if (name == null || name.isEmpty()) {
                report.refuse(Subsystem.WARPS, file.getName(), null, "the file records no warp name");
                continue;
            }
            if (world == null || world.isEmpty()) {
                report.refuse(Subsystem.WARPS, name, null, "the file records no world");
                continue;
            }
            final File target = new File(targetFolder, file.getName());
            if (target.isFile()) {
                final EssenceConfiguration held = new EssenceConfiguration(target);
                held.load();
                if (sameValue(held.getRootNode().raw(), root.raw())) {
                    report.counts(Subsystem.WARPS).unchangedOnce();
                } else {
                    report.refuse(Subsystem.WARPS, name, null, "Essence already has a warp of that name that differs");
                }
                continue;
            }
            report.counts(Subsystem.WARPS).createdOnce();
            if (report.dryRun()) {
                continue;
            }
            if (!targetFolder.isDirectory() && !targetFolder.mkdirs()) {
                report.refuse(Subsystem.WARPS, name, null, "the warps folder could not be created");
                continue;
            }
            try {
                Files.copy(file.toPath(), target.toPath());
                written = true;
            } catch (final IOException failed) {
                report.refuse(Subsystem.WARPS, name, null, "the file could not be written: " + failed.getMessage());
            }
        }
        if (written) {
            ((Warps) this.ess.getWarps()).reloadConfig();
        }
    }

    /**
     * Copies the item names an operator added, so {@code /give <name>} still answers for them after the move.
     *
     * <p>{@code items.csv} is read by the same item database that reads everything else, and an EssentialsX operator
     * with a staff sword or a renamed block has one. Nothing else in this import carries it, so a server moving over
     * finds that the names its staff have typed for years fall back to "no such item".</p>
     *
     * @param report what the run did and could not do
     * @param source the EssentialsX folder
     */
    private void importItems(final Report report, final File source) {
        final File sourceFile = new File(source, "items.csv");
        if (!sourceFile.isFile()) {
            return;
        }
        final File target = new File(this.ess.getDataFolder(), "items.csv");
        if (target.isFile()) {
            try {
                if (Arrays.equals(Files.readAllBytes(target.toPath()), Files.readAllBytes(sourceFile.toPath()))) {
                    report.counts(Subsystem.ITEMS).unchangedOnce();
                } else {
                    report.refuse(Subsystem.ITEMS, "items.csv", null,
                            "Essence already has an items.csv of its own, and this one was not overwritten");
                }
            } catch (final IOException unreadable) {
                report.refuse(Subsystem.ITEMS, "items.csv", null,
                        "the file could not be read: " + unreadable.getMessage());
            }
            return;
        }
        report.counts(Subsystem.ITEMS).createdOnce();
        if (report.dryRun()) {
            return;
        }
        try {
            Files.copy(sourceFile.toPath(), target.toPath());
        } catch (final IOException failed) {
            report.refuse(Subsystem.ITEMS, "items.csv", null, "the file could not be written: " + failed.getMessage());
        }
    }

    /**
     * Copies the text pages an operator wrote - the welcome, the rules, the help pages - beside the data.
     *
     * <p>{@code /motd}, {@code /rules}, {@code /help}, {@code /book} and sign info are read from {@code <name>.txt} in
     * this folder, one per reader, with a {@code <name>_<player>} or {@code <name>_<group>} variant for a page meant
     * for one audience. They are the first thing a server's players read and the only content in an EssentialsX folder
     * that no other section of this import touches, so an owner who migrates loses their welcome text and finds the
     * bundled one in its place - the import reports every store carried over while the sentence players see on join
     * has silently changed.</p>
     *
     * @param report what the run did and could not do
     * @param source the EssentialsX folder
     */
    private void importText(final Report report, final File source) {
        final File[] files = source.listFiles();
        if (files == null) {
            return;
        }
        final File targetFolder = this.ess.getDataFolder();
        for (final File file : files) {
            if (!file.isFile() || !file.getName().toLowerCase(Locale.ROOT).endsWith(".txt")) {
                continue;
            }
            final String name = file.getName();
            if (!isTextPage(name)) {
                report.refuse(Subsystem.TEXT, name, null, "this build reads no text page of that name");
                continue;
            }
            final File target = new File(targetFolder, name);
            if (target.isFile()) {
                try {
                    if (Arrays.equals(Files.readAllBytes(target.toPath()), Files.readAllBytes(file.toPath()))) {
                        report.counts(Subsystem.TEXT).unchangedOnce();
                    } else {
                        report.refuse(Subsystem.TEXT, name, null,
                                "Essence already has a " + name + " of its own, and this one was not overwritten");
                    }
                } catch (final IOException unreadable) {
                    report.refuse(Subsystem.TEXT, name, null, "the file could not be read: " + unreadable.getMessage());
                }
                continue;
            }
            report.counts(Subsystem.TEXT).createdOnce();
            if (report.dryRun()) {
                continue;
            }
            try {
                Files.copy(file.toPath(), target.toPath());
            } catch (final IOException failed) {
                report.refuse(Subsystem.TEXT, name, null, "the file could not be written: " + failed.getMessage());
            }
        }
    }

    /** True when one of the plugin's readers would read this page, so the migration knows it is carrying something. */
    private static boolean isTextPage(final String fileName) {
        final String bare = fileName.substring(0, fileName.length() - 4);
        final int audience = bare.indexOf('_');
        final String reader = audience < 0 ? bare : bare.substring(0, audience);
        return TEXT_READERS.contains(reader.toLowerCase(Locale.ROOT));
    }

    /**
     * Turns EssentialsX's spawn points into the warps this build serves them from.
     *
     * <p>Essence keeps a spawn as an ordinary warp: {@code SpawnLocations} resolves the group it is asked for, then
     * the warp named {@code spawn}. EssentialsX instead keeps a {@code spawn.yml} of one entry per group, so a folder
     * imported without this section leaves {@code /spawn} pointing at whatever the world's own spawn is - the operator
     * migrates, and the first command their players type puts them somewhere else. The entries become warps of the
     * same name, with {@code default} - the group EssentialsX uses for the plain {@code /spawn} - landing on the warp
     * this build reads for it.</p>
     *
     * <p>Two shapes have to be read, because the file has carried both: a {@code world,x,y,z,yaw,pitch} string and a
     * section holding {@code world} and the components. A spawn for a world this server does not have is refused by
     * name rather than written, because a warp into a missing world is one {@code /spawn} answers with another
     * world's location.</p>
     *
     * @param report what the run did and could not do
     * @param source the EssentialsX folder
     */
    private void importSpawns(final Report report, final File source) {
        final File sourceFile = new File(source, "spawn.yml");
        if (!sourceFile.isFile()) {
            return;
        }
        final EssenceConfiguration from = new EssenceConfiguration(sourceFile);
        from.load();
        final ConfigProblem problem = from.getParseProblem();
        if (problem != null) {
            report.refuse(Subsystem.SPAWNS, "spawn.yml", null, problem.describe());
            return;
        }
        // The current file nests the groups under `spawns`; the file this plugin's own upgrade path rewrote put them
        // at the root, and an operator's copy can be either, so a root that holds no `spawns` section is read as one.
        final CommentedConfigurationNode root = from.getRootNode();
        final CommentedConfigurationNode section = root.node("spawns").virtual() ? root : root.node("spawns");
        final IWarps warps = this.ess.getWarps();
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : section.childrenMap().entrySet()) {
            final String group = String.valueOf(entry.getKey());
            final String name = "default".equalsIgnoreCase(group) ? DEFAULT_SPAWN_WARP : group;
            final Location place = spawnLocation(entry.getValue());
            if (place == null) {
                report.refuse(Subsystem.SPAWNS, group, entry.getValue().raw(),
                        "the spawn records no world this server has loaded, so a warp for it would answer with another"
                                + " world's location");
                continue;
            }
            try {
                final Location held = warps.getWarp(name);
                if (held != null) {
                    if (samePlace(held, place)) {
                        report.counts(Subsystem.SPAWNS).unchangedOnce();
                    } else {
                        report.refuse(Subsystem.SPAWNS, group, entry.getValue().raw(),
                                "Essence already has a warp named '" + name + "' at another location");
                    }
                    continue;
                }
            } catch (final WarpNotFoundException absent) {
                // Nothing holds that name yet, which is the ordinary case for a folder being imported.
            }
            report.counts(Subsystem.SPAWNS).createdOnce();
            if (report.dryRun()) {
                continue;
            }
            try {
                warps.setWarp(name, place);
            } catch (final Exception refused) {
                report.refuse(Subsystem.SPAWNS, group, null, "the warp could not be written: " + refused.getMessage());
            }
        }
    }

    /** Reads one spawn entry, as the string form EssentialsX writes or as the section form an older file carries. */
    private static Location spawnLocation(final CommentedConfigurationNode value) {
        final String written = value.getString("");
        if (written != null && written.indexOf(',') > 0) {
            final String[] parts = written.split(",");
            final World world = worldNamed(parts[0].trim());
            if (world == null || parts.length < 4) {
                return null;
            }
            try {
                return new Location(world, Double.parseDouble(parts[1].trim()), Double.parseDouble(parts[2].trim()),
                        Double.parseDouble(parts[3].trim()), parts.length > 4 ? Float.parseFloat(parts[4].trim()) : 0F,
                        parts.length > 5 ? Float.parseFloat(parts[5].trim()) : 0F);
            } catch (final NumberFormatException notNumbers) {
                return null;
            }
        }
        // The section form goes through the reader the rest of the plugin reads a location section with, so a file
        // written by an older build is resolved the same way its own jails and warps are.
        try {
            final LazyLocation held = value.get(LazyLocation.class);
            if (held != null) {
                final Location place = held.location();
                if (place != null) {
                    return place;
                }
            }
        } catch (final SerializationException notALocation) {
            // Not the annotated shape: fall through to the plain leaves below.
        }
        // The section form names its world the way warps and jails do, and a file that carries both spellings keeps
        // the plain one; a file with only `world-name` is still readable rather than refused.
        World world = worldNamed(value.node("world").getString(""));
        if (world == null) {
            world = worldNamed(value.node("world-name").getString(""));
        }
        if (world == null) {
            return null;
        }
        return new Location(world, value.node("x").getDouble(0), value.node("y").getDouble(0),
                value.node("z").getDouble(0), value.node("yaw").getFloat(0), value.node("pitch").getFloat(0));
    }

    private static World worldNamed(final String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        final World world = Bukkit.getWorld(name);
        if (world != null) {
            return world;
        }
        for (final World loaded : Bukkit.getWorlds()) {
            if (loaded.getName().equalsIgnoreCase(name)) {
                return loaded;
            }
        }
        return null;
    }

    private static boolean samePlace(final Location left, final Location right) {
        return left.getWorld() != null && right.getWorld() != null
                && left.getWorld().getName().equals(right.getWorld().getName())
                && Double.compare(left.getX(), right.getX()) == 0
                && Double.compare(left.getY(), right.getY()) == 0
                && Double.compare(left.getZ(), right.getZ()) == 0
                && Float.compare(left.getYaw(), right.getYaw()) == 0
                && Float.compare(left.getPitch(), right.getPitch()) == 0;
    }

    private void importJails(final Report report, final File source) {
        final File sourceFile = new File(source, "jail.yml");
        if (!sourceFile.isFile()) {
            return;
        }
        final EssenceConfiguration from = new EssenceConfiguration(sourceFile);
        from.load();
        final ConfigProblem problem = from.getParseProblem();
        if (problem != null) {
            report.refuse(Subsystem.JAILS, "jail.yml", null, problem.describe());
            return;
        }
        final CommentedConfigurationNode section = from.getRootNode().node("jails");
        final Jails jails = (Jails) this.ess.getJails();
        final EssenceConfiguration target = new EssenceConfiguration(new File(this.ess.getDataFolder(), "jail.yml"));
        target.load();
        boolean written = false;
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : section.childrenMap().entrySet()) {
            final String name = String.valueOf(entry.getKey());
            final Object value = entry.getValue().raw();
            final String world = entry.getValue().node("world").getString("");
            if (value == null || world == null || world.isEmpty()) {
                report.refuse(Subsystem.JAILS, name, value, "the jail cell records no world");
                continue;
            }
            final CommentedConfigurationNode current = target.getRootNode().node("jails").node(name);
            if (current.virtual()) {
                target.setRaw("jails." + name, value);
                report.counts(Subsystem.JAILS).createdOnce();
                written = true;
            } else if (sameValue(current.raw(), value)) {
                report.counts(Subsystem.JAILS).unchangedOnce();
            } else {
                report.refuse(Subsystem.JAILS, name, value, "Essence already has a jail cell of that name that differs");
            }
        }
        if (written && !report.dryRun()) {
            if (!this.heldCopy(report, target.getFile(), "jail.yml")) {
                report.refuse(Subsystem.JAILS, "jail.yml", null, "the file could not be backed up before overwriting it");
                return;
            }
            try {
                target.writeNow();
                jails.reloadConfig();
            } catch (final ConfigurateException refused) {
                report.refuse(Subsystem.JAILS, "jail.yml", null, "the file could not be written: " + refused.getMessage());
            }
        }
    }

    private void importWorth(final Report report, final File source) {
        final File sourceFile = new File(source, "worth.yml");
        if (!sourceFile.isFile()) {
            return;
        }
        final EssenceConfiguration from = new EssenceConfiguration(sourceFile);
        from.load();
        final ConfigProblem problem = from.getParseProblem();
        if (problem != null) {
            report.refuse(Subsystem.WORTH, "worth.yml", null, problem.describe());
            return;
        }
        final CommentedConfigurationNode section = from.getRootNode().node("worth");
        final Worth worth = this.ess.getWorth();
        final EssenceConfiguration target = new EssenceConfiguration(new File(this.ess.getDataFolder(), "worth.yml"));
        target.load();
        // This build ships a price list of its own, so "Essence already has a price" is the normal case rather than an
        // operator's decision. A price still equal to the shipped one is the shipped one, and the operator's own list
        // replaces it; only a price somebody edited here is left alone.
        final CommentedConfigurationNode shipped = bundledResource("/worth.yml");
        boolean written = false;
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : section.childrenMap().entrySet()) {
            final String material = String.valueOf(entry.getKey());
            final Object value = entry.getValue().raw();
            if (value == null) {
                continue;
            }
            final CommentedConfigurationNode current = target.getRootNode().node("worth").node(material);
            final CommentedConfigurationNode known = shipped == null ? null
                    : shipped.node("worth").node(material);
            if (current.virtual()) {
                if (!report.dryRun()) {
                    target.setRaw("worth." + material, value);
                }
                report.counts(Subsystem.WORTH).createdOnce();
                written = true;
            } else if (sameValue(current.raw(), value)) {
                report.counts(Subsystem.WORTH).unchangedOnce();
            } else if (known != null && !known.virtual() && sameValue(current.raw(), known.raw())) {
                if (!report.dryRun()) {
                    target.setRaw("worth." + material, value);
                }
                report.counts(Subsystem.WORTH).updatedOnce();
                written = true;
            } else {
                report.refuse(Subsystem.WORTH, material, value,
                        "Essence already prices this item differently, and that price is not this build's");
            }
        }
        if (written && !report.dryRun()) {
            if (!this.heldCopy(report, target.getFile(), "worth.yml")) {
                report.refuse(Subsystem.WORTH, "worth.yml", null, "the file could not be backed up before overwriting it");
                return;
            }
            try {
                target.writeNow();
                worth.reloadConfig();
            } catch (final ConfigurateException refused) {
                report.refuse(Subsystem.WORTH, "worth.yml", null, "the file could not be written: " + refused.getMessage());
            }
        }
    }

    private void importPlayers(final Report report, final File source) {
        final File folder = new File(source, "userdata");
        final File[] files = folder.isDirectory() ? folder.listFiles() : null;
        if (files == null) {
            return;
        }
        final File targetFolder = new File(this.ess.getDataFolder(), "userdata");
        final Set<String> known = knownUserKeys();
        for (final File file : files) {
            if (!file.isFile() || !file.getName().endsWith(".yml")) {
                continue;
            }
            final EssenceConfiguration from = new EssenceConfiguration(file);
            from.load();
            final ConfigProblem problem = from.getParseProblem();
            if (problem != null) {
                report.refuse(Subsystem.PLAYERS, file.getName(), null, problem.describe());
                continue;
            }
            final CommentedConfigurationNode root = from.getRootNode();
            final UUID uuid = uuidOf(file, root);
            if (uuid == null) {
                report.refuse(Subsystem.PLAYERS, file.getName(), null,
                        "the file name is not a UUID and the record holds no 'uuid' of its own");
                continue;
            }
            try {
                root.get(UserConfigHolder.class);
            } catch (final SerializationException unmappable) {
                report.refuse(Subsystem.PLAYERS, uuid.toString(), null,
                        "the record does not map onto an Essence user: " + unmappable.getMessage());
                continue;
            }
            if (this.ess.getServer().getPlayer(uuid) != null) {
                report.refuse(Subsystem.PLAYERS, uuid.toString(), null,
                        "the player is online, so their record is live and would overwrite this import");
                continue;
            }
            for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : root.childrenMap().entrySet()) {
                final String key = String.valueOf(entry.getKey());
                if (!known.contains(key)) {
                    report.refuse(Subsystem.PLAYERS, uuid + "." + key, entry.getValue().raw(),
                            "Essence reads nothing under that name; the value is kept in the file so nothing is lost");
                }
            }
            final File target = new File(targetFolder, uuid + ".yml");
            if (!target.isFile()) {
                report.counts(Subsystem.PLAYERS).createdOnce();
                if (!report.dryRun()) {
                    this.writeNewUser(report, uuid, targetFolder, target, root);
                }
                continue;
            }
            this.mergeUser(report, uuid, target, root);
        }
    }

    /** Writes a player file this plugin did not have, then reads it back the way a login does. */
    private void writeNewUser(final Report report, final UUID uuid, final File targetFolder, final File target,
                              final CommentedConfigurationNode root) {
        if (!targetFolder.isDirectory() && !targetFolder.mkdirs()) {
            report.refuse(Subsystem.PLAYERS, uuid.toString(), null, "the userdata folder could not be created");
            return;
        }
        final EssenceConfiguration writer = new EssenceConfiguration(target);
        writer.load();
        try {
            writer.merge(root);
            writer.writeNow();
        } catch (final ConfigurateException refused) {
            report.refuse(Subsystem.PLAYERS, uuid.toString(), null, "the record could not be written: " + refused.getMessage());
            return;
        }
        this.readBack(report, uuid);
    }

    /** Adds the keys an existing Essence record lacks, keeping every value it already holds. */
    private void mergeUser(final Report report, final UUID uuid, final File target, final CommentedConfigurationNode root) {
        final EssenceConfiguration held = new EssenceConfiguration(target);
        held.load();
        final CommentedConfigurationNode current = held.getRootNode();
        final Map<String, Object> missing = new LinkedHashMap<>();
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : root.childrenMap().entrySet()) {
            final String key = String.valueOf(entry.getKey());
            final CommentedConfigurationNode there = current.node(key);
            if (there.virtual() || there.raw() == null) {
                missing.put(key, entry.getValue().raw());
            } else if (!sameValue(there.raw(), entry.getValue().raw())) {
                report.refuse(Subsystem.PLAYERS, uuid + "." + key, entry.getValue().raw(),
                        "Essence is already set to '" + there.raw() + "', so this import leaves it alone");
            }
        }
        if (missing.isEmpty()) {
            report.counts(Subsystem.PLAYERS).unchangedOnce();
            return;
        }
        if (report.dryRun()) {
            report.counts(Subsystem.PLAYERS).updatedOnce();
            return;
        }
        if (!this.heldCopy(report, target, "userdata/" + target.getName())) {
            report.refuse(Subsystem.PLAYERS, uuid.toString(), null, "the record could not be backed up before overwriting it");
            return;
        }
        for (final Map.Entry<String, Object> entry : missing.entrySet()) {
            held.setRaw(entry.getKey(), entry.getValue());
        }
        try {
            held.writeNow();
            report.counts(Subsystem.PLAYERS).updatedOnce();
        } catch (final ConfigurateException refused) {
            report.refuse(Subsystem.PLAYERS, uuid.toString(), null, "the record could not be written: " + refused.getMessage());
            return;
        }
        this.readBack(report, uuid);
    }

    /**
     * Loads an imported record through the user map, so the name it carries becomes resolvable and the file is proven
     * to parse the way a login parses it.
     */
    private void readBack(final Report report, final UUID uuid) {
        final ModernUserMap users = (ModernUserMap) this.ess.getUsers();
        users.invalidate(uuid);
        if (users.loadUncachedUser(uuid) == null) {
            report.refuse(Subsystem.PLAYERS, uuid.toString(), null, "the written record could not be loaded back");
        }
    }

    private static UUID uuidOf(final File file, final CommentedConfigurationNode root) {
        final String name = file.getName();
        try {
            return UUID.fromString(name.substring(0, name.length() - 4));
        } catch (final IllegalArgumentException notAFileUuid) {
            final String recorded = root.node("uuid").getString("");
            if (recorded == null || recorded.isEmpty()) {
                return null;
            }
            try {
                return UUID.fromString(recorded);
            } catch (final IllegalArgumentException notARecordUuid) {
                return null;
            }
        }
    }

    private static String existingKitName(final Kits kits, final String name) {
        for (final String held : kits.getKitKeys()) {
            if (held.equalsIgnoreCase(name)) {
                return held;
            }
        }
        return null;
    }

    /** {@code kits.tools.delay} names the kit {@code tools}; anything shorter is the kit name itself. */
    private static String firstTwoSegments(final String key) {
        if (key == null) {
            return "";
        }
        final String[] parts = key.split("\\.");
        if (parts.length < 2) {
            return key;
        }
        return parts[0] + "." + parts[1];
    }

    private static void collectLeaves(final CommentedConfigurationNode node, final String prefix,
                                      final Map<String, Object> leaves) {
        final Map<Object, ? extends CommentedConfigurationNode> children = node.childrenMap();
        if (children.isEmpty() || node.isList()) {
            if (node.raw() != null && !prefix.isEmpty()) {
                leaves.put(prefix, node.raw());
            }
            return;
        }
        for (final Map.Entry<Object, ? extends CommentedConfigurationNode> entry : children.entrySet()) {
            final String path = prefix.isEmpty() ? String.valueOf(entry.getKey()) : prefix + "." + entry.getKey();
            collectLeaves(entry.getValue(), path, leaves);
        }
    }

    private static CommentedConfigurationNode nodeAt(final CommentedConfigurationNode root, final String path) {
        if (root == null) {
            return null;
        }
        return root.node(path.split("\\."));
    }

    /**
     * Compares two configuration values by what they hold rather than by the class the parser happened to give them:
     * a source file writes {@code 5} where this one holds {@code 5L} for the same setting.
     */
    private static boolean sameValue(final Object left, final Object right) {
        if (Objects.equals(left, right)) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        if (left instanceof Map && right instanceof Map) {
            final Map<?, ?> leftMap = (Map<?, ?>) left;
            final Map<?, ?> rightMap = (Map<?, ?>) right;
            if (!leftMap.keySet().equals(rightMap.keySet())) {
                return false;
            }
            for (final Map.Entry<?, ?> entry : leftMap.entrySet()) {
                if (!sameValue(entry.getValue(), rightMap.get(entry.getKey()))) {
                    return false;
                }
            }
            return true;
        }
        if (left instanceof List && right instanceof List) {
            final List<?> leftList = (List<?>) left;
            final List<?> rightList = (List<?>) right;
            if (leftList.size() != rightList.size()) {
                return false;
            }
            for (int index = 0; index < leftList.size(); index++) {
                if (!sameValue(leftList.get(index), rightList.get(index))) {
                    return false;
                }
            }
            return true;
        }
        return String.valueOf(left).equals(String.valueOf(right));
    }

    /** A default file this build ships, read the way a fresh install reads it. */
    private static CommentedConfigurationNode bundledResource(final String resource) {
        try (InputStream stream = EssentialsMigration.class.getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            final BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            return YamlConfigurationLoader.builder().source(() -> reader).build().load();
        } catch (final IOException failed) {
            Essence.getWrappedLogger().log(Level.WARNING, "Could not read this build's own " + resource, failed);
            return null;
        }
    }

    /**
     * The keys a user record holds, as {@link UserConfigHolder} names them.
     *
     * <p>A key EssentialsX wrote that this holder has no field for is a value nothing here reads. It is kept in the
     * file - this class copies the whole record - and named in the report, which is the difference between a value an
     * operator can look up and one they believe was carried over.</p>
     */
    private static Set<String> knownUserKeys() {
        final Set<String> keys = new TreeSet<>();
        for (final Field field : UserConfigHolder.class.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            keys.add(kebab(field.getName()));
        }
        keys.add("timestamps");
        return keys;
    }

    private static String kebab(final String field) {
        final StringBuilder out = new StringBuilder(field.length() + 4);
        for (int index = 0; index < field.length(); index++) {
            final char character = field.charAt(index);
            if (Character.isUpperCase(character)) {
                out.append('-').append(Character.toLowerCase(character));
            } else {
                out.append(character);
            }
        }
        return out.toString();
    }

    private void writeReportFile(final Report report) {
        final File file = new File(this.ess.getDataFolder(), "migration-report.txt");
        final List<String> lines = new ArrayList<>();
        lines.add("EssentialsX import into " + this.ess.getDataFolder());
        lines.add("source: " + report.source());
        lines.add("when: " + Instant.now());
        lines.add("backups: " + (report.backupFolder() == null ? "none needed" : report.backupFolder()
                + " (" + report.backedUp() + " files)"));
        for (final Subsystem subsystem : Subsystem.values()) {
            final Counts held = report.counts(subsystem);
            lines.add(subsystem.label() + ": " + held.created() + " created, " + held.updated() + " updated, "
                    + held.unchanged() + " unchanged, " + held.refused() + " refused");
        }
        lines.add("");
        lines.add("values this run did not carry over:");
        for (final Refusal refusal : report.refusals()) {
            lines.add("  " + refusal.line());
        }
        try {
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
            report.reportFile = file;
        } catch (final IOException failed) {
            Essence.getWrappedLogger().log(Level.WARNING, "Could not write the migration report to " + file, failed);
        }
    }
}
