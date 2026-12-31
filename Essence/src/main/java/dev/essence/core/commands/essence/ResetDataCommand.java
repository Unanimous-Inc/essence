package dev.essence.core.commands.essence;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.Warnings;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.core.userstorage.IUserMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Erases all the Essence data one player has, behind a backup written first and a sequence of confirmations the
 * sender answers one step at a time.
 *
 * <p>{@code /essence resetdata} resets the sender in four steps and {@code /essence resetdata <player>} resets the
 * player named in five: the extra step makes an operator read the target's UUID before the sequence ends, so the
 * form that can erase somebody else cannot be finished by muscle memory. Every step names what is about to happen,
 * its number and the exact answer it wants; anything else cancels the whole thing with nothing deleted. A sequence
 * expires after a minute, a second invocation from the same sender starts a fresh one, and the map that holds them
 * is keyed by sender so two conversations can never feed each other's steps.</p>
 *
 * <p>The wipe goes through each store's own delete method rather than removing files by path, so the store stops
 * serving the record it just lost: {@link User#reset()} closes the userdata configuration (a queued save cannot put
 * the file back), the warnings and bounty stores remove their entry and save, and
 * {@link dev.essence.core.Warps#clearLastOwner(UUID)} drops the player's warp ownership. Nothing here reads or
 * writes an op flag or a permission node, and the plugin never asks a permission backend to change anything.</p>
 */
public class ResetDataCommand extends EssenceTreeNode {

    @Override
    public String usageArguments() {
        return "<player>";
    }

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.resetdata");
    }

    /** Node the form that resets the sender's own data checks. */
    private static final String SELF_NODE = "essence.essence.resetdata";
    /** Node the form that names a player checks; holding {@link #SELF_NODE} does not grant it. */
    private static final String OTHERS_NODE = "essence.essence.resetdata.others";
    /** Folder under the plugin's data folder the pre-wipe backups are written to. */
    private static final String BACKUP_FOLDER = "reset-backups";
    private static final String CANCEL_WORD = "cancel";
    private static final String RESET_WORD = "reset";
    private static final String ESSENCE_WORD = "essence";
    private static final String CONFIRM_WORD = "confirm";
    /** The first argument that asks for the backups of a player instead of starting a reset. */
    private static final String BACKUPS_WORD = "backups";
    /** The key the console's sequence is held under: the console has no UUID to key by. */
    private static final String CONSOLE_KEY = "console";
    /** Steps in the form that resets the sender, and in the form that names a player. */
    private static final int SELF_STEPS = 4;
    private static final int NAMED_STEPS = 5;
    /** How long a started sequence waits for its next answer, in milliseconds and in ticks. */
    private static final long EXPIRY_MILLIS = TimeUnit.MINUTES.toMillis(1L);
    private static final long EXPIRY_TICKS = EXPIRY_MILLIS / 50L;
    private static final int UUID_PREFIX_LENGTH = 8;

    /** At most one live sequence per sender, keyed by {@link #keyOf(CommandSource)}. */
    private final Map<String, Sequence> sequences = new ConcurrentHashMap<>();

    /**
     * The players whose backup is being written right now, keyed by their UUID.
     *
     * <p>A second reset of the same player while one is in flight is refused rather than queued, from any sender:
     * two backups writing into the same folder and a clear racing the other's write is a corrupt pair, and the
     * sequence that would be ejected is one whose records are already being erased. A reset of a different player is
     * unaffected.</p>
     */
    private final Map<String, InFlight> inFlight = new ConcurrentHashMap<>();

    public ResetDataCommand() {
        super("resetdata");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length > 0 && BACKUPS_WORD.equalsIgnoreCase(args[0])) {
            this.listBackups(sender, args.length > 1 ? args[1] : null, commandLabel);
            return;
        }
        final String key = keyOf(sender);
        final Sequence pending = this.sequences.get(key);

        if (args.length == 0) {
            if (pending != null) {
                if (!sender.isAuthorized(pending.requiredNode())) {
                    this.sequences.remove(key, pending);
                    sender.sendTl("noPerm", pending.requiredNode());
                    return;
                }
                if (this.refuseWhileInFlight(sender, pending.targetId)) {
                    return;
                }
                this.start(sender, key, pending.targetId, pending.targetName, pending.named, true);
                return;
            }
            if (!sender.isPlayer()) {
                sender.sendTl("onlyPlayers", "/" + commandLabel + " resetdata <player>");
                return;
            }
            if (!sender.isAuthorized(SELF_NODE)) {
                sender.sendTl("noPerm", SELF_NODE);
                return;
            }
            final UUID self = sender.getPlayer().getUniqueId();
            if (this.refuseWhileInFlight(sender, self)) {
                return;
            }
            this.start(sender, key, self, sender.getPlayer().getName(), false, false);
            return;
        }

        if (pending != null) {
            this.answer(sender, key, pending, String.join(" ", args));
            return;
        }

        if (args.length > 1) {
            sender.sendTl("resetDataUsage", commandLabel);
            return;
        }

        if (!sender.isAuthorized(OTHERS_NODE)) {
            sender.sendTl("noPerm", OTHERS_NODE);
            return;
        }

        final List<UUID> matches = this.resolve(args[0]);
        if (matches.isEmpty()) {
            sender.sendTl("resetDataUnknownPlayer", args[0]);
            return;
        }
        if (matches.size() > 1) {
            sender.sendTl("resetDataAmbiguousPlayer", args[0], matches.size());
            return;
        }

        final User target = ess.getUser(matches.get(0));
        if (target == null) {
            sender.sendTl("resetDataUnknownPlayer", args[0]);
            return;
        }

        if (this.refuseWhileInFlight(sender, target.getUUID())) {
            return;
        }
        this.start(sender, key, target.getUUID(), target.getName(), true, false);
    }

    /**
     * Refuses a reset when the player it names already has a backup being written, from any sender.
     *
     * <p>Nothing new is started: a second backup for the same player would either queue behind the first write or
     * race it into the same folder. The refusal names the target and how long the first reset has been running, so
     * the sender can tell a wait of a moment from a server that is stuck.</p>
     *
     * @param sender the sender asking for the reset
     * @param targetId the player whose records the reset would erase
     * @return true when the reset was refused
     */
    private boolean refuseWhileInFlight(final CommandSource sender, final UUID targetId) {
        final InFlight beingWritten = this.inFlight.get(targetId.toString());
        if (beingWritten == null) {
            return false;
        }
        sender.sendTl("resetDataInFlight", beingWritten.targetName,
                elapsedSeconds(beingWritten.startedAt, System.currentTimeMillis()));
        return true;
    }

    /**
     * Answers with the reset backups this plugin holds for one player, newest first.
     *
     * <p>Listing is a read: nothing here writes, moves, deletes or restores a backup, because restoring one is a
     * decision with a blast radius of its own. The files are matched by the uuid the reset names them with, so an
     * operator asking about one player can never be handed another player's record.</p>
     *
     * @param sender the sender asking
     * @param named the player named on the command line, or null for the sender's own backups
     * @param commandLabel the label the sender used
     */
    private void listBackups(final CommandSource sender, final String named, final String commandLabel) {
        final boolean self = named == null || (sender.isPlayer()
                && named.equalsIgnoreCase(sender.getPlayer().getName()));
        if (named == null && !sender.isPlayer()) {
            sender.sendTl("resetDataUsage", commandLabel);
            return;
        }
        final String node = self ? SELF_NODE : OTHERS_NODE;
        if (!sender.isAuthorized(node)) {
            sender.sendTl("noPerm", node);
            return;
        }

        final UUID targetId;
        final String targetName;
        if (self) {
            targetId = sender.getPlayer().getUniqueId();
            targetName = sender.getPlayer().getName();
        } else {
            final List<UUID> matches = this.resolve(named);
            if (matches.isEmpty()) {
                sender.sendTl("resetDataUnknownPlayer", named);
                return;
            }
            if (matches.size() > 1) {
                sender.sendTl("resetDataAmbiguousPlayer", named, String.valueOf(matches.size()));
                return;
            }
            targetId = matches.get(0);
            final User target = ess.getUser(targetId);
            if (target == null) {
                sender.sendTl("resetDataUnknownPlayer", named);
                return;
            }
            targetName = target.getName();
        }

        final List<File> backups = this.backupFilesOf(targetId);
        if (backups.isEmpty()) {
            sender.sendTl("resetDataBackupsNone", targetName);
            return;
        }
        sender.sendTl("resetDataBackupsHeader", targetName, targetId.toString());
        for (final File backup : backups) {
            sender.sendTl("resetDataBackupsLine", Instant.ofEpochMilli(epochOf(backup)).toString(),
                    backup.getAbsolutePath());
        }
    }

    /**
     * The backups on disk that belong to one player, newest first.
     *
     * <p>Named {@code <uuid>-<epoch-ms>.json} by the reset, so the player is read from the name rather than from the
     * file's timestamps: a copied or restored folder keeps whose record a file is, which a modification time does
     * not.</p>
     *
     * @param id the player whose backups to collect
     * @return the files, newest first, empty when there are none
     */
    private List<File> backupFilesOf(final UUID id) {
        final File folder = new File(ess.getDataFolder(), BACKUP_FOLDER);
        final File[] found = folder.listFiles((dir, name) ->
                name.startsWith(id + "-") && name.endsWith(".json") && epochOf(name) >= 0L);
        final List<File> backups = new ArrayList<>();
        if (found != null) {
            Collections.addAll(backups, found);
        }
        backups.sort((left, right) -> Long.compare(epochOf(right), epochOf(left)));
        return backups;
    }

    /**
     * The moment a reset was confirmed, as its backup's name records it.
     *
     * @param file the backup file
     * @return the epoch in milliseconds, or -1 when the name is not one this command wrote
     */
    private static long epochOf(final File file) {
        return epochOf(file.getName());
    }

    /**
     * The moment a reset was confirmed, read from a backup's name.
     *
     * @param fileName the backup's name
     * @return the epoch in milliseconds, or -1 when the name is not one this command wrote
     */
    private static long epochOf(final String fileName) {
        try {
            // The uuid holds dashes of its own, so the epoch starts after the last one.
            return Long.parseLong(fileName.substring(fileName.lastIndexOf('-') + 1, fileName.length() - 5));
        } catch (final NumberFormatException | IndexOutOfBoundsException notABackup) {
            return -1L;
        }
    }

    /**
     * The key a sender's sequence is held under: the player's UUID, or {@link #CONSOLE_KEY} for the console. Two
     * senders therefore never share a sequence, and a sequence started by one of them cannot be answered by the other
     * because the other's answer is resolved against their own pending sequence and nothing else.
     *
     * @param sender the sender whose sequence to key
     * @return the key
     */
    private static String keyOf(final CommandSource sender) {
        return sender.isPlayer() ? sender.getPlayer().getUniqueId().toString() : CONSOLE_KEY;
    }

    /**
     * Starts a sequence and hands over its first step. A sender who already had one loses it: there is never more
     * than one live sequence per sender, and the discarded one's pending answers go with it.
     *
     * @param sender the sender that started this sequence
     * @param key the sender's key
     * @param targetId the player whose data will be erased
     * @param targetName that player's name as resolved now, echoed by every step
     * @param named whether the sender named the player, which is the form with the extra step
     * @param restarting whether a sequence was live for this sender before this one
     */
    private void start(final CommandSource sender, final String key, final UUID targetId, final String targetName,
                       final boolean named, final boolean restarting) {
        final Sequence sequence = new Sequence(key, sender, targetId, targetName, named);
        this.sequences.put(key, sequence);
        if (restarting) {
            this.tell(sender, "resetDataRestarted");
        }
        this.ask(sequence);
        ess.scheduleSyncDelayedTask(() -> this.expire(sequence), EXPIRY_TICKS);
    }

    /**
     * Drops a sequence whose minute ran out, unless it was answered, cancelled or replaced in the meantime, and tells
     * a sender who is still there that nothing was deleted.
     *
     * @param sequence the sequence the scheduled task was started for
     */
    private void expire(final Sequence sequence) {
        if (!this.sequences.remove(sequence.key, sequence)) {
            return;
        }
        this.tell(sequence.sender, "resetDataExpired", sequence.targetName);
    }

    /**
     * Matches one answer against the step a sequence is waiting on, and either asks the next step or finishes: the
     * only path that erases anything is a sequence whose every step was answered with what it asked for.
     *
     * @param sender the sender that typed the answer
     * @param key the sender's key
     * @param sequence the sequence being answered
     * @param answer everything the sender typed after {@code resetdata}
     */
    private void answer(final CommandSource sender, final String key, final Sequence sequence, final String answer) {
        if (!sender.isAuthorized(sequence.requiredNode())) {
            this.sequences.remove(key, sequence);
            sender.sendTl("noPerm", sequence.requiredNode());
            return;
        }
        if (this.refuseWhileInFlight(sender, sequence.targetId)) {
            this.sequences.remove(key, sequence);
            return;
        }
        if (CANCEL_WORD.equalsIgnoreCase(answer)) {
            this.sequences.remove(key, sequence);
            sender.sendTl("resetDataCancelled");
            return;
        }
        if (!expectedAnswer(sequence).equalsIgnoreCase(answer)) {
            this.sequences.remove(key, sequence);
            sender.sendTl("resetDataWrongAnswer", answer, sequence.step, sequence.totalSteps());
            return;
        }
        if (sequence.step >= sequence.totalSteps()) {
            this.sequences.remove(key, sequence);
            this.erase(sequence);
            return;
        }
        sequence.step++;
        this.ask(sequence);
    }

    /**
     * Says what the step the sequence is waiting on will do and what it wants typed.
     *
     * @param sequence the sequence to ask
     */
    private void ask(final Sequence sequence) {
        final int total = sequence.totalSteps();
        switch (sequence.step) {
            case 1:
                this.tell(sequence.sender, "resetDataStepErase", sequence.step, total, sequence.targetName, sequence.targetId);
                break;
            case 2:
                this.tell(sequence.sender, "resetDataStepName", sequence.step, total, sequence.targetName, sequence.targetId);
                break;
            case 3:
                this.tell(sequence.sender, "resetDataStepBackup", sequence.step, total, sequence.targetName,
                        sequence.targetId, BACKUP_FOLDER);
                break;
            case 4:
                if (sequence.named) {
                    this.tell(sequence.sender, "resetDataStepUuid", sequence.step, total, sequence.targetName,
                            sequence.targetId, sequence.uuidPrefix());
                } else {
                    this.tell(sequence.sender, "resetDataStepConfirm", sequence.step, total, sequence.targetName, sequence.targetId);
                }
                break;
            default:
                this.tell(sequence.sender, "resetDataStepConfirm", sequence.step, total, sequence.targetName, sequence.targetId);
                break;
        }
    }

    /**
     * The answer the step a sequence is waiting on accepts, matched case-insensitively. Step one is always the word
     * that starts the erasure, and the last step is always {@code confirm}.
     *
     * @param sequence the sequence to describe
     * @return the exact answer, without the case
     */
    private static String expectedAnswer(final Sequence sequence) {
        switch (sequence.step) {
            case 1:
                return RESET_WORD;
            case 2:
                return sequence.targetName;
            case 3:
                return ESSENCE_WORD;
            case 4:
                return sequence.named ? sequence.uuidPrefix() : CONFIRM_WORD;
            default:
                return CONFIRM_WORD;
        }
    }

    /**
     * Writes the backup and, only once it is on disk, clears every store this command owns. A refused backup returns
     * before the first store is touched.
     *
     * @param sequence the sequence that was answered to the end
     */
    private void erase(final Sequence sequence) {
        final User target = ess.getUser(sequence.targetId);
        if (target == null) {
            this.tell(sequence.sender, "resetDataUnknownPlayer", sequence.targetName);
            return;
        }

        final long now = System.currentTimeMillis();
        final File folder = new File(ess.getDataFolder(), BACKUP_FOLDER);
        final File backup = new File(folder, sequence.targetId + "-" + now + ".json");
        // The snapshot is taken here, on the thread that owns the stores, and the worker is handed JSON built from
        // plain values - never the live user, the live stores, or a collection another thread is writing.
        final JsonObject snapshot = this.backupSnapshot(sequence, target, now);
        final String key = sequence.targetId.toString();
        this.inFlight.put(key, new InFlight(sequence.targetName, System.currentTimeMillis()));
        ess.runTaskAsynchronously(() -> {
            ess.getLogger().log(Level.INFO, "Essence data reset: writing the backup of " + sequence.targetName
                    + " (" + sequence.targetId + ") to " + backup.getAbsolutePath());
            final String refused = writeBackupFile(folder, backup, snapshot);
            PrimaryThread.run(ess, () -> {
                try {
                    this.finishErase(sequence, target, backup, refused, now);
                } finally {
                    this.inFlight.remove(key);
                }
            });
        });
    }

    /**
     * How long a reset that is still being written has been running, in whole seconds.
     *
     * @param startedAt when the reset started, in epoch milliseconds
     * @param now the moment the refusal is written, in epoch milliseconds
     * @return the whole seconds between them, as text so the number reads as counted rather than formatted
     */
    static String elapsedSeconds(final long startedAt, final long now) {
        return String.valueOf(Math.max(0L, (now - startedAt) / 1000L));
    }

    /** One reset whose backup is being written: whose record it is, and when it started. */
    private static final class InFlight {
        /** The name the sender typed the reset for. */
        private final String targetName;
        /** When the sender confirmed the reset, in epoch milliseconds. */
        private final long startedAt;

        /**
         * Records one reset that is being written.
         *
         * @param targetName the name the sender typed the reset for
         * @param startedAt when the sender confirmed the reset, in epoch milliseconds
         */
        private InFlight(final String targetName, final long startedAt) {
            this.targetName = targetName;
            this.startedAt = startedAt;
        }
    }

    /**
     * Clears the stores once the backup is on disk, or answers the sender and clears nothing.
     *
     * <p>Reached on the primary thread after the worker finished, so every store write and every line to the sender
     * happens where it belongs. A refused backup returns before the first store is touched.</p>
     *
     * @param sequence the sequence that was answered to the end
     * @param target the player whose data the snapshot was taken from
     * @param backup the file the backup was written to
     * @param refused why the backup is not on disk, or null when it is
     * @param now when the reset was confirmed, for the record of it
     */
    private void finishErase(final Sequence sequence, final User target, final File backup, final String refused,
                             final long now) {
        if (refused != null) {
            this.tell(sequence.sender, "resetDataBackupFailed", sequence.targetName, backup.getAbsolutePath(), refused);
            return;
        }

        final String name = sequence.targetName;
        ((Essence) ess).getWarps().clearLastOwner(sequence.targetId);
        ((Essence) ess).getWarnings().clear(name);
        ((Essence) ess).getBounties().claim(name);
        target.reset();

        ess.getLogger().log(Level.INFO, "Essence data reset: " + actor(sequence.sender) + " erased the Essence data of "
                + name + " (" + sequence.targetId + ") at " + Instant.ofEpochMilli(now) + "; backup " + backup.getAbsolutePath());

        // A player whose homes, balance and mail have just gone must not find out by typing /home. The line goes through
        // the same seam as every other message, so a target who is offline is skipped rather than looked up, and the
        // sender of a self reset is not told twice about the same erasure.
        if (target.getBase().isOnline() && !sequence.targetId.equals(senderId(sequence.sender))) {
            this.tell(target.getSource(), "resetDataTargetReset", senderName(sequence.sender));
        }
        this.tell(sequence.sender, "resetDataDone", name, sequence.targetId, backup.getAbsolutePath());
    }

    /**
     * Copies one player's Essence data into JSON on the thread that owns the stores.
     *
     * <p>Every value is read and copied here, on the primary thread, so the worker that writes the file is handed a
     * document built from plain values: never the live {@link User}, the live stores, or a collection another thread is
     * writing in.</p>
     *
     * @param sequence the sequence being completed
     * @param target the player whose record to copy
     * @param now when the reset is happening
     * @return the document to write
     */
    private JsonObject backupSnapshot(final Sequence sequence, final User target, final long now) {
        final JsonObject root = new JsonObject();
        final JsonObject meta = new JsonObject();
        meta.addProperty("created", now);
        meta.addProperty("created-iso", Instant.ofEpochMilli(now).toString());
        meta.addProperty("plugin-version", ess.getDescription().getVersion());
        meta.addProperty("run-by-name", sequence.sender.isPlayer() ? sequence.sender.getPlayer().getName() : Console.NAME);
        meta.addProperty("run-by-uuid", sequence.sender.isPlayer() ? sequence.sender.getPlayer().getUniqueId().toString() : null);
        meta.addProperty("target-name", sequence.targetName);
        meta.addProperty("target-uuid", sequence.targetId.toString());
        root.add("meta", meta);
        root.add("userdata", toJson(target.liveNode()));
        root.add("warnings", this.warningsJson(sequence.targetName));
        root.add("bounty", this.bountyJson(sequence.targetName));
        root.add("warps", this.warpsJson(sequence.targetId));
        root.add("stores", clearedStores());
        return root;
    }

    /**
     * Writes one snapshot to disk on a worker and says whether it is durable.
     *
     * <p>A completed write only means the bytes reached the page cache, so the channel is forced before the file is
     * read back: nothing this command clears depends on a promise. A refused or short write leaves whatever is on
     * disk where it is, because the sender is told the path and a partial backup is theirs to delete, not something
     * to swallow.</p>
     *
     * @param folder the backup folder, created when it is missing
     * @param backup the file to write
     * @param snapshot the JSON taken on the primary thread
     * @return {@code null} when the backup is on disk and non-empty, otherwise why it is not
     */
    private static String writeBackupFile(final File folder, final File backup, final JsonObject snapshot) {
        try {
            if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
                return "the folder " + folder.getAbsolutePath() + " could not be created";
            }
            final byte[] bytes = new GsonBuilder().setPrettyPrinting().create().toJson(snapshot)
                    .getBytes(StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(backup.toPath(), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                final ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            if (!backup.isFile() || backup.length() == 0L) {
                return "the file " + backup.getAbsolutePath() + " is missing or empty after the write";
            }
            return null;
        } catch (final IOException | RuntimeException unwritable) {
            return String.valueOf(unwritable.getMessage());
        }
    }

    /** The warnings one player has, as the backup records them. */
    private JsonArray warningsJson(final String name) {
        final JsonArray warnings = new JsonArray();
        for (final Warnings.Warning warning : ((Essence) ess).getWarnings().get(name)) {
            final JsonObject entry = new JsonObject();
            entry.addProperty("time", warning.getTime());
            entry.addProperty("issuer", warning.getIssuer());
            entry.addProperty("reason", warning.getReason());
            warnings.add(entry);
        }
        return warnings;
    }

    /** The bounty pool on one player, as the backup records it. */
    private JsonObject bountyJson(final String name) {
        final JsonObject bounty = new JsonObject();
        final BigDecimal total = ((Essence) ess).getBounties().get(name);
        bounty.addProperty("player", name);
        bounty.addProperty("total", total.toPlainString());
        return bounty;
    }

    /** Every warp one player is recorded as the last owner of, as the backup records them. */
    private JsonArray warpsJson(final UUID owner) {
        final JsonArray warps = new JsonArray();
        for (final String warp : ess.getWarps().getList()) {
            try {
                if (owner.equals(ess.getWarps().getLastOwner(warp))) {
                    warps.add(warp);
                }
            } catch (final WarpNotFoundException vanished) {
                continue;
            }
        }
        return warps;
    }

    /** The stores this command clears, so a backup says what a reset was about to remove. */
    private static JsonArray clearedStores() {
        final JsonArray stores = new JsonArray();
        stores.add("userdata/<uuid>.yml");
        stores.add("bounties.yml");
        stores.add("warn.yml");
        stores.add("warps/<warp>.yml lastowner");
        return stores;
    }

    /**
     * Copies a configuration node into the JSON the backup is written as: every map, list and value the record holds,
     * so a record this command does not know the shape of still reaches the backup intact.
     *
     * @param node the node to copy
     * @return its JSON form
     */
    private static JsonElement toJson(final CommentedConfigurationNode node) {
        if (node.isList()) {
            final JsonArray array = new JsonArray();
            for (final CommentedConfigurationNode child : node.childrenList()) {
                array.add(toJson(child));
            }
            return array;
        }
        if (node.isMap()) {
            final JsonObject object = new JsonObject();
            for (final Map.Entry<Object, CommentedConfigurationNode> child : node.childrenMap().entrySet()) {
                object.add(String.valueOf(child.getKey()), toJson(child.getValue()));
            }
            return object;
        }
        final Object raw = node.raw();
        if (raw == null) {
            return JsonNull.INSTANCE;
        }
        if (raw instanceof Number) {
            return new JsonPrimitive((Number) raw);
        }
        if (raw instanceof Boolean) {
            return new JsonPrimitive((Boolean) raw);
        }
        return new JsonPrimitive(String.valueOf(raw));
    }

    /**
     * Resolves a typed name or UUID to the records it answers to, without guessing.
     *
     * @param search the name or UUID as typed
     * @return every record that matches exactly, so the caller can refuse an empty or an ambiguous answer
     */
    private List<UUID> resolve(final String search) {
        final List<UUID> matches = new ArrayList<>();
        final IUserMap users = ess.getUsers();
        try {
            final UUID uuid = UUID.fromString(search.trim());
            if (users.getAllUserUUIDs().contains(uuid)) {
                matches.add(uuid);
            }
            return matches;
        } catch (final IllegalArgumentException notAUuid) {
            // Not a UUID, so the name is resolved exactly and case-insensitively below.
        }
        for (final Map.Entry<String, UUID> entry : users.getNameCache().entrySet()) {
            if (entry.getKey().equalsIgnoreCase(search)) {
                matches.add(entry.getValue());
            }
        }
        return matches;
    }

    /** Who ran the reset, as the audit line and the backup name them. */
    private static String actor(final CommandSource sender) {
        return sender.isPlayer() ? senderName(sender) + " (" + sender.getPlayer().getUniqueId() + ")" : senderName(sender);
    }

    /** Who ran the reset, as one line to a player names them. */
    private static String senderName(final CommandSource sender) {
        return sender.isPlayer() ? sender.getPlayer().getName() : Console.NAME;
    }

    /** The sender's UUID, or null for the console, so a self reset is not announced to the sender as well. */
    private static UUID senderId(final CommandSource sender) {
        return sender.isPlayer() ? sender.getPlayer().getUniqueId() : null;
    }

    /**
     * Sends one line to a sender that may have logged out since the sequence started: a player who is gone is not
     * looked up, because a sequence outliving its sender must not bring a user record back into memory.
     *
     * @param sender the sender to tell
     * @param tlKey the translation key
     * @param args the message arguments
     */
    private void tell(final CommandSource sender, final String tlKey, final Object... args) {
        final CommandSender base = sender.getSender();
        if (base instanceof Player && !((Player) base).isOnline()) {
            return;
        }
        sender.sendTl(tlKey, args);
    }

    /** One sender's live sequence: the player it will erase and the step it is waiting on. */
    private static final class Sequence {
        private final String key;
        private final CommandSource sender;
        private final UUID targetId;
        private final String targetName;
        private final boolean named;
        private int step = 1;

        private Sequence(final String key, final CommandSource sender, final UUID targetId, final String targetName,
                         final boolean named) {
            this.key = key;
            this.sender = sender;
            this.targetId = targetId;
            this.targetName = targetName;
            this.named = named;
        }

        private int totalSteps() {
            return this.named ? NAMED_STEPS : SELF_STEPS;
        }

        private String requiredNode() {
            return this.named ? OTHERS_NODE : SELF_NODE;
        }

        private String uuidPrefix() {
            return this.targetId.toString().substring(0, UUID_PREFIX_LENGTH);
        }
    }
}
