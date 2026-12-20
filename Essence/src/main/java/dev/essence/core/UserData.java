package dev.essence.core;

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceUserConfiguration;
import dev.essence.core.config.entities.CommandCooldown;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.config.holders.UserConfigHolder;
import dev.essence.core.config.reload.UserDataCandidate;
import dev.essence.core.userstorage.ModernUserMap;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.StringUtil;
import com.google.common.base.Charsets;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.services.mail.MailMessage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Pattern;

public abstract class UserData extends PlayerExtension implements IConf {
    protected final transient Essence ess;
    private final EssenceUserConfiguration config;
    private UserConfigHolder holder;
    private BigDecimal money;

    protected UserData(final Player base, final IEssence ess) {
        super(base);
        this.ess = (Essence) ess;
        final File folder = new File(ess.getDataFolder(), "userdata");
        // mkdirs() may return false if another thread created the folder concurrently,
        // so fall back to checking whether the directory now exists to avoid a race.
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
            throw new RuntimeException("Unable to create userdata folder!");
        }

        config = new EssenceUserConfiguration(base.getName(), base.getUniqueId(), new File(folder, base.getUniqueId() + ".yml"));
        config.setSaveHook(() -> {
            config.setRootHolder(UserConfigHolder.class, holder);
        });
        reloadConfig();

        if (config.getUsername() == null) {
            config.setUsername(getLastAccountName());
        }
    }

    public final void reset() {
        // Deleting through the configuration closes it under the monitor a queued write takes, so a write that was
        // already scheduled cannot put the player's data back, and a save from an instance still in someone's hands
        // is dropped instead of recreating the file.
        if (!config.deleteFile()) {
            ess.getLogger().warning("Unable to delete data file for " + config.getFile().getName());
        }
        if (config.getUsername() != null) {
            // The configuration behind this user is closed now, so no cache may hand the same instance out again:
            // invalidate drops it from the user cache and removeCache from the online one.
            final ModernUserMap users = (ModernUserMap) ess.getUsers();
            users.invalidate(config.getUuid());
            users.removeCache(config.getUuid());
            if (isNPC()) {
                final String name = ess.getSettings().isSafeUsermap() ? StringUtil.safeString(config.getUsername()) : config.getUsername();
                final UUID namedNpc = UUID.nameUUIDFromBytes(("NPC:" + name).getBytes(Charsets.UTF_8));
                users.invalidate(namedNpc);
                users.removeCache(namedNpc);
            }
        }
    }

    public final void cleanup() {
        config.blockingSave();
        ess.getUsers().removeCache(getConfigUUID());
    }

    @Override
    public final void reloadConfig() {
        config.load();
        try {
            holder = config.getRootNode().get(UserConfigHolder.class);
        } catch (Throwable e) {
            holder = loadDefaultsFromCorruptFile(e);
        }
        money = _getMoney();
    }

    /**
     * Parses this player's userdata file into a candidate the reload may swap in, without touching the record the
     * server is running on and without writing, renaming or backing up the file.
     *
     * <p>A file that does not parse, or that the reader cannot map onto a record, is refused here with the file and
     * line the parser names, so the player keeps the record they had and the file keeps the bytes it had. This is the
     * path {@code /essence reload homes} uses; the startup path stays {@link #reloadConfig()}, which sets an
     * unparseable file aside.</p>
     *
     * @return the parsed candidate, ready to apply
     * @throws ConfigCandidateException when the file is missing, does not parse or cannot be mapped
     */
    public final UserDataCandidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode candidate = this.config.readCandidate();
        try {
            return new UserDataCandidate(this, candidate, candidate.get(UserConfigHolder.class));
        } catch (final SerializationException unmappable) {
            throw new ConfigCandidateException(ConfigProblem.of(this.config.getFile(), null,
                    "a userdata file the reader can map", unmappable.getMessage()));
        }
    }

    /**
     * The record this player is running on, for a reload that wants to know whether a file it read would change
     * anything.
     *
     * @return the running node
     */
    public final CommentedConfigurationNode liveNode() {
        return this.config.getRootNode();
    }

    /**
     * Makes a candidate this player's record. Called on the server thread with a candidate the reader accepted, so the
     * only work left is the assignment: the balance is re-derived from the new record under the same rules a load uses.
     *
     * @param candidate what {@link #readCandidate()} returned for this player
     */
    public final void applyCandidate(final UserDataCandidate candidate) {
        this.config.swap(candidate.node());
        this.holder = candidate.holder();
        this.money = _getMoney();
    }

    /**
     * Replaces an unreadable userdata file with default data, mirroring what the main config does
     * with a broken file: the file is renamed to {@code <name>.corrupt.<timestamp>} and kept, so an
     * admin still has the bytes to restore a balance by hand. The rename has to succeed before we
     * continue, because the next save would otherwise overwrite the only copy of that data.
     */
    private UserConfigHolder loadDefaultsFromCorruptFile(final Throwable cause) {
        final File file = config.getFile();
        final File corrupt = new File(file.getAbsolutePath() + ".corrupt." + System.currentTimeMillis());
        if (!file.renameTo(corrupt)) {
            ess.getLogger().log(Level.SEVERE, "Error while reading user config: " + file.getName() + " could not be read and could not be moved aside, so it has been left untouched.", cause);
            throw new RuntimeException(cause);
        }
        ess.getLogger().log(Level.WARNING, "Error while reading user config: " + file.getName() + " could not be read, so this player starts with default data. The unreadable file has been renamed to " + corrupt.getName() + " and kept so an admin can recover it by hand.", cause);
        config.load();
        try {
            return config.getRootNode().get(UserConfigHolder.class);
        } catch (final SerializationException e) {
            ess.getLogger().log(Level.SEVERE, "Error while reading the recovered user config: " + file.getName(), e);
            throw new RuntimeException(e);
        }
    }

    private BigDecimal _getMoney() {
        BigDecimal result = ess.getSettings().getStartingBalance();
        final BigDecimal maxMoney = ess.getSettings().getMaxMoney();
        final BigDecimal minMoney = ess.getSettings().getMinMoney();

        // NPC banks are not actual player banks, as such they do not have player starting balance.
        if (isNPC()) {
            result = BigDecimal.ZERO;
        }

        if (holder.money() != null) {
            result = holder.money();
        }
        if (result.compareTo(maxMoney) > 0) {
            result = maxMoney;
        }
        if (result.compareTo(minMoney) < 0) {
            result = minMoney;
        }
        holder.money(result);

        return holder.money();
    }

    public BigDecimal getMoney() {
        return money;
    }

    /**
     * Sets a balance and serves it only once the player's file holds it.
     *
     * <p>{@link #getMoney()} answers from this object and {@code stopTransaction()} handed the write to a queue that
     * only logs a refusal, so a payment, a sale or a fine moved a balance that {@code /bal} printed and the next start
     * reverted - with the other side of a payment keeping what it was sent.</p>
     *
     * @param value the balance to store
     * @param throwError whether exceeding the maximum is an error rather than a clamp
     * @throws MaxMoneyException when the value exceeds the maximum and {@code throwError} is set
     * @throws IllegalStateException when the file would not keep the balance, leaving the store as it was
     */
    public void setMoney(final BigDecimal value, final boolean throwError) throws MaxMoneyException {
        final BigDecimal maxMoney = ess.getSettings().getMaxMoney();
        final BigDecimal minMoney = ess.getSettings().getMinMoney();
        final BigDecimal previousMoney = this.money;
        final BigDecimal previousHeld = holder.money();
        if (value.compareTo(maxMoney) > 0) {
            if (throwError) {
                throw new MaxMoneyException();
            }
            money = maxMoney;
        } else {
            money = value;
        }
        if (money.compareTo(minMoney) < 0) {
            money = minMoney;
        }
        holder.money(money);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            this.money = previousMoney;
            holder.money(previousHeld);
            resyncNode(refused);
            throw new IllegalStateException("the balance of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
        stopTransaction();
    }

    /**
     * Puts the restored holder back into the node a refused write left the refused value in, so a queued save that
     * copies the node later cannot hand it to a disk that has recovered.
     *
     * @param refused the refusal the caller is about to throw
     */
    private void resyncNode(final Exception refused) {
        try {
            config.setRootHolder(UserConfigHolder.class, holder);
        } catch (final RuntimeException unsyncable) {
            refused.addSuppressed(unsyncable);
        }
    }

    private String getHomeName(String search) {
        if (NumberUtil.isInt(search)) {
            try {
                search = getHomes().get(Integer.parseInt(search) - 1);
            } catch (final NumberFormatException | IndexOutOfBoundsException ignored) {
            }
        }
        return search;
    }

    public Location getHome(final String name) {
        final String search = getHomeName(name);
        final LazyLocation loc = holder.homes().get(search);
        return loc != null ? loc.location() : null;
    }

    /**
     * The world a home is recorded in, whether or not that world is currently loaded.
     *
     * <p>{@link #getHome(String)} cannot answer this: it resolves the recorded location, so a home whose world is
     * not loaded reads as a home that is not set. A caller that has to tell "<i>that home is not set</i>" from
     * "<i>that home is set up for a world that is not loaded</i>" needs the name without resolving it.</p>
     *
     * @param name the home name, or the one-based index into the player's homes
     * @return the recorded world name, or {@code null} when no home by that name exists
     */
    public String getHomeWorld(final String name) {
        final LazyLocation loc = holder.homes().get(getHomeName(name));
        if (loc == null) {
            return null;
        }
        final String worldName = loc.worldName();
        return worldName == null || worldName.isEmpty() ? loc.world() : worldName;
    }

    public boolean hasValidHomes() {
        for (final LazyLocation loc : holder.homes().values()) {
            if (loc != null && loc.location() != null) {
                return true;
            }
        }
        return false;
    }

    public Location getHome(final Location world) {
        if (getHomes().isEmpty()) {
            return null;
        }
        for (final String home : getHomes()) {
            final Location loc = holder.homes().get(home).location();
            if (loc != null && world.getWorld() == loc.getWorld()) {
                return loc;
            }

        }
        return holder.homes().get(getHomes().get(0)).location();
    }

    public List<String> getHomes() {
        return new ArrayList<>(holder.homes().keySet());
    }

    /**
     * Stores a home and serves it only once the player's file holds it.
     *
     * <p>{@code config.save()} hands the write to a queue that only logs a refusal, so {@code /sethome} answered with
     * the coordinates of a home the next start did not have. A refused write puts the previous entry back and
     * throws.</p>
     *
     * @param name the home's name
     * @param loc where it is
     * @throws IllegalStateException when the file would not keep the home, leaving the store as it was
     */
    public void setHome(String name, final Location loc) {
        //Invalid names will corrupt the yaml
        name = StringUtil.safeString(name);
        final LazyLocation previous = holder.homes().get(name);
        holder.homes().put(name, LazyLocation.fromLocation(loc));
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            if (previous == null) {
                holder.homes().remove(name);
            } else {
                holder.homes().put(name, previous);
            }
            resyncNode(refused);
            throw new IllegalStateException("the home '" + name + "' of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public void delHome(final String name) throws Exception {
        String search = getHomeName(name);
        if (!holder.homes().containsKey(search)) {
            search = StringUtil.safeString(search);
        }
        if (holder.homes().containsKey(search)) {
            final LazyLocation removed = holder.homes().remove(search);
            try {
                config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                holder.homes().put(search, removed);
                resyncNode(refused);
                throw new IllegalStateException("the home '" + search + "' of " + getBase().getName()
                        + " could not be removed: " + refused.getMessage(), refused);
            }
        } else {
            throw new TranslatableException("invalidHome", search);
        }
    }

    public void renameHome(final String name, final String newName) throws Exception {
        final LazyLocation location = holder.homes().get(name);
        if (location == null) {
            throw new TranslatableException("invalidHome", name);
        }
        final String target = StringUtil.safeString(newName);
        // Putting the new name over an occupied one destroyed the home that was already there without asking, and the
        // command that did it then said it had renamed one: the target has to be free, and when it is not both homes
        // stay exactly where they were.
        if (holder.homes().containsKey(target)) {
            throw new TranslatableException("homeExists", newName);
        }
        holder.homes().remove(name);
        holder.homes().put(target, location);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.homes().remove(target);
            holder.homes().put(name, location);
            resyncNode(refused);
            throw new IllegalStateException("the home '" + name + "' of " + getBase().getName()
                    + " could not be renamed to '" + target + "': " + refused.getMessage(), refused);
        }
    }

    public boolean hasHome() {
        return !holder.homes().isEmpty();
    }

    public boolean hasHome(final String name) {
        return holder.homes().containsKey(name);
    }

    public String getNickname() {
        return holder.nickname();
    }

    /**
     * Stores the nickname and serves it only once the player's file holds it.
     *
     * <p>{@code /nick} answers with the new name, and every chat line and player-list entry uses it, so a write handed
     * to a queue that only logs a refusal left the server showing a nickname the next start had never had.</p>
     *
     * @param nick the nickname, or {@code null} to clear it
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setNickname(final String nick) {
        final String previous = holder.nickname();
        holder.nickname(nick);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.nickname(previous);
            resyncNode(refused);
            throw new IllegalStateException("the nickname of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public Set<Material> getUnlimited() {
        return holder.unlimited();
    }

    public boolean hasUnlimited(final ItemStack stack) {
        return holder.unlimited().contains(stack.getType());
    }

    /**
     * Stores an unlimited grant and serves it only once the player's file holds it.
     *
     * <p>An unlimited grant is the widest thing a setter here hands out: it lets the player spawn the item without
     * limit, and `/unlimited` gives them a stack of it the moment this returns. A grant the file refused would be
     * served for the session and lost on the next start, with the item still in their inventory.</p>
     *
     * @param stack the item the grant is for
     * @param state whether the grant is on
     * @throws IllegalStateException when the file would not keep it, leaving the grant exactly as it was
     */
    public void setUnlimited(final ItemStack stack, final boolean state) {
        final boolean wasUpdated;
        if (state) {
            wasUpdated = holder.unlimited().add(stack.getType());
        } else {
            wasUpdated = holder.unlimited().remove(stack.getType());
        }

        if (!wasUpdated) {
            return;
        }

        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            if (state) {
                holder.unlimited().remove(stack.getType());
            } else {
                holder.unlimited().add(stack.getType());
            }
            resyncNode(refused);
            throw new IllegalStateException("the unlimited list of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public void clearAllPowertools() {
        final Map<String, List<String>> previous = new HashMap<>(holder.powertools());
        holder.powertools().clear();
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.powertools().putAll(previous);
            resyncNode(refused);
            throw new IllegalStateException("the powertools of " + getBase().getName() + " could not be cleared: "
                    + refused.getMessage(), refused);
        }
    }

    public List<String> getPowertool(final ItemStack stack) {
        return getPowertool(stack.getType());
    }

    public List<String> getPowertool(final Material material) {
        return holder.powertools().get(material.name().toLowerCase(Locale.ENGLISH));
    }

    public void setPowertool(final ItemStack stack, final List<String> commandList) {
        final String key = stack.getType().name().toLowerCase(Locale.ENGLISH);
        final Map<String, List<String>> powertools = holder.powertools();
        final boolean hadCommands = powertools.containsKey(key);
        final List<String> previous = powertools.get(key);
        if (commandList == null || commandList.isEmpty()) {
            powertools.remove(key);
        } else {
            powertools.put(key, commandList);
        }
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            if (hadCommands) {
                powertools.put(key, previous);
            } else {
                powertools.remove(key);
            }
            resyncNode(refused);
            throw new IllegalStateException("the powertool for " + stack.getType().name().toLowerCase(Locale.ENGLISH)
                    + " of " + getBase().getName() + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean hasPowerTools() {
        return !holder.powertools().isEmpty();
    }

    public Map<String, List<String>> getAllPowertools() {
        return holder.powertools();
    }

    public Location getLastLocation() {
        final LazyLocation lastLocation = holder.lastLocation();
        return lastLocation != null ? lastLocation.location() : null;
    }

    /**
     * Records where the player was before a teleport, which is the point {@code /back} returns them to.
     *
     * <p>A record, not a payment and not a limit: it never throws and never refuses the teleport that produced it. It
     * writes through the refusing path and, on a refusal, names the player and the failure in the log - the queued
     * write it replaced reported the refusal as a pool thread's ERROR with an empty subject, which is not a line an
     * operator can find a person for. The point stays in memory for this session, so {@code /back} answers for the
     * session it was made in either way.</p>
     *
     * <p>The point is set on the calling thread, before the hop to the primary thread, on purpose: a second teleport in
     * the same tick reads it from {@link #getLastLocation()} and has to see it. The write itself is marshalled on the
     * primary thread because a holder is serialised by walking its maps and that is the thread which mutates them.</p>
     *
     * @param loc the point to return to, ignored when null or in no world
     */
    public void setLastLocation(final Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return;
        }
        holder.lastLocation(loc);
        this.writeBackPoint("last location");
    }

    public Location getLogoutLocation() {
        final LazyLocation logoutLocation = holder.logoutLocation();
        return logoutLocation != null ? logoutLocation.location() : null;
    }

    /**
     * Records where the player logged out, the other point {@code /back} can return them to.
     *
     * <p>Same shape and same reason as {@link #setLastLocation(Location)}: a record that never throws and never refuses
     * the teleport or the quit that produced it, written through the refusing path so a refusal names the player.</p>
     *
     * @param loc the point to return to, ignored when null or in no world
     */
    public void setLogoutLocation(final Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return;
        }
        holder.logoutLocation(loc);
        this.writeBackPoint("logout location");
    }

    /**
     * Writes the {@code /back} point through the refusing path on the primary thread, naming the player if it is refused.
     *
     * @param what which of the two points is being written, for the log line
     */
    private void writeBackPoint(final String what) {
        final Runnable write = () -> {
            try {
                config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                ess.getLogger().log(Level.WARNING, "the " + what + " of " + getBase().getName()
                        + " could not be written and is kept for this session only: " + refused.getMessage(), refused);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            write.run();
            return;
        }
        ess.scheduleSyncDelayedTask(write);
    }

    /**
     * Gets the world this player was last seen in, as last recorded.
     *
     * <p>This is a cache of one observation, not the authority for where the player is: ask
     * {@link org.bukkit.entity.Player#getWorld()} for that. It answers where the player was the last time they changed
     * worlds, and null for a player whose world has not changed since the field was added.</p>
     *
     * @return the world name, or null when it has never been recorded
     */
    public String getLastWorldSeen() {
        return holder.lastWorldSeen();
    }

    /**
     * Records the world this player was seen in.
     *
     * @param worldName the world name, ignored when null or empty
     */
    public void setLastWorldSeen(final String worldName) {
        if (worldName == null || worldName.isEmpty()) {
            return;
        }
        holder.lastWorldSeen(worldName);
        config.save();
    }

    public long getLastTeleportTimestamp() {
        return holder.timestamps().lastTeleport();
    }

    /**
     * Records when the player was last teleported, and keeps the stamp in memory when the file will not take it.
     *
     * <p>A cooldown is a limit, not a payment: a limit the file refuses must not cost the player the teleport they
     * asked for, so this never throws. It writes through the refusing path and, on a refusal, names the player and the
     * failure in the log instead - the queued write it replaced reported the refusal as a pool thread's ERROR with no
     * name in it, which is what a field run caught. The stamp stays in memory for this session and the next save that
     * succeeds carries it to the file.</p>
     *
     * <p>The write is marshalled on the server's primary thread even when a teleport charges its cooldown from the
     * async pool: a holder is serialised by walking its maps, and the primary thread is the one that mutates them.</p>
     *
     * <p>The stamp itself is set on the calling thread, before that hop, on purpose: a second teleport in the same tick
     * reads it from {@link #getLastTeleportTimestamp()} and has to see it. Moving the assignment onto the scheduled task
     * would let that read see the previous stamp, and no test would catch it.</p>
     *
     * @param time the epoch millisecond the teleport happened
     */
    public void setLastTeleportTimestamp(final long time) {
        holder.timestamps().lastTeleport(time);
        final Runnable write = () -> {
            try {
                config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                ess.getLogger().log(Level.WARNING, "the teleport stamp of " + getBase().getName()
                        + " could not be written and is kept for this session only: " + refused.getMessage(), refused);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            write.run();
            return;
        }
        ess.scheduleSyncDelayedTask(write);
    }

    public long getLastHealTimestamp() {
        return holder.timestamps().lastHeal();
    }

    public void setLastHealTimestamp(final long time) {
        holder.timestamps().lastHeal(time);
        final Runnable write = () -> {
            try {
                config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                ess.getLogger().log(Level.WARNING, "the heal stamp of " + getBase().getName()
                        + " could not be written and is kept for this session only: " + refused.getMessage(), refused);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            write.run();
            return;
        }
        ess.scheduleSyncDelayedTask(write);
    }

    public String getJail() {
        return holder.jail();
    }

    public void setJail(final String jail) {
        final String previous = holder.jail();
        holder.jail(jail);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.jail(previous);
            resyncNode(refused);
            throw new IllegalStateException("the jail of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    /**
     * @deprecated Mails are no longer just strings, this method is therefore misleading.
     */
    @Deprecated
    public List<String> getMails() {
        final List<String> list = new ArrayList<>();
        if (getMailAmount() != 0) {
            for (MailMessage mail : getMailMessages()) {
                // I hate this code btw
                list.add(mail.isLegacy() ? mail.getMessage() : ChatColor.GOLD + "[" + ChatColor.RESET + mail.getSenderUsername() + ChatColor.GOLD + "] " + ChatColor.RESET + mail.getMessage());
            }
        }
        return list;
    }

    /**
     * @deprecated This method does not support the new mail system and will fail at runtime.
     */
    @Deprecated
    public void setMails(List<String> mails) {
        throw new UnsupportedOperationException("UserData#setMails(List<String>) is deprecated and can no longer be used. Please tell the plugin author to update this!");
    }

    public int getMailAmount() {
        if (holder.mail() == null) {
            return 0;
        }

        int amount = 0;
        for (MailMessage element : holder.mail()) {
            if (!element.isExpired()) {
                amount++;
            }
        }
        return amount;
    }

    public int getUnreadMailAmount() {
        if (holder.mail() == null || holder.mail().isEmpty()) {
            return 0;
        }

        int unread = 0;
        for (MailMessage element : holder.mail()) {
            if (!element.isRead() && !element.isExpired()) {
                unread++;
            }
        }
        return unread;
    }

    /**
     * @deprecated This method does not support the new mail system and should not be used.
     */
    @Deprecated
    abstract void addMail(final String mail);

    public ArrayList<MailMessage> getMailMessages() {
        return new ArrayList<>(holder.mail());
    }

    /**
     * Stores a mailbox and serves it only once the player's file holds it.
     *
     * <p>{@code config.save()} hands the write to a queue that only logs a refusal, so {@code /mail send} reported a
     * delivery the next start had never heard of - and the recipient had already read the message. A refused write
     * puts the previous mailbox back and throws.</p>
     *
     * @param messages the mailbox, or {@code null} for an empty one
     * @throws IllegalStateException when the file would not keep the mailbox, leaving the store as it was
     */
    public void setMailList(final ArrayList<MailMessage> messages) {
        final ArrayList<MailMessage> previous = holder.mail() == null ? null : new ArrayList<>(holder.mail());
        holder.mail(messages);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.mail(previous);
            resyncNode(refused);
            throw new IllegalStateException("the mailbox of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean isTeleportEnabled() {
        return holder.teleportEnabled();
    }

    /**
     * Stores the teleport setting and serves it only once the player's file holds it.
     *
     * <p>A player who turns teleports off and is told so must not be teleported by the next start's setting, and the
     * one who turned them on must not be refused because the file never kept the permission.</p>
     *
     * @param set whether teleports are allowed for this player
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setTeleportEnabled(final boolean set) {
        final boolean previous = holder.teleportEnabled();
        holder.teleportEnabled(set);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.teleportEnabled(previous);
            resyncNode(refused);
            throw new IllegalStateException("the teleport setting of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean isAutoTeleportEnabled() {
        return holder.teleportAuto();
    }

    /**
     * Stores auto-teleport and serves it only once the player's file holds it.
     *
     * @param set whether the player accepts teleport requests
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setAutoTeleportEnabled(final boolean set) {
        final boolean previous = holder.teleportAuto();
        holder.teleportAuto(set);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.teleportAuto(previous);
            resyncNode(refused);
            throw new IllegalStateException("the auto-teleport setting of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    @Deprecated
    public void setIgnoredPlayers(final List<String> players) {
        final List<UUID> uuids = new ArrayList<>();
        for (final String player : players) {
            final User user = ess.getOfflineUser(player);
            if (user == null) {
                return;
            }
            uuids.add(user.getBase().getUniqueId());
        }
        setIgnoredPlayerUUIDs(uuids);
    }

    public void setIgnoredPlayerUUIDs(final List<UUID> players) {
        holder.ignore(players);
        config.save();
    }

    @Deprecated
    public boolean isIgnoredPlayer(final String userName) {
        final IUser user = ess.getUser(userName);
        if (user == null || !user.getBase().isOnline()) {
            return false;
        }
        return isIgnoredPlayer(user);
    }

    public boolean isIgnoredPlayer(final IUser user) {
        return holder.ignore().contains(user.getBase().getUniqueId()) && !user.isIgnoreExempt();
    }

    public List<UUID> _getIgnoredPlayers() {
        return holder.ignore();
    }

    public void setIgnoredPlayer(final IUser user, final boolean set) {
        final UUID uuid = user.getBase().getUniqueId();
        final List<UUID> ignored = holder.ignore();
        final boolean wasIgnored = ignored.contains(uuid);
        if (set) {
            if (!wasIgnored) {
                ignored.add(uuid);
            }
        } else {
            ignored.remove(uuid);
        }
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            if (wasIgnored) {
                if (!ignored.contains(uuid)) {
                    ignored.add(uuid);
                }
            } else {
                ignored.remove(uuid);
            }
            resyncNode(refused);
            throw new IllegalStateException("the ignore list of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean isGodModeEnabled() {
        return holder.godMode();
    }

    /**
     * Stores god mode and serves it only once the player's file holds it.
     *
     * <p>A player who was invulnerable for a session the file says nothing about is the worst of the toggles to keep
     * in memory only: nothing on the server records that they were ever protected.</p>
     *
     * @param set whether god mode is on
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setGodModeEnabled(final boolean set) {
        final boolean previous = holder.godMode();
        holder.godMode(set);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.godMode(previous);
            resyncNode(refused);
            throw new IllegalStateException("god mode of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean isFlyModeEnabled() {
        return holder.flyMode();
    }

    /**
     * Stores fly mode and serves it only once the player's file holds it.
     *
     * <p>Flight is a permission the player keeps across a restart, so a session that flies on a setting the file never
     * took is taken away on the next start with nothing explaining why. `/fly` applies the Bukkit state from this
     * store, which is why the store is written first there.</p>
     *
     * @param set whether fly mode is on
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setFlyModeEnabled(final boolean set) {
        final boolean previous = holder.flyMode();
        holder.flyMode(set);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.flyMode(previous);
            resyncNode(refused);
            throw new IllegalStateException("fly mode of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean getMuted() {
        return holder.muted();
    }

    public boolean isMuted() {
        return getMuted();
    }

    /**
     * Silences or unsilences a player, and serves the silence only once their file holds it.
     *
     * <p>{@link #setMuteState(boolean, String, long)} is the whole mute in one write and is what {@code /mute} calls;
     * this one exists for the callers that change the flag alone, and it writes through for the same reason.</p>
     *
     * @param set whether the player is silenced
     * @throws IllegalStateException when the file would not keep the flag, leaving the store as it was
     */
    public void setMuted(final boolean set) {
        final boolean previous = holder.muted();
        holder.muted(set);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.muted(previous);
            resyncNode(refused);
            throw new IllegalStateException("the mute flag of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    /**
     * Records a silence - the flag, the reason a client shows and the deadline the chat gate reads - as one write.
     *
     * <p>Three queued writes for one mute meant a refused file could keep the flag with no deadline that ever ends it,
     * and {@code /mute} reporting a silence the next start lifted.</p>
     *
     * @param muted whether the player is silenced
     * @param reason why, or {@code null} for a mute without one
     * @param muteTimeout when the silence ends, or zero for none
     * @throws IllegalStateException when the file would not keep the silence, leaving the store as it was
     */
    public void setMuteState(final boolean muted, final String reason, final long muteTimeout) {
        final boolean previousMuted = holder.muted();
        final String previousReason = holder.muteReason();
        final long previousTimeout = holder.timestamps().mute();
        holder.muted(muted);
        holder.muteReason(reason);
        holder.timestamps().mute(muteTimeout);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.muted(previousMuted);
            holder.muteReason(previousReason);
            holder.timestamps().mute(previousTimeout);
            resyncNode(refused);
            throw new IllegalStateException("the mute of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public String getMuteReason() {
        return holder.muteReason();
    }

    public void setMuteReason(final String reason) {
        final String previous = holder.muteReason();
        holder.muteReason(reason);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.muteReason(previous);
            resyncNode(refused);
            throw new IllegalStateException("the mute reason of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean hasMuteReason() {
        return holder.muteReason() != null;
    }

    public long getMuteTimeout() {
        return holder.timestamps().mute();
    }

    public void setMuteTimeout(final long time) {
        final long previous = holder.timestamps().mute();
        holder.timestamps().mute(time);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.timestamps().mute(previous);
            resyncNode(refused);
            throw new IllegalStateException("the mute deadline of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean isJailed() {
        return holder.jailed();
    }

    public void setJailed(final boolean set) {
        holder.jailed(set);
        config.save();
    }

    /**
     * Records a sentence - the cell, the flag and both clocks the deadline is measured on - and leaves the store
     * holding it only once the player's file holds it.
     *
     * <p>{@link #setJailed(boolean)} and the two deadline setters hand their write to a queue that only logs a refusal,
     * so {@code /jail} gave a sentence the file never kept: the player was teleported into the cell, the admin was told
     * they were serving time, and the next start read a free player out of the file. Three queued writes for one
     * sentence could also leave the flag without the deadline that ends it, which is a permanent punishment. The four
     * fields are written as one here, and a refused write puts all of them back.</p>
     *
     * @param jailed whether the player is serving a sentence
     * @param cell the cell the player is held in, or {@code null} when the sentence is over
     * @param jailTimeout the wall-clock deadline, or zero for none
     * @param onlineJailedTime the played-tick clock the deadline is measured on, or zero when it is the wall clock
     * @throws IllegalStateException when the file would not keep the sentence, leaving the store as it was
     */
    public void setJailState(final boolean jailed, final String cell, final long jailTimeout, final long onlineJailedTime) {
        final boolean wasJailed = holder.jailed();
        final String wasCell = holder.jail();
        final long wasTimeout = holder.timestamps().jail();
        final long wasOnline = holder.timestamps().onlineJail();
        holder.jailed(jailed);
        holder.jail(cell);
        holder.timestamps().jail(jailTimeout);
        holder.timestamps().onlineJail(onlineJailedTime);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.jailed(wasJailed);
            holder.jail(wasCell);
            holder.timestamps().jail(wasTimeout);
            holder.timestamps().onlineJail(wasOnline);
            // The refused sentence is still in the node this call put it in, and a queued save copies that node: put the
            // restored holder back into it, or a disk that recovers picks the sentence up after the sender was told it
            // had been refused. The node is a copy of the holder and can fail its own serialisation, which the refusal
            // this throw carries then keeps as a suppressed cause rather than losing.
            resyncNode(refused);
            throw new IllegalStateException("the jail sentence of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public boolean toggleJailed() {
        final boolean ret = !isJailed();
        setJailed(ret);
        return ret;
    }

    public long getJailTimeout() {
        return holder.timestamps().jail();
    }

    public void setJailTimeout(final long time) {
        holder.timestamps().jail(time);
        config.save();
    }

    public long getOnlineJailedTime() {
        return holder.timestamps().onlineJail();
    }

    public void setOnlineJailedTime(long onlineJailed) {
        holder.timestamps().onlineJail(onlineJailed);
        config.save();
    }

    public long getLastLogin() {
        return holder.timestamps().login();
    }

    /**
     * Records when the player's session started, and serves it only once their file holds it.
     *
     * <p>{@code /seen} answers with this value and the inactivity thresholds {@code /essence cleanup} reads are measured
     * from it, so a queued write that only logs a refusal left both answering about a session the next start
     * overwrote.</p>
     *
     * @param time when the session started
     * @throws IllegalStateException when the file would not keep the record, leaving the store as it was
     */
    public void setLastLogin(final long time) {
        final long previous = holder.timestamps().login();
        final String previousIp = holder.ipAddress();
        holder.timestamps().login(time);
        if (base.getAddress() != null && base.getAddress().getAddress() != null) {
            holder.ipAddress(base.getAddress().getAddress().getHostAddress());
        }
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.timestamps().login(previous);
            holder.ipAddress(previousIp);
            resyncNode(refused);
            throw new IllegalStateException("the login of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public long getLastLogout() {
        return holder.timestamps().logout();
    }

    public void setLastLogout(final long time) {
        final long previous = holder.timestamps().logout();
        holder.timestamps().logout(time);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.timestamps().logout(previous);
            resyncNode(refused);
            throw new IllegalStateException("the logout of " + getBase().getName() + " could not be written: "
                    + refused.getMessage(), refused);
        }
    }

    public String getLastLoginAddress() {
        return holder.ipAddress();
    }

    public boolean isAfk() {
        return holder.afk();
    }

    public void _setAfk(final boolean set) {
        holder.afk(set);
        config.save();
    }

    public String getGeoLocation() {
        return holder.geolocation();
    }

    public void setGeoLocation(final String geolocation) {
        holder.geolocation(geolocation);
        config.save();
    }

    public boolean isSocialSpyEnabled() {
        return holder.socialSpy();
    }

    /**
     * Stores the social-spy setting and serves it only once the player's file holds it.
     *
     * <p>The moderator is told the toggle is on and the chat they were promised repeats to their spies, so a queued
     * write that only logged a refusal left them watching a channel the next start had switched off.</p>
     *
     * @param status whether social spy is on
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setSocialSpyEnabled(final boolean status) {
        final boolean previous = holder.socialSpy();
        holder.socialSpy(status);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.socialSpy(previous);
            resyncNode(refused);
            throw new IllegalStateException("the social-spy setting of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean isNPC() {
        return holder.npc();
    }

    public void setNPC(final boolean set) {
        holder.npc(set);
        config.save();
    }

    public String getLastAccountName() {
        return holder.lastAccountName();
    }

    public void setLastAccountName(final String lastAccountName) {
        if (getLastAccountName() != null && !getLastAccountName().equals(lastAccountName)) {
            final List<String> usernames = holder.pastUsernames();
            usernames.add(0, getLastAccountName());
            holder.pastUsernames(usernames);
        }
        holder.lastAccountName(lastAccountName);
        config.save();
    }

    public boolean arePowerToolsEnabled() {
        return holder.powerToolsEnabled();
    }

    /**
     * Stores whether power tools are live and serves it only once the player's file holds it.
     *
     * <p>The toggle is what makes a bound tool do anything, so a write the queue dropped leaves a player binding tools
     * that stop working at the next start with nothing said in between.</p>
     *
     * @param set whether power tools are enabled
     * @throws IllegalStateException when the file would not keep it, leaving the store as it was
     */
    public void setPowerToolsEnabled(final boolean set) {
        final boolean previous = holder.powerToolsEnabled();
        holder.powerToolsEnabled(set);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.powerToolsEnabled(previous);
            resyncNode(refused);
            throw new IllegalStateException("the power-tool setting of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean togglePowerToolsEnabled() {
        final boolean ret = !arePowerToolsEnabled();
        setPowerToolsEnabled(ret);
        return ret;
    }

    public long getKitTimestamp(String name) {
        name = name.replace('.', '_').replace('/', '_').toLowerCase(Locale.ENGLISH);
        if (holder.timestamps().kits() != null && holder.timestamps().kits().containsKey(name)) {
            return holder.timestamps().kits().get(name);
        }
        return 0L;
    }

    public void setKitTimestamp(String name, final long time) {
        final String key = name.replace('.', '_').replace('/', '_').toLowerCase(Locale.ENGLISH);
        final Map<String, Long> kits = holder.timestamps().kits();
        final boolean hadTime = kits.containsKey(key);
        final Long previous = kits.get(key);
        kits.put(key, time);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            if (hadTime) {
                kits.put(key, previous);
            } else {
                kits.remove(key);
            }
            resyncNode(refused);
            throw new IllegalStateException("the use time of the kit '" + key + "' for " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public List<CommandCooldown> getCooldownsList() {
        return holder.timestamps().commandCooldowns();
    }

    public Map<Pattern, Long> getCommandCooldowns() {
        final Map<Pattern, Long> map = new HashMap<>();
        for (final CommandCooldown c : getCooldownsList()) {
            if (c == null || c.isIncomplete()) {
                // stupid solution to stupid problem
                continue;
            }
            map.put(c.pattern(), c.value());
        }
        return map;
    }

    public Date getCommandCooldownExpiry(final String label) {
        for (CommandCooldown cooldown : getCooldownsList()) {
            if (cooldown == null || cooldown.isIncomplete()) {
                // stupid solution to stupid problem
                continue;
            }
            if (cooldown.pattern().matcher(label).matches()) {
                return new Date(cooldown.value());
            }
        }
        return null;
    }

    public void addCommandCooldown(final Pattern pattern, final Date expiresAt, final boolean save) {
        final CommandCooldown cooldown = new CommandCooldown();
        cooldown.pattern(pattern);
        cooldown.value(expiresAt.getTime());
        if (cooldown.isIncomplete()) {
            return;
        }
        final List<CommandCooldown> cooldowns = holder.timestamps().commandCooldowns();
        cooldowns.add(cooldown);
        if (!save) {
            // A cooldown the server keeps in memory only has no file to agree with, so there is nothing to refuse.
            return;
        }
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            cooldowns.remove(cooldowns.size() - 1);
            resyncNode(refused);
            throw new IllegalStateException("the command cooldown of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean clearCommandCooldown(final Pattern pattern) {
        if (holder.timestamps().commandCooldowns().isEmpty()) {
            return false; // false for no modification
        }

        if (getCooldownsList().removeIf(cooldown -> cooldown != null && !cooldown.isIncomplete() && cooldown.pattern().equals(pattern))) {
            save();
            return true;
        }
        return false;
    }

    public boolean isAcceptingPay() {
        return holder.acceptingPay();
    }

    public void setAcceptingPay(final boolean acceptingPay) {
        final boolean previous = holder.acceptingPay();
        holder.acceptingPay(acceptingPay);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.acceptingPay(previous);
            resyncNode(refused);
            throw new IllegalStateException("the pay toggle of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean isPromptingPayConfirm() {
        return holder.confirmPay() != null ? holder.confirmPay() : ess.getSettings().isConfirmCommandEnabledByDefault("pay");
    }

    public void setPromptingPayConfirm(final boolean prompt) {
        final Boolean previous = holder.confirmPay();
        holder.confirmPay(prompt);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.confirmPay(previous);
            resyncNode(refused);
            throw new IllegalStateException("the pay confirmation of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean isPromptingClearConfirm() {
        return holder.confirmClear() != null ? holder.confirmClear() : ess.getSettings().isConfirmCommandEnabledByDefault("clearinventory");
    }

    public void setPromptingClearConfirm(final boolean prompt) {
        final Boolean previous = holder.confirmClear();
        holder.confirmClear(prompt);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.confirmClear(previous);
            resyncNode(refused);
            throw new IllegalStateException("the clear confirmation of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public boolean isLastMessageReplyRecipient() {
        return holder.lastMessageReplyRecipient() != null ? holder.lastMessageReplyRecipient() : ess.getSettings().isLastMessageReplyRecipient();
    }

    public void setLastMessageReplyRecipient(final boolean enabled) {
        holder.lastMessageReplyRecipient(enabled);
        save();
    }

    public boolean isBaltopExcludeCache() {
        return holder.baltopExempt();
    }

    public void setBaltopExemptCache(boolean baltopExempt) {
        final boolean previous = holder.baltopExempt();
        holder.baltopExempt(baltopExempt);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.baltopExempt(previous);
            resyncNode(refused);
            throw new IllegalStateException("the baltop exemption of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public List<String> getPastUsernames() {
        return holder.pastUsernames();
    }

    public void addPastUsername(String username) {
        final List<String> usernames = holder.pastUsernames();
        usernames.add(0, username);
        holder.pastUsernames(usernames);
        config.save();
    }

    public boolean isShouting() {
        if (holder.shouting() == null) {
            holder.shouting(ess.getSettings().isShoutDefault());
        }
        return holder.shouting();
    }

    public void setShouting(boolean shouting) {
        final Boolean previous = holder.shouting();
        holder.shouting(shouting);
        try {
            config.writeNow();
        } catch (final ConfigurateException | RuntimeException refused) {
            holder.shouting(previous);
            resyncNode(refused);
            throw new IllegalStateException("the shout setting of " + getBase().getName()
                    + " could not be written: " + refused.getMessage(), refused);
        }
    }

    public UUID getConfigUUID() {
        return config.getUuid();
    }

    public void save() {
        config.save();
    }

    public void startTransaction() {
        config.startTransaction();
    }

    public void stopTransaction() {
        config.stopTransaction();
    }

    public void setConfigProperty(String node, Object object) {
        setConfigPropertyRaw("info." + node, object);
    }

    public void setConfigPropertyRaw(String node, Object object) {
        config.setRaw(node, object);
        config.save();
    }

    public Set<String> getConfigKeys() {
        return ConfigurateUtil.getKeys(config.getSection("info"));
    }

    public Map<String, Object> getConfigMap() {
        return ConfigurateUtil.getRawMap(config.getSection("info"));
    }

    public Map<String, Object> getConfigMap(final String node) {
        return ConfigurateUtil.getRawMap(config.getSection("info." + node));
    }
}
