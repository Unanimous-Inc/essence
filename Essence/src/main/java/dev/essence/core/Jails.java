package dev.essence.core;

import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.entities.LazyLocation;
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
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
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
    private final Map<String, LazyLocation> jails = new HashMap<>();

    public Jails(final IEssence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), "jail.yml"));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        synchronized (jails) {
            config.load();
            jails.clear();
            final CommentedConfigurationNode jailsNode = config.getSection("jails");
            for (final Map.Entry<String, CommentedConfigurationNode> entry : ConfigurateUtil.getMap(jailsNode).entrySet()) {
                final CommentedConfigurationNode jailNode = entry.getValue();
                final String worldId = jailNode.node("world").getString();
                if (worldId == null || worldId.isEmpty()) {
                    continue;
                }
                jails.put(entry.getKey().toLowerCase(Locale.ENGLISH), new LazyLocation(worldId, jailNode.node("world-name").getString(""), jailNode.node("x").getDouble(), jailNode.node("y").getDouble(),
                        jailNode.node("z").getDouble(), jailNode.node("yaw").getFloat(), jailNode.node("pitch").getFloat()));
            }
            checkRegister();
        }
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
        if (!enabled && getCount() > 0) {
            registerListeners();
        }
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
        synchronized (jails) {
            if (!jails.containsKey(jailName)) {
                throw new TranslatableException("jailNotExist");
            }
            final Location location = jails.get(jailName).location();
            if (location == null) {
                throw new TranslatableException("jailWorldNotExist");
            }
            return location;
        }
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
        synchronized (jails) {
            final LazyLocation recorded = jails.get(jailName.toLowerCase(Locale.ENGLISH));
            if (recorded == null) {
                return null;
            }
            final String name = recorded.worldName();
            return name == null || name.isEmpty() ? recorded.world() : name;
        }
    }

    @Override
    public Collection<String> getList() throws Exception {
        synchronized (jails) {
            return new ArrayList<>(jails.keySet());
        }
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
     * @param jail the jail to remove
     * @return true if a jail was removed, false if no jail of that name existed
     * @throws Exception if the jail matches but could not be removed
     */
    public boolean removeJailIfPresent(final String jail) throws Exception {
        if (jail == null) {
            return false;
        }

        final String jailName = jail.toLowerCase(Locale.ENGLISH);
        synchronized (jails) {
            if (jails.get(jailName) == null) {
                return false;
            }

            removeConfiguredJail(jailName);
            jails.remove(jailName);
            config.blockingSave();
            return true;
        }
    }

    private void removeConfiguredJail(final String jailName) {
        final CommentedConfigurationNode jailsNode = config.getSection("jails");
        if (jailsNode == null) {
            throw new IllegalStateException("cannot remove jail " + jailName + ": the config has no jails section");
        }

        Object configuredKey = null;
        for (final Object key : jailsNode.childrenMap().keySet()) {
            if (String.valueOf(key).equalsIgnoreCase(jailName)) {
                configuredKey = key;
                break;
            }
        }
        if (configuredKey == null) {
            throw new IllegalStateException("cannot remove jail " + jailName + ": it is loaded but not in the config");
        }

        try {
            jailsNode.node(configuredKey).set(null);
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
        synchronized (jails) {
            if (jails.containsKey(jail)) {
                if (user.getBase().isOnline()) {
                    final Location location = this.getJail(jail);
                    user.getAsyncTeleport().now(location, false, TeleportCause.COMMAND, future);
                    future.thenAccept(success -> {
                        if (success) {
                            user.setJail(jail);
                        } else {
                            this.logJailTeleportFailure(user, jail, location);
                        }
                    });
                    return;
                }
                user.setJail(jail);
            }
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

    @Override
    public void setJail(String jailName, final Location loc) throws Exception {
        jailName = jailName.toLowerCase(Locale.ENGLISH);
        synchronized (jails) {
            jails.put(jailName, LazyLocation.fromLocation(loc));
            config.setProperty("jails." + jailName, loc);
            config.save();
        }
    }

    @Override
    public int getCount() {
        try {
            return getList().size();
        } catch (final Exception ex) {
            return 0;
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
            future.thenAccept(success -> user.sendTl("jailMessage"));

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
}
