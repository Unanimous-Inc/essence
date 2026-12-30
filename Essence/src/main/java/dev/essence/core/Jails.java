package dev.essence.core;

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.modules.CoreModule;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.PluginManager;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Jails implements dev.essence.legacy.api.IJails {
    private static boolean enabled = false;
    private final IEssence ess;
    private final EssenceConfiguration config;
    /** The cells being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two edits made at once cannot lose one another. */
    private final Object writeLock = new Object();

    public Jails(final IEssence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), "jail.yml"));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
        checkRegister();
    }

    /**
     * Parses {@code jail.yml} into a candidate without touching the cells the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the cells the plugin serves, with one assignment so a reader that
     * took the previous set never sees a half-built one.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        checkRegister();
        return counts;
    }

    private static Snapshot build(final CommentedConfigurationNode root) {
        final Map<String, LazyLocation> parsed = new HashMap<>();
        final CommentedConfigurationNode section = root.node("jails");
        for (final Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(section).entrySet()) {
            final CommentedConfigurationNode jailNode = entry.getValue();
            final String worldId = jailNode.node("world").getString();
            if (worldId == null || worldId.isEmpty()) {
                continue;
            }
            parsed.put(entry.getKey().toLowerCase(Locale.ENGLISH), new LazyLocation(worldId,
                    jailNode.node("world-name").getString(""), jailNode.node("x").getDouble(),
                    jailNode.node("y").getDouble(), jailNode.node("z").getDouble(),
                    jailNode.node("yaw").getFloat(), jailNode.node("pitch").getFloat()));
        }
        return new Snapshot(Collections.unmodifiableMap(parsed));
    }

    private void registerListeners() {
        enabled = true;
        final PluginManager pluginManager = ess.getServer().getPluginManager();
        final JailListener blockListener = new JailListener();
        pluginManager.registerEvents(blockListener, ess);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.INFO, "Registering Jail listener");
        }
    }

    public void resetListener() {
        enabled = false;
        checkRegister();
    }

    private void checkRegister() {
        if (enabled || getCount() == 0) {
            return;
        }
        if (this.ess instanceof Essence && !((Essence) this.ess).getModules().isEnabled(CoreModule.JAILS)) {
            return;
        }
        registerListeners();
    }

    @Override
    public void startTransaction() {
        config.startTransaction();
    }

    @Override
    public void stopTransaction(final boolean blocking) {
        config.stopTransaction(blocking);
    }

    @Override
    public Location getJail(String jailName) throws Exception {
        if (jailName == null) {
            throw new TranslatableException("jailNotExist");
        }

        jailName = jailName.toLowerCase(Locale.ENGLISH);
        final LazyLocation recorded = this.snapshot.jails.get(jailName);
        if (recorded == null) {
            throw new TranslatableException("jailNotExist");
        }
        final Location location = recorded.location();
        if (location == null) {
            throw new TranslatableException("jailWorldNotExist");
        }
        return location;
    }

    /**
     * Gets the world a cell is recorded in without resolving it, so a world that is not loaded is still named.
     *
     * @param jailName the jail name
     * @return the recorded world name, or null when the cell does not exist
     */
    @Override
    public String getJailWorld(final String jailName) {
        if (jailName == null) {
            return null;
        }
        final LazyLocation recorded = this.snapshot.jails.get(jailName.toLowerCase(Locale.ENGLISH));
        if (recorded == null) {
            return null;
        }
        final String name = recorded.worldName();
        return name == null || name.isEmpty() ? recorded.world() : name;
    }

    @Override
    public Collection<String> getList() throws Exception {
        return new ArrayList<>(this.snapshot.jails.keySet());
    }

    /**
     * Removes a jail, ignoring a name that matches none.
     *
     * <p>This is the 1.0.5 signature. {@link #removeJailIfPresent(String)} is the same removal and says
     * whether there was anything to remove; this one exists because a plugin compiled against 1.0.4 calls
     * {@code removeJail(String)V}, and changing a return type does not break that call at compile time —
     * it breaks it at the first invocation, with {@code NoSuchMethodError}.</p>
     *
     * @param jail the jail to remove
     * @throws Exception if the jail matches but could not be removed
     * @deprecated use {@link #removeJailIfPresent(String)}, which reports whether anything was removed
     */
    @Override
    @Deprecated
    public void removeJail(final String jail) throws Exception {
        removeJailIfPresent(jail);
    }

    /**
     * Removes a jail and returns whether anything was removed.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code jail.yml} may spell the jail
     * {@code Spawn:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve to a
     * virtual node, remove nothing and let the save write the jail back.</p>
     *
     * <p>{@code false} means exactly one thing: no jail of that name exists. A jail that does exist but
     * cannot be taken out of the config throws instead, so a caller that only looks at the boolean is
     * never told "not found" about a jail that is still there.</p>
     *
     * <p>The file is written before the cell stops being served, which is the order {@link #setJail} keeps and
     * this method did not: the cell left the snapshot first and the queued save that followed only logs a
     * refusal, so an admin was told the jail was gone while {@code jail.yml} still named it. The write is made
     * on this thread and a refused one throws, and the node it cleared is put back, because the file the next
     * load reads still holds the cell - a node that lost it would answer the next delete of the same cell with
     * "loaded but not in the config".</p>
     *
     * @param jail the jail to remove
     * @return true if a jail was removed, false if no jail of that name existed
     * @throws Exception if the jail matches but could not be removed
     */
    public boolean removeJailIfPresent(final String jail) throws Exception {
        if (jail == null) {
            return false;
        }

        final String jailName = canonicalName(jail);
        synchronized (this.writeLock) {
            if (this.snapshot.jails.get(jailName) == null) {
                return false;
            }

            final CommentedConfigurationNode cell = configuredJail(jailName);
            final CommentedConfigurationNode stored = cell.copy();
            clearConfiguredJail(cell, jailName);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                cell.from(stored);
                throw refused;
            }
            this.snapshot = this.snapshot.without(jailName);
            return true;
        }
    }

    /**
     * The node a cell is configured under, matched case-insensitively against the keys the file spells.
     *
     * @param jailName the lowercased jail name
     * @return the node holding that cell
     */
    private CommentedConfigurationNode configuredJail(final String jailName) {
        final CommentedConfigurationNode jailsNode = this.config.getSection("jails");
        if (jailsNode == null) {
            throw new IllegalStateException("cannot remove jail " + jailName + ": the config has no jails section");
        }

        for (final Object key : jailsNode.childrenMap().keySet()) {
            if (String.valueOf(key).equalsIgnoreCase(jailName)) {
                return jailsNode.node(key);
            }
        }
        throw new IllegalStateException("cannot remove jail " + jailName + ": it is loaded but not in the config");
    }

    private void clearConfiguredJail(final CommentedConfigurationNode cell, final String jailName) {
        try {
            cell.set(null);
        } catch (final SerializationException ex) {
            Essence.getWrappedLogger().log(Level.SEVERE, ex.getMessage(), ex);
            throw new IllegalStateException("cannot remove jail " + jailName + " from the config", ex);
        }
    }

    @Override
    public void sendToJail(final IUser user, final String jailName, final CompletableFuture<Boolean> future) throws Exception {
        if (jailName == null || jailName.isEmpty()) {
            return;
        }

        final String jail = jailName.toLowerCase(Locale.ENGLISH);
        if (this.snapshot.jails.containsKey(jail)) {
            if (user.getBase().isOnline()) {
                final Location location = this.getJail(jail);
                user.getAsyncTeleport().now(location, false, TeleportCause.COMMAND, future);
                future.thenAccept(success -> runOnPrimaryThread(this.ess, () -> {
                    if (!success) {
                        this.logJailTeleportFailure(user, jail, location);
                        return;
                    }
                    try {
                        user.setJail(jail);
                    } catch (final IllegalStateException refused) {
                        // The teleport finished before this ran, so the caller has already reported the sentence and
                        // there is no future left to fail: a value that only a log line can carry is still better
                        // than a cell the file does not hold and nobody hearing about it.
                        Essence.getWrappedLogger().log(Level.SEVERE, "the jail of " + user.getName()
                                + " could not be written after the teleport to '" + jail
                                + "' completed, so the player stands in the cell while the next start reads them out"
                                + " of it", refused);
                    }
                }));
                return;
            }
            try {
                user.setJail(jail);
            } catch (final IllegalStateException refused) {
                // The write is the whole of an offline jailing, so a refusal is the answer: fail the future the
                // caller is documented to read instead of throwing past it.
                future.completeExceptionally(refused);
                return;
            }
            future.complete(true);
        }
    }

    /**
     * Records that a jail teleport was refused, with the player, the jail and the world, because the callers
     * only report their own outcome: without this line a refusal leaves no trace beyond the player standing
     * somewhere else.
     */
    private void logJailTeleportFailure(final IUser user, final String jail, final Location location) {
        final World world = location.getWorld();
        Essence.getWrappedLogger().log(Level.WARNING, "Could not send " + user.getBase().getName() + " to jail '" + jail + "' in world '"
                + (world == null ? "unknown" : world.getName()) + "': the teleport did not complete, so the player was not marked as jailed.");
    }

    /**
     * Stores a cell and makes it real: the file is written before the cell is served.
     *
     * <p>The order is the whole point. Publishing first put a cell into {@code /jails} and into {@code /togglejail}'s
     * lookup before the file that outlives the restart had it, so a refused write left an admin setting a jail that
     * the next load did not have - and the refusal never reached them. The write is made on this thread and a refused
     * one throws, so nothing is served and the caller can tell the sender.</p>
     *
     * @param jailName the cell's name, stored as {@link #canonicalName(String)} gives it
     * @param loc where the cell is
     * @throws Exception when the cell could not be written to {@code jail.yml}, leaving the store as it was
     */
    @Override
    public void setJail(String jailName, final Location loc) throws Exception {
        final String jail = canonicalName(jailName);
        final LazyLocation cell = LazyLocation.fromLocation(loc);
        synchronized (this.writeLock) {
            // The node the file holds before this cell is written, so a write it refuses can put it back: the cell
            // would otherwise stay in the node the next write marshals, and the admin told jailSetFailed would find
            // the cell in jail.yml after the next jail that succeeds. The same restore removeJailIfPresent makes.
            final CommentedConfigurationNode held = this.config.getRootNode().copy();
            this.config.setProperty("jails." + jail, loc);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                this.config.swap(held);
                throw refused;
            }
            this.snapshot = this.snapshot.with(jail, cell);
        }
    }

    /**
     * The spelling a cell is stored under, which is the spelling every reply about it has to use.
     *
     * <p>A jail's identity is the lowercased name: the config path walk is case-sensitive, so the store keeps one key
     * per cell and matches it case-insensitively. A reply that echoed what was typed would disagree with
     * {@code /jails} and {@code /togglejail} for a cell typed {@code Market}.</p>
     *
     * @param jailName the name as the sender typed it
     * @return the name as the store holds it
     */
    public static String canonicalName(final String jailName) {
        return jailName.toLowerCase(Locale.ENGLISH);
    }

    @Override
    public int getCount() {
        try {
            return getList().size();
        } catch (final Exception ex) {
            return 0;
        }
    }

    /** One immutable set of cells, built whole and published with a single assignment. */
    private static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(Collections.<String, LazyLocation>emptyMap());
        private final Map<String, LazyLocation> jails;

        private Snapshot(final Map<String, LazyLocation> jails) {
            this.jails = jails;
        }

        private static Snapshot empty() {
            return EMPTY;
        }

        private Snapshot with(final String key, final LazyLocation location) {
            final Map<String, LazyLocation> next = new HashMap<>(this.jails);
            next.put(key, location);
            return new Snapshot(Collections.unmodifiableMap(next));
        }

        private Snapshot without(final String key) {
            final Map<String, LazyLocation> next = new HashMap<>(this.jails);
            next.remove(key);
            return new Snapshot(Collections.unmodifiableMap(next));
        }
    }

    /** A parsed {@code jail.yml} and the cells it holds, waiting for the tick that swaps it in. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    private class JailListener implements Listener {
        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onJailBlockBreak(final BlockBreakEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (user.isJailed() && !user.isAuthorized("essence.jail.allow-break")) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onJailBlockPlace(final BlockPlaceEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (user.isJailed() && !user.isAuthorized("essence.jail.allow-place")) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onJailBlockDamage(final BlockDamageEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (user.isJailed() && !user.isAuthorized("essence.jail.allow-block-damage")) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onJailEntityDamageByEntity(final EntityDamageByEntityEvent event) {
            if (event.getCause() != DamageCause.ENTITY_ATTACK || event.getEntity().getType() != EntityType.PLAYER) {
                return;
            }
            final Entity damager = event.getDamager();
            if (damager.getType() == EntityType.PLAYER) {
                if (shouldIgnore((Player) damager)) {
                    return;
                }
                final User user = ess.getUser((Player) damager);
                if (user != null && user.isJailed()) {
                    event.setCancelled(true);
                }
            }
        }

        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onJailPlayerInteract(final PlayerInteractEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (user.isJailed() && !user.isAuthorized("essence.jail.allow-interact")) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onJailPlayerGameModeChange(final PlayerGameModeChangeEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (user.isJailed()) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void onJailPlayerRespawn(final PlayerRespawnEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (!user.isJailed() || user.getJail() == null || user.getJail().isEmpty()) {
                return;
            }

            try {
                event.setRespawnLocation(getJail(user.getJail()));
            } catch (final Exception ex) {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("returnPlayerToJailError", user.getName(), ex.getLocalizedMessage())), ex);
                } else {
                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("returnPlayerToJailError", user.getName(), ex.getLocalizedMessage())));
                }
            }
        }

        @EventHandler(priority = EventPriority.HIGH)
        public void onJailPlayerTeleport(final PlayerTeleportEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            if (!user.isJailed() || user.getJail() == null || user.getJail().isEmpty()) {
                return;
            }

            try {
                event.setTo(getJail(user.getJail()));
            } catch (final Exception ex) {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("returnPlayerToJailError", user.getName(), ex.getLocalizedMessage())), ex);
                } else {
                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("returnPlayerToJailError", user.getName(), ex.getLocalizedMessage())));
                }
            }
            user.sendTl("jailMessage");
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void onJailPlayerJoin(final PlayerJoinEvent event) {
            if (shouldIgnore(event.getPlayer())) {
                return;
            }

            final User user = ess.getUser(event.getPlayer());
            final long currentTime = System.currentTimeMillis();
            user.checkJailTimeout(currentTime);
            if (!user.isJailed() || user.getJail() == null || user.getJail().isEmpty()) {
                return;
            }

            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            future.exceptionally(ex -> {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("returnPlayerToJailError", user.getName(), ex.getLocalizedMessage())), ex);
                } else {
                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("returnPlayerToJailError", user.getName(), ex.getLocalizedMessage())));
                }
                return false;
            });
            // whenComplete, not thenAccept: a jail whose world is not loaded fails the future exceptionally,
            // and a continuation that only runs for a value would leave that player with no word at all.
            future.whenComplete((success, failure) -> runOnPrimaryThread(ess, () -> {
                if (Boolean.TRUE.equals(success)) {
                    user.sendTl("jailMessage");
                    return;
                }
                // A jail teleport the server refused left the player standing wherever they joined, so the
                // sentence's own line would be a lie. Name the world when it is the world that is missing, and
                // say plainly that the move did not happen otherwise.
                final String world = ess.getJails().getJailWorld(user.getJail());
                if (world != null && !world.isEmpty() && ess.getServer().getWorld(world) == null) {
                    user.sendTl("worldNotLoaded", world);
                } else {
                    user.sendTl("teleportRefused");
                }
            }));

            try {
                sendToJail(user, user.getJail(), future);
            } catch (final Exception ex) {
                future.completeExceptionally(ex);
            }
        }

        private boolean shouldIgnore(final Player base) {
            // Ignore Citizens NPCs
            return base.getUniqueId().version() == 2 || base.hasMetadata("NPC");
        }
    }

    /**
     * Runs a continuation from a jail teleport on the primary thread. The future is finished in the continuation of
     * the chunk load or of the teleport, and nothing in our code pins that continuation to the primary thread: a send
     * from there writes a player's connection from a worker. Inline when the caller is already on the primary thread
     * keeps every existing ordering, so nothing moves a tick later in practice.
     * <p>
     * {@code EssenceCommand#sendOnPrimaryThread} and this method were two copies of the same check; both now run
     * through {@link PrimaryThread#run(IEssence, Runnable)}, which is where the check lives.
     *
     * @param ess  the plugin to schedule on when the caller is not already on the primary thread
     * @param send the work to run on the primary thread
     * @deprecated use {@link PrimaryThread#run(IEssence, Runnable)}; this stays so a plugin built against a released
     *     jar keeps linking, and it runs the same task through that one implementation.
     */
    @Deprecated
    public static void runOnPrimaryThread(final IEssence ess, final Runnable send) {
        PrimaryThread.run(ess, send);
    }
}
