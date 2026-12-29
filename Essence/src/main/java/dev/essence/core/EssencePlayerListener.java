package dev.essence.core;

import com.destroystokyo.paper.ClientOption;
import dev.essence.core.adventure.ComponentHolder;
import dev.essence.core.commands.Commandfireball;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.textreader.IText;
import dev.essence.core.textreader.KeywordReplacer;
import dev.essence.core.textreader.TextInput;
import dev.essence.core.textreader.TextPager;
import dev.essence.core.userstorage.ModernUserMap;
import dev.essence.core.utils.CommonPlaceholders;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.LocationUtil;
import dev.essence.core.utils.MaterialUtil;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.core.utils.VersionUtil;
import io.papermc.lib.PaperLib;
import io.papermc.paper.ban.BanListType;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerServerFullCheckEvent;
import dev.essence.legacy.api.IEssence;
import dev.essence.core.modules.CoreModule;
import dev.essence.legacy.api.events.AfkStatusChangeEvent;
import dev.essence.legacy.provider.CommandSendListenerProvider;
import dev.essence.legacy.provider.FormattedCommandAliasProvider;
import dev.essence.legacy.provider.InventoryViewProvider;
import dev.essence.legacy.provider.KnownCommandsProvider;
import dev.essence.legacy.provider.TickCountProvider;
import dev.essence.legacy.provider.providers.BukkitCommandSendListenerProvider;
import dev.essence.legacy.provider.providers.PaperCommandSendListenerProvider;
import dev.essence.PaperAdventureSmuggler;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.FormattedCommandAlias;
import org.bukkit.command.PluginCommand;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerEggThrowEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.regex.Pattern;

import static dev.essence.core.I18n.tlLiteral;

public class EssencePlayerListener implements Listener {
    private final transient IEssence ess;
    private final ConcurrentHashMap<UUID, Integer> pendingMotdTasks = new ConcurrentHashMap<>();

    public EssencePlayerListener(final IEssence parent) {
        this.ess = parent;
    }

    private static boolean isEntityPickupEvent() {
        try {
            Class.forName("org.bukkit.event.entity.EntityPickupItemEvent");
            return true;
        } catch (final ClassNotFoundException ignored) {
            return false;
        }
    }

    private static boolean isCommandSendEvent() {
        try {
            Class.forName("org.bukkit.event.player.PlayerCommandSendEvent");
            return true;
        } catch (final ClassNotFoundException ignored) {
            return false;
        }
    }

    private static boolean isPaperCommandSendEvent() {
        try {
            Class.forName("com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent");
            return true;
        } catch (final ClassNotFoundException ignored) {
            return false;
        }
    }

    private static boolean isArrowPickupEvent() {
        try {
            Class.forName("org.bukkit.event.player.PlayerPickupArrowEvent");
            return true;
        } catch (final ClassNotFoundException ignored) {
            return false;
        }
    }

    private static boolean isGameEventEvent() {
        try {
            Class.forName("org.bukkit.event.block.BlockReceiveGameEvent");
            return true;
        } catch (final ClassNotFoundException ignored) {
            return false;
        }
    }

    public void registerEvents() {
        ess.getServer().getPluginManager().registerEvents(this, ess);

        if (isArrowPickupEvent()) {
            ess.getServer().getPluginManager().registerEvents(new ArrowPickupListener(), ess);
        }

        if (isGameEventEvent()) {
            ess.getServer().getPluginManager().registerEvents(new SculkListener1_17(), ess);
        }

        if (isEntityPickupEvent()) {
            ess.getServer().getPluginManager().registerEvents(new PickupListener1_12(), ess);
        } else {
            ess.getServer().getPluginManager().registerEvents(new PickupListenerPre1_12(), ess);
        }

        if (isPaperCommandSendEvent()) {
            ess.getServer().getPluginManager().registerEvents(new PaperCommandSendListenerProvider(new CommandSendFilter()), ess);
        } else if (isCommandSendEvent()) {
            ess.getServer().getPluginManager().registerEvents(new BukkitCommandSendListenerProvider(new CommandSendFilter()), ess);
        }

        if (VersionUtil.isPaper() && VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_21_8_R01)) {
            ess.getServer().getPluginManager().registerEvents(new LoginListener1_21(), ess);
            ess.getServer().getPluginManager().registerEvents(new JoinListener1_21(), ess);
        } else {
            ess.getServer().getPluginManager().registerEvents(new LoginListenerPre1_21(), ess);
            ess.getServer().getPluginManager().registerEvents(new JoinListenerPre1_21(), ess);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        final User user = ess.getUser(event.getPlayer());
        updateCompass(user);
        user.setDisplayNick();

        if (ess.getSettings().isTeleportInvulnerability()) {
            user.enableInvulnerabilityAfterTeleport();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerChat(final AsyncPlayerChatEvent event) {
        if (!((Essence) this.ess).getModules().isEnabled(CoreModule.CHAT)) {
            // The module owns chat, /ignore and the rest: with it switched off the shared listener has no chat work.
            return;
        }
        final User user = ess.getUser(event.getPlayer());
        if (user.isMuted()) {
            event.setCancelled(true);
            user.notifyMuted();
            ess.getLogger().info(ess.getAdventureFacet().miniToLegacy(tlLiteral("mutedUserSpeaks", user.getName(), event.getMessage())));
        }
        try {
            final Iterator<Player> it = event.getRecipients().iterator();
            while (it.hasNext()) {
                final User u = ess.getUser(it.next());
                if (u.isIgnoredPlayer(user)) {
                    it.remove();
                }
            }
        } catch (final UnsupportedOperationException ex) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.INFO, "Ignore could not block chat due to custom chat plugin event.", ex);
            } else {
                ess.getLogger().info("Ignore could not block chat due to custom chat plugin event.");
            }
        }

        user.updateActivityOnChat(true);
        user.setDisplayNick();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerMove(final PlayerMoveEvent event) {
        if (event.getFrom().getBlockX() == event.getTo().getBlockX() && event.getFrom().getBlockZ() == event.getTo().getBlockZ() && event.getFrom().getBlockY() == event.getTo().getBlockY()) {
            return;
        }

        final User user = ess.getUser(event.getPlayer());

        if (event.isCancelled()) {
            // Another plugin refused the move: a region border, an anti-cheat correction. AFK is about the person at
            // the keyboard, not about whether the position change was allowed, so the walk still counts and the player
            // is not marked away — and, with auto-afk-kick, kicked — while they are playing.
            user.updateActivityOnMove(false);
            return;
        }

        if (user.isFreeze()) {
            final Location from = event.getFrom();
            final Location to = event.getTo().clone();
            to.setX(from.getX());
            to.setY(from.getY());
            to.setZ(from.getZ());
            try {
                event.setTo(LocationUtil.getSafeDestination(ess, to));
            } catch (final Exception ex) {
                event.setTo(to);
            }
            return;
        }

        if (!ess.getSettings().cancelAfkOnMove() && !ess.getSettings().getFreezeAfkPlayers()) {
            return;
        }

        if (user.isAfk() && ess.getSettings().getFreezeAfkPlayers()) {
            final Location from = event.getFrom();
            final Location origTo = event.getTo();
            final Location to = origTo.clone();
            if (origTo.getY() >= from.getBlockY() + 1) {
                user.updateActivityOnMove(true);
                return;
            }
            to.setX(from.getX());
            to.setY(from.getY());
            to.setZ(from.getZ());
            try {
                if (event.getPlayer().getAllowFlight()) {
                    // Don't teleport to a safe location here, they are either a god or flying
                    throw new Exception();
                }
                event.setTo(LocationUtil.getSafeDestination(ess, to));
            } catch (final Exception ex) {
                event.setTo(to);
            }
            return;
        }
        final Location afk = user.getAfkPosition();
        if (afk == null || !event.getTo().getWorld().equals(afk.getWorld()) || afk.distanceSquared(event.getTo()) > 9) {
            user.updateActivityOnMove(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerQuit(final PlayerQuitEvent event) {
        final User user = ess.getUser(event.getPlayer());

        final Integer pendingId = pendingMotdTasks.remove(user.getUUID());
        if (pendingId != null) {
            ess.getScheduler().cancelTask(pendingId);
        }

        if (hideJoinQuitMessages() || ess.getSettings().allowSilentJoinQuit() && user.isAuthorized("essence.silentquit")) {
            event.setQuitMessage(null);
        } else if (ess.getSettings().isCustomQuitMessage() && event.getQuitMessage() != null) {
            final Player player = event.getPlayer();
            final String msg = ess.getSettings().getCustomQuitMessage()
                .replace("{PLAYER}", player.getDisplayName())
                .replace("{USERNAME}", player.getName())
                .replace("{ONLINE}", NumberFormat.getInstance().format(ess.getOnlinePlayers().size() - 1)) // Subtract 1 as the leaving player is still online during this time
                .replace("{UPTIME}", DateUtil.formatDateDiff(ManagementFactory.getRuntimeMXBean().getStartTime()))
                .replace("{PREFIX}", FormatUtil.replaceFormat(ess.getPermissionsHandler().getPrefix(player)))
                .replace("{SUFFIX}", FormatUtil.replaceFormat(ess.getPermissionsHandler().getSuffix(player)));

            event.setQuitMessage(msg.isEmpty() ? null : msg);
        }

        user.startTransaction();
        if (ess.getSettings().removeGodOnDisconnect() && user.isGodModeEnabled()) {
            try {
                user.setGodModeEnabled(false);
            } catch (final IllegalStateException refused) {
                // Leaving with god mode still on is what a refused file means; skipping the rest of the quit flow, and
                // its stopTransaction below, would be worse.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
        }
        if (user.isVanished()) {
            user.setLeavingHidden(true);
            user.setVanished(false);
        }
        user.setLogoutLocation();
        if (user.isRecipeSee()) {
            ess.provider(InventoryViewProvider.class).getTopInventory(user.getBase().getOpenInventory()).clear();
        }

        final ArrayList<HumanEntity> viewers = new ArrayList<>(user.getBase().getInventory().getViewers());
        for (final HumanEntity viewer : viewers) {
            if (viewer instanceof Player) {
                final User uviewer = ess.getUser((Player) viewer);
                if (uviewer.isInvSee()) {
                    uviewer.getBase().closeInventory();
                }
            }
        }

        user.updateActivity(false, AfkStatusChangeEvent.Cause.QUIT);
        if (!user.isHidden()) {
            try {
                user.setLastLogout(System.currentTimeMillis());
            } catch (final IllegalStateException refused) {
                // Same shape as the login: the player is leaving either way, and the transaction below has to stop.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
        }
        user.stopTransaction();

        user.dispose();
    }

    @SuppressWarnings("UnstableApiUsage")
    private final class JoinListener1_21 implements Listener {
        private final Map<UUID, String> newUserLocales = new ConcurrentHashMap<>();

        @EventHandler
        public void onPlayerConfigure(final AsyncPlayerConnectionConfigureEvent event) {
            ess.getBackup().onPlayerJoin();
            final User dUser = ess.getUser(event.getConnection().getProfile().getId());

            // Force loading of the locale bundle while we are async to ensure it's ready when the player joins.
            final String locale = event.getConnection().getClientOption(ClientOption.LOCALE);
            ess.getI18n().blockingLoadBundle(I18n.getLocale(locale));

            // This is a first time join, we have to wait until the bukkit Player object is created to create the User object.
            // So we store the locale here and apply it when the PlayerJoinEvent is fired.
            if (dUser == null) {
                newUserLocales.put(event.getConnection().getProfile().getId(), locale);
                return;
            }

            // Set the locale for player to preload the language bundle.
            dUser.getPlayerLocale(locale);
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void onPlayerJoin(final PlayerJoinEvent event) {
            final User user = ess.getUser(event.getPlayer());
            if (user == null) {
                legacyJoinFlow(event);
                return;
            }

            user.update(event.getPlayer());

            // If this is a new user, we set their locale that we stored earlier.
            final String locale = newUserLocales.remove(user.getUUID());
            if (locale != null) {
                user.getPlayerLocale(locale);
            }

            final long currentTime = System.currentTimeMillis();
            user.startTransaction();
            try {
                if (user.isNPC()) {
                    user.setNPC(false);
                }

                releaseExpiredMute(user, currentTime);
                user.updateActivity(false, AfkStatusChangeEvent.Cause.JOIN);
            } finally {
                user.stopTransaction();
            }

            joinFlow(user, currentTime, event.getJoinMessage(), event::setJoinMessage);
        }
    }

    private final class JoinListenerPre1_21 implements Listener {
        @EventHandler(priority = EventPriority.HIGHEST)
        public void onPlayerJoin(final PlayerJoinEvent event) {
            legacyJoinFlow(event);
        }
    }

    private boolean hideJoinQuitMessages() {
        return ess.getSettings().hasJoinQuitMessagePlayerCount() && ess.getServer().getOnlinePlayers().size() > ess.getSettings().getJoinQuitMessagePlayerCount();
    }

    private void legacyJoinFlow(final PlayerJoinEvent event) {
        final String joinMessage = event.getJoinMessage();
        ess.runTaskAsynchronously(() -> delayedJoin(event.getPlayer(), joinMessage));

        if (hideJoinQuitMessages() || ess.getSettings().allowSilentJoinQuit() || ess.getSettings().isCustomJoinMessage()) {
            event.setJoinMessage(null);
        }
    }

    /**
     * Releases a mute that expired while the player was away, and answers a file that refuses to record it.
     *
     * <p>{@code User#checkMuteTimeout} writes the deadline, the flag and the reason, each of which throws when the
     * user file refuses. A silence that lasts a little longer is the honest outcome of that refusal; letting the
     * exception out of the join listener is not, because the join transaction would stay open —
     * {@code EssenceConfiguration#save()} is a no-op while it is — and {@code joinFlow} would never be called at all.</p>
     */
    private void releaseExpiredMute(final User user, final long currentTime) {
        try {
            user.checkMuteTimeout(currentTime);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    private void joinFlow(final User user, final long currentTime, final String message, final Consumer<String> joinMessageConsumer) {
        user.startTransaction();

        final String lastAccountName = user.getLastAccountName(); // For comparison
        user.setLastAccountName(user.getBase().getName());

        final boolean newUsername = lastAccountName != null && !lastAccountName.equals(user.getBase().getName());

        // A null last account name means Essence has never recorded this player before, i.e. it's their first join.
        // We rely on Essence's own user data here rather than Player#hasPlayedBefore(), which is unreliable on modern
        // server platforms that persist player data during the login/configuration phase.
        // See https://github.com/EssentialsX/Essentials/issues/6466, https://github.com/EssentialsX/Essentials/issues/6464
        final boolean firstJoin = lastAccountName == null;

        // If the Minecraft account name changed, reset the nickname so the old one doesn't persist
        if (ess.getSettings().isResetNickOnNameChange() && newUsername && user.getNickname() != null) {
            try {
                user.setNickname(null);
            } catch (final IllegalStateException refused) {
                // The join has to finish either way: a nickname the file would not clear is a stale name, not a reason
                // to skip the rest of this flow - which would leave its save transaction open for the whole session.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
        }

        // A login that the file refuses still has to let the player in: the record it lost is the /seen answer, not the
        // session. Catching here also keeps stopTransaction at the end of this flow on the path, so one refused write
        // cannot pause every save the rest of the session makes.
        try {
            user.setLastLogin(currentTime);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
        user.setDisplayNick();
        updateCompass(user);
        user.setLeavingHidden(false);

        if (!ess.getVanishedPlayersNew().isEmpty() && !user.isAuthorized("essence.vanish.see")) {
            for (final String p : ess.getVanishedPlayersNew()) {
                final Player toVanish = ess.getServer().getPlayerExact(p);
                if (toVanish != null && toVanish.isOnline()) {
                    user.getBase().hidePlayer(toVanish);
                    if (ess.getSettings().isDebug()) {
                        ess.getLogger().info("Hiding vanished player: " + p);
                    }
                }
            }
        }

        if (user.isAuthorized("essence.sleepingignored")) {
            user.getBase().setSleepingIgnored(true);
        }

        final String effectiveMessage;
        if (ess.getSettings().allowSilentJoinQuit() && (user.isAuthorized("essence.silentjoin") || user.isAuthorized("essence.silentjoin.vanish"))) {
            if (user.isAuthorized("essence.silentjoin.vanish")) {
                user.setVanished(true);
            }
            effectiveMessage = null;
        } else if (message == null || hideJoinQuitMessages()) {
            effectiveMessage = null;
        } else if (ess.getSettings().isCustomJoinMessage()) {
            final String msg = (newUsername && ess.getSettings().isCustomNewUsernameMessage() ? ess.getSettings().getCustomNewUsernameMessage() : ess.getSettings().getCustomJoinMessage())
                    .replace("{PLAYER}", user.getDisplayName()).replace("{USERNAME}", user.getName())
                    .replace("{UNIQUE}", NumberFormat.getInstance().format(ess.getUsers().getUserCount()))
                    .replace("{ONLINE}", NumberFormat.getInstance().format(ess.getOnlinePlayers().size()))
                    .replace("{UPTIME}", DateUtil.formatDateDiff(ManagementFactory.getRuntimeMXBean().getStartTime()))
                    .replace("{PREFIX}", FormatUtil.replaceFormat(ess.getPermissionsHandler().getPrefix(user.getBase())))
                    .replace("{SUFFIX}", FormatUtil.replaceFormat(ess.getPermissionsHandler().getSuffix(user.getBase())))
                    .replace("{OLDUSERNAME}", lastAccountName == null ? "" : lastAccountName);
            effectiveMessage = msg.isEmpty() ? null : msg;
        } else if (ess.getSettings().allowSilentJoinQuit()) {
            effectiveMessage = message;
        } else {
            effectiveMessage = message;
        }

        // Only change the vanilla join message if it's different to avoid nuking client translation
        if (effectiveMessage != null && !effectiveMessage.equals(message) || message != null && effectiveMessage == null) {
            joinMessageConsumer.accept(effectiveMessage);
        }

        ess.runTaskAsynchronously(() -> ess.getServer().getPluginManager().callEvent(new AsyncUserDataLoadEvent(user, effectiveMessage, firstJoin)));

        if (ess.getSettings().getMotdDelay() >= 0) {
            final int motdDelay = ess.getSettings().getMotdDelay() / 50;
            final Runnable motdTask = () -> motdFlow(user);
            if (motdDelay > 0) {
                pendingMotdTasks.put(user.getUUID(), ess.scheduleSyncDelayedTask(motdTask, motdDelay));
            } else {
                motdTask.run();
            }
        }

        if (!ess.getSettings().isCommandDisabled("mail") && user.isAuthorized("essence.mail")) {
            if (user.getUnreadMailAmount() == 0) {
                if (ess.getSettings().isNotifyNoNewMail()) {
                    user.sendTl("noNewMail"); // Only notify if they want us to.
                }
            } else {
                user.notifyOfMail();
            }
        }

        if (user.isAuthorized("essence.updatecheck")) {
            ess.runTaskAsynchronously(() -> {
                // The fetch is what needs this thread; the notice is written to the joining player's connection, which
                // belongs to the primary one.
                final ComponentHolder[] messages = ess.getUpdateChecker().getVersionMessages(false, false, user.getSource());
                PrimaryThread.run(ess, () -> {
                    for (final ComponentHolder component : messages) {
                        user.sendComponent(component);
                    }
                });
            });
        }

        final boolean restoreFly = user.isFlyModeEnabled() && user.isAuthorized("essence.fly");
        if (restoreFly) {
            user.getBase().setAllowFlight(true);
            if (ess.getSettings().isSendFlyEnableOnJoin()) {
                user.sendTl("flyMode", CommonPlaceholders.enableDisable(user.getSource(), true), user.getDisplayName());
            }
        }

        if (user.isAuthorized("essence.fly.safelogin")) {
            user.getBase().setFallDistance(0);
            final boolean inWater = VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_17_R01) && user.getBase().isInWater();
            if (!inWater && LocationUtil.shouldFly(ess, user.getLocation())) {
                user.getBase().setAllowFlight(true);
                user.getBase().setFlying(true);
                if (!restoreFly && ess.getSettings().isSendFlyEnableOnJoin()) {
                    user.sendTl("flyMode", CommonPlaceholders.enableDisable(user.getSource(), true), user.getDisplayName());
                }
            }
        }

        if (!user.isAuthorized("essence.speed")) {
            user.getBase().setFlySpeed(0.1f);
            user.getBase().setWalkSpeed(0.2f);
        }

        if (user.isSocialSpyEnabled() && !user.isAuthorized("essence.socialspy")) {
            try {
                user.setSocialSpyEnabled(false);
            } catch (final IllegalStateException refused) {
                // This runs inside joinFlow's transaction, which only stops at the end of the flow: an escaping refusal
                // would drop every write the session made afterwards.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            ess.getLogger().log(Level.INFO, "Set socialspy to false for {0} because they had it enabled without permission.", user.getName());
        }

        if (user.isFlyModeEnabled() && !user.isAuthorized("essence.fly")) {
            try {
                user.setFlyModeEnabled(false);
            } catch (final IllegalStateException refused) {
                // The same reason the social-spy branch above catches: this runs inside joinFlow's transaction, which
                // only stops at the end of the flow, so an escaping refusal would drop every write this session makes.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            ess.getLogger().log(Level.INFO, "Set fly mode to false for {0} because they had it enabled without permission.", user.getName());
        }

        if (user.isGodModeEnabled() && !user.isAuthorized("essence.god")) {
            try {
                user.setGodModeEnabled(false);
            } catch (final IllegalStateException refused) {
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            ess.getLogger().log(Level.INFO, "Set god mode to false for {0} because they had it enabled without permission.", user.getName());
        }

        user.setConfirmingClearCommand(null);
        user.getConfirmingPayments().clear();

        user.stopTransaction();
    }

    private void motdFlow(final User user) {
        pendingMotdTasks.remove(user.getUUID());

        IText tempInput = null;

        if (!ess.getSettings().isCommandDisabled("motd")) {
            try {
                tempInput = new TextInput(user.getSource(), "motd", true, ess);
            } catch (final IOException ex) {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().log(Level.WARNING, ex.getMessage(), ex);
                } else {
                    ess.getLogger().log(Level.WARNING, ex.getMessage());
                }
            }
        }

        final IText input = tempInput;

        if (input != null && !input.getLines().isEmpty() && user.isAuthorized("essence.motd")) {
            final IText output = new KeywordReplacer(input, user.getSource(), ess);
            final TextPager pager = new TextPager(output, true);
            pager.showPage("1", null, "motd", user.getSource());
        }
    }

    private void delayedJoin(final Player player, final String message) {
        if (!player.isOnline()) {
            return;
        }

        ess.getBackup().onPlayerJoin();
        final User dUser = ess.getUser(player);
        ((ModernUserMap) ess.getUsers()).getOnlineUserCache().put(player.getUniqueId(), dUser);
        dUser.update(player);

        dUser.startTransaction();
        final long currentTime = System.currentTimeMillis();
        try {
            if (dUser.isNPC()) {
                dUser.setNPC(false);
            }

            releaseExpiredMute(dUser, currentTime);
            dUser.updateActivity(false, AfkStatusChangeEvent.Cause.JOIN);
        } finally {
            dUser.stopTransaction();
        }

        ess.scheduleSyncDelayedTask(() -> {
            final User user = ess.getUser(player);

            if (!user.getBase().isOnline()) {
                return;
            }

            joinFlow(user, currentTime, message, msg -> {
                if (msg != null && !msg.isEmpty()) {
                    ess.getServer().broadcastMessage(msg);
                }
            });
        });
    }

    // Makes the compass item ingame always point to the first essence home.  #EasterEgg
    // Essence: This can now optionally require a permission to enable, if set in the config.
    private void updateCompass(final User user) {
        if (ess.getSettings().isCompassTowardsHomePerm() && !user.isAuthorized("essence.home.compass")) return;

        final Location loc = user.getHome(user.getLocation());
        if (loc == null) {
            PaperLib.getBedSpawnLocationAsync(user.getBase(), false).thenAccept(location -> {
                if (location != null) {
                    user.getBase().setCompassTarget(location);
                }
            });
            return;
        }
        user.getBase().setCompassTarget(loc);
    }

    private final class LoginListenerPre1_21 implements Listener {
        @EventHandler(priority = EventPriority.LOW)
        public void onPlayerLoginBanned(final PlayerLoginEvent event) {
            if (event.getResult() == PlayerLoginEvent.Result.KICK_BANNED) {
                BanEntry banEntry = ess.getServer().getBanList(BanList.Type.NAME).getBanEntry(event.getPlayer().getName());
                if (banEntry != null) {
                    final Date banExpiry = banEntry.getExpiration();
                    if (banExpiry != null) {
                        final String expiry = DateUtil.formatDateDiff(banExpiry.getTime());
                        event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("tempbanJoin", expiry, banEntry.getReason())));
                    } else {
                        event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("banJoin", banEntry.getReason())));
                    }
                } else {
                    banEntry = ess.getServer().getBanList(BanList.Type.IP).getBanEntry(event.getAddress().getHostAddress());
                    if (banEntry != null) {
                        final Date banExpiry = banEntry.getExpiration();
                        if (banExpiry != null) {
                            final String expiry = DateUtil.formatDateDiff(banExpiry.getTime());
                            event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("tempbanIpJoin", expiry, banEntry.getReason())));
                        } else {
                            event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("banIpJoin", banEntry.getReason())));
                        }
                    }
                }
            }
        }

        @EventHandler(priority = EventPriority.HIGH)
        public void onPlayerLogin(final PlayerLoginEvent event) {
            if (event.getResult() == PlayerLoginEvent.Result.KICK_FULL) {
                final User kfuser = ess.getUser(event.getPlayer());
                kfuser.update(event.getPlayer());
                if (kfuser.isAuthorized("essence.joinfullserver")) {
                    event.allow();
                    return;
                }
                if (ess.getSettings().isCustomServerFullMessage()) {
                    event.disallow(PlayerLoginEvent.Result.KICK_FULL, tlLiteral("serverFull"));
                }
            }
        }
    }

    private final class LoginListener1_21 implements Listener {
        @EventHandler(priority = EventPriority.HIGH)
        public void onPlayerListFull(final PlayerServerFullCheckEvent event) {
            if (ess.getPermissionsHandler().isOfflinePermissionSet(event.getPlayerProfile().getId(), "essence.joinfullserver")) {
                event.allow(true);
                return;
            }

            if (!event.isAllowed() && ess.getSettings().isCustomServerFullMessage()) {
                PaperAdventureSmuggler.smugglePlayerServerFullCheckEvent(event, ess.getAdventureFacet().miniToLegacy(tlLiteral("serverFull")));
            }
        }

        @EventHandler(priority = EventPriority.LOW)
        public void onPlayerKickBanned(final AsyncPlayerPreLoginEvent event) {
            if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.KICK_BANNED) {
                BanEntry<?> banEntry = ess.getServer().getBanList(BanListType.PROFILE).getBanEntry(event.getPlayerProfile());
                if (banEntry != null) {
                    final Date banExpiry = banEntry.getExpiration();
                    if (banExpiry != null) {
                        final String expiry = DateUtil.formatDateDiff(banExpiry.getTime());
                        event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("tempbanJoin", expiry, banEntry.getReason())));
                    } else {
                        event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("banJoin", banEntry.getReason())));
                    }
                } else {
                    banEntry = ess.getServer().getBanList(BanListType.IP).getBanEntry(event.getAddress());
                    if (banEntry != null) {
                        final Date banExpiry = banEntry.getExpiration();
                        if (banExpiry != null) {
                            final String expiry = DateUtil.formatDateDiff(banExpiry.getTime());
                            event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("tempbanIpJoin", expiry, banEntry.getReason())));
                        } else {
                            event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("banIpJoin", banEntry.getReason())));
                        }
                    }
                }
            } else if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.KICK_WHITELIST) {
                if (ess.getPermissionsHandler().isOfflinePermissionSet(event.getUniqueId(), "essence.whitelist.bypass")) {
                    event.allow();
                    return;
                }
                if (ess.getSettings().isCustomWhitelistMessage()) {
                    event.setKickMessage(ess.getAdventureFacet().miniToLegacy(tlLiteral("whitelistKick")));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerTeleport(final PlayerTeleportEvent event) {
        final Player player = event.getPlayer();
        if (player.hasMetadata("NPC") || !(event.getCause() == TeleportCause.PLUGIN || event.getCause() == TeleportCause.COMMAND)) {
            return;
        }
        final User user = ess.getUser(player);
        if (ess.getSettings().registerBackInListener() && user.isAuthorized("essence.back.onteleport")) {
            user.setLastLocation();
        }
        if (ess.getSettings().isTeleportInvulnerability()) {
            user.enableInvulnerabilityAfterTeleport();
        }

        // Mitigation for https://github.com/EssentialsX/Essentials/issues/4325
        final TickCountProvider tickCountProvider = ess.provider(TickCountProvider.class);
        if (tickCountProvider != null && ess.getSettings().isWorldChangePreserveFlying() && VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_17_R01)) {
            if (user.isAuthorized("essence.fly")) {
                //noinspection DataFlowIssue - not real
                if (event.getFrom().getWorld() != event.getTo().getWorld() && player.getAllowFlight()) {
                    // If the player is not flying but has the ability to fly, we set the sign of the tick count to -1
                    // Later on in the PlayerChangedWorldEvent, we will set the player's flying state to true if the tick count is positive.
                    // If the tick count is negative, we simply just set the player's flight ability to true.
                    final int tick = player.isFlying() ? tickCountProvider.getTickCount() : -tickCountProvider.getTickCount();
                    user.setFlightTick(tick);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerEggThrow(final PlayerEggThrowEvent event) {
        final User user = ess.getUser(event.getPlayer());
        final ItemStack stack = new ItemStack(Material.EGG, 1);
        if (user.hasUnlimited(stack)) {
            Inventories.addItem(user.getBase(), stack);
            user.getBase().updateInventory();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerBucketEmpty(final PlayerBucketEmptyEvent event) {
        final User user = ess.getUser(event.getPlayer());
        if (user.hasUnlimited(new ItemStack(event.getBucket()))) {
            event.getItemStack().setType(event.getBucket());
            ess.scheduleSyncDelayedTask(user.getBase()::updateInventory);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerCommandPreprocess(final PlayerCommandPreprocessEvent event) {
        final String cmd = event.getMessage().split(" ")[0].replace("/", "").toLowerCase(Locale.ENGLISH);
        final int argStartIndex = event.getMessage().indexOf(" ");
        final String args = argStartIndex == -1 ? "" // No arguments present
                : event.getMessage().substring(argStartIndex); // arguments start at argStartIndex; substring from there.

        // If the plugin command does not exist, check if it is an alias from commands.yml
        if (ess.getServer().getPluginCommand(cmd) == null) {
            final Command knownCommand = ess.provider(KnownCommandsProvider.class).getKnownCommands().get(cmd);
            if (knownCommand instanceof FormattedCommandAlias) {
                final FormattedCommandAlias command = (FormattedCommandAlias) knownCommand;
                for (String fullCommand : ess.provider(FormattedCommandAliasProvider.class).createCommands(command, event.getPlayer(), args.split(" "))) {
                    handlePlayerCommandPreprocess(event, fullCommand);
                }
                return;
            }
        }

        // Handle the command given from the event.
        handlePlayerCommandPreprocess(event, cmd + args);
    }

    public void handlePlayerCommandPreprocess(final PlayerCommandPreprocessEvent event, final String effectiveCommand) {
        final Player player = event.getPlayer();
        final String cmd = effectiveCommand.split(" ")[0].replace("/", "").toLowerCase(Locale.ENGLISH);
        final PluginCommand pluginCommand = ess.getServer().getPluginCommand(cmd);

        if (ess.getSettings().getSocialSpyCommands().contains(cmd) || ess.getSettings().getSocialSpyCommands().contains("*")) {
            if (pluginCommand == null
                || !pluginCommand.getName().equals("msg") && !pluginCommand.getName().equals("r")) { // /msg and /r are handled in SimpleMessageRecipient
                final User user = ess.getUser(player);
                if (!user.isAuthorized("essence.chat.spy.exempt")) {
                    final String playerName = ess.getSettings().isSocialSpyDisplayNames() ? player.getDisplayName() : player.getName();
                    for (final User spyer : ess.getOnlineUsers()) {
                        if (spyer.isSocialSpyEnabled() && !player.equals(spyer.getBase())) {
                            final ComponentHolder base = (user.isMuted() && ess.getSettings().getSocialSpyListenMutedPlayers())
                                    ? spyer.tlComponent("socialSpyMutedPrefix")
                                    : spyer.tlComponent("socialSpyPrefix");
                            final ComponentHolder formatted = ess.getAdventureFacet().deserializeMiniMessage(spyer.playerTl("socialSpyCmdFormat", playerName, event.getMessage()));

                            spyer.sendComponent(ess.getAdventureFacet().append(base, formatted));
                        }
                    }
                }
            }
        }

        final User user = ess.getUser(player);
        if (user.isMuted() && (ess.getSettings().getMuteCommands().contains(cmd) || ess.getSettings().getMuteCommands().contains("*"))) {
            event.setCancelled(true);
            user.notifyMuted();
            ess.getLogger().info(ess.getAdventureFacet().miniToLegacy(tlLiteral("mutedUserSpeaks", player.getName(), event.getMessage())));
            return;
        }

        boolean broadcast = true; // whether to broadcast the updated activity
        boolean update = true; // Only modified when the command is afk

        if (pluginCommand != null) {
            // Switch case for commands that shouldn't broadcast afk activity.
            switch (pluginCommand.getName()) {
                case "afk":
                    update = false;
                    // fall through
                case "vanish":
                    broadcast = false;
                    break;
            }
        }

        if (update) {
            user.updateActivityOnInteract(broadcast);
        }

        if (ess.getSettings().isCommandCooldownsEnabled()
            && !user.isAuthorized("essence.commandcooldowns.bypass")
            && (pluginCommand == null || !user.isAuthorized("essence.commandcooldowns.bypass." + pluginCommand.getName()))) {
            final int argStartIndex = effectiveCommand.indexOf(" ");
            final String args = argStartIndex == -1 ? "" // No arguments present
                : " " + effectiveCommand.substring(argStartIndex); // arguments start at argStartIndex; substring from there.
            final String fullCommand = pluginCommand == null ? effectiveCommand : pluginCommand.getName() + args;

            // Used to determine whether a user already has an existing cooldown
            // If so, no need to check for (and write) new ones.
            boolean cooldownFound = false;

            for (final Entry<Pattern, Long> entry : user.getCommandCooldowns().entrySet()) {
                // Remove any expired cooldowns
                if (entry.getValue() <= System.currentTimeMillis()) {
                    user.clearCommandCooldown(entry.getKey());
                    // Don't break in case there are other command cooldowns left to clear.
                } else if (entry.getKey().matcher(fullCommand).matches()) {
                    // User's current cooldown hasn't expired, inform and terminate cooldown code.
                    final String commandCooldownTime = DurationFormat.format(entry.getValue() - System.currentTimeMillis());
                    user.sendTl("commandCooldown", commandCooldownTime);
                    cooldownFound = true;
                    event.setCancelled(true);
                }
            }

            if (!cooldownFound) {
                final Entry<Pattern, Long> cooldownEntry = ess.getSettings().getCommandCooldownEntry(fullCommand);

                if (cooldownEntry != null) {
                    if (ess.getSettings().isDebug()) {
                        ess.getLogger().info("Applying " + cooldownEntry.getValue() + "ms cooldown on /" + fullCommand + " for" + user.getName() + ".");
                    }
                    final Date expiry = new Date(System.currentTimeMillis() + cooldownEntry.getValue());
                    try {
                        user.addCommandCooldown(cooldownEntry.getKey(), expiry, ess.getSettings().isCommandCooldownPersistent(fullCommand));
                    } catch (final IllegalStateException refused) {
                        // The command has already run, so the cooldown is the only thing the refusal takes: say so,
                        // because a cooldown nobody records is a command that can be run again straight away.
                        ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
                        user.sendTl("errorWithMessage", refused.getMessage());
                    }
                }
            }
        }
    }

    /**
     * Records the world a player moved into, which is the only thing keeping the last-seen world current.
     *
     * <p>It is a cache for the screens and commands that ask where a player was last, and deliberately nothing more: a
     * record of a move is not a claim about where the player is now, and every caller that needs that asks the
     * player's own world.</p>
     *
     * @param event the world change
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorldLastSeen(final PlayerChangedWorldEvent event) {
        ess.getUser(event.getPlayer()).setLastWorldSeen(event.getPlayer().getWorld().getName());
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerChangedWorldFlyReset(final PlayerChangedWorldEvent event) {
        final User user = ess.getUser(event.getPlayer());

        if (ess.getSettings().isWorldChangeFlyResetEnabled()) {
            if (user.getBase().getGameMode() != GameMode.CREATIVE
                && user.getBase().getGameMode() != GameMode.SPECTATOR
                && !user.isAuthorized("essence.fly")) {
                user.getBase().setFallDistance(0f);
                user.getBase().setAllowFlight(false);
            }
        }

        if (ess.getSettings().isWorldChangeSpeedResetEnabled()) {
            if (!user.isAuthorized("essence.speed")) {
                user.getBase().setFlySpeed(0.1f);
                user.getBase().setWalkSpeed(0.2f);
            } else {
                if (user.getBase().getFlySpeed() > ess.getSettings().getMaxFlySpeed() && !user.isAuthorized("essence.speed.bypass")) {
                    user.getBase().setFlySpeed((float) ess.getSettings().getMaxFlySpeed());
                } else {
                    user.getBase().setFlySpeed(user.getBase().getFlySpeed() * 0.99999f);
                }

                if (user.getBase().getWalkSpeed() > ess.getSettings().getMaxWalkSpeed() && !user.isAuthorized("essence.speed.bypass")) {
                    user.getBase().setWalkSpeed((float) ess.getSettings().getMaxWalkSpeed());
                }
            }
        }

        final TickCountProvider tickCountProvider = ess.provider(TickCountProvider.class);
        final int flightTick = user.getFlightTick();
        if (tickCountProvider != null && Math.abs(flightTick) == tickCountProvider.getTickCount() && user.isAuthorized("essence.fly")) {
            user.getBase().setAllowFlight(true);
            if (flightTick > 0) {
                user.getBase().setFlying(true);
            }
        }
        user.setFlightTick(-1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(final PlayerChangedWorldEvent event) {
        final User user = ess.getUser(event.getPlayer());
        final String newWorld = event.getPlayer().getLocation().getWorld().getName();
        user.setDisplayNick();
        updateCompass(user);
        if (ess.getSettings().getNoGodWorlds().contains(newWorld) && user.isGodModeEnabledRaw()) {
            // Player god mode is never disabled in order to retain it when changing worlds once more.
            // With that said, players will still take damage as per the result of User#isGodModeEnabled()
            user.sendTl("noGodWorldWarning");
        }

        if (!user.getWorld().getName().equals(newWorld)) {
            user.sendTl("currentWorld", newWorld);
        }
        if (user.isVanished()) {
            user.setVanished(user.isAuthorized("essence.vanish"));
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerInteract(final PlayerInteractEvent event) {
        boolean updateActivity = true;

        switch (event.getAction()) {
            case RIGHT_CLICK_BLOCK:
                if (!event.isCancelled() && MaterialUtil.isBed(event.getClickedBlock().getType()) && ess.getSettings().getUpdateBedAtDaytime()) {
                    if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_13_2_R01) && ((org.bukkit.block.data.type.Bed) event.getClickedBlock().getBlockData()).isOccupied()) {
                        break;
                    }
                    final User player = ess.getUser(event.getPlayer());
                    if (player.isAuthorized("essence.sethome.bed") && player.getWorld().getEnvironment().equals(World.Environment.NORMAL)) {
                        player.getBase().setBedSpawnLocation(event.getClickedBlock().getLocation());
                        // In 1.15 and above, vanilla sends its own bed spawn message.
                        if (VersionUtil.getServerBukkitVersion().isLowerThan(VersionUtil.v1_15_R01)) {
                            player.sendTl("bedSet", player.getLocation().getWorld().getName(), player.getLocation().getBlockX(), player.getLocation().getBlockY(), player.getLocation().getBlockZ());
                        }
                    }
                }
                break;
            case LEFT_CLICK_AIR:
                if (event.getPlayer().isFlying()) {
                    final User user = ess.getUser(event.getPlayer());
                    if (user.isFlyClickJump()) {
                        useFlyClickJump(user);
                        break;
                    }
                }
                // fall through
            case LEFT_CLICK_BLOCK:
                if (event.getItem() != null && event.getItem().getType() != Material.AIR) {
                    final User user = ess.getUser(event.getPlayer());
                    if (user.hasPowerTools() && user.arePowerToolsEnabled() && usePowertools(user, event.getItem().getType())) {
                        event.setCancelled(true);
                    }
                }
                break;
            case PHYSICAL:
                updateActivity = false;
                break;
            default:
                break;
        }

        if (updateActivity) {
            ess.getUser(event.getPlayer()).updateActivityOnInteract(true);
        }
    }

    // This method allows the /jump lock feature to work, allows teleporting while flying #EasterEgg
    private void useFlyClickJump(final User user) {
        try {
            final Location otarget = LocationUtil.getTarget(user.getBase());

            class DelayedClickJumpTask implements Runnable {
                @Override
                public void run() {
                    final Location loc = user.getLocation();
                    loc.setX(otarget.getX());
                    loc.setZ(otarget.getZ());
                    while (LocationUtil.isBlockDamaging(loc.getWorld(), loc.getBlockX(), loc.getBlockY() - 1, loc.getBlockZ())) {
                        loc.setY(loc.getY() + 1d);
                    }
                    PaperLib.teleportAsync(user.getBase(), loc, TeleportCause.PLUGIN);
                }
            }

            ess.scheduleSyncDelayedTask(new DelayedClickJumpTask());
        } catch (final Exception ex) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.WARNING, ex.getMessage(), ex);
            }
        }
    }

    private boolean usePowertools(final User user, final Material material) {
        final List<String> commandList = user.getPowertool(material);
        if (commandList == null || commandList.isEmpty()) {
            return false;
        }
        boolean used = false;
        // We need to loop through each command and execute
        for (final String command : commandList) {
            if (command.contains("{player}")) {
            } else if (command.startsWith("c:")) {
                used = true;
                user.getBase().chat(command.substring(2));
            } else {
                used = true;

                class PowerToolUseTask implements Runnable {
                    @Override
                    public void run() {
                        user.getBase().chat("/" + command);
                        ess.getLogger().log(Level.INFO, String.format("[PT] %s issued server command: /%s", user.getName(), command));
                    }
                }

                ess.scheduleSyncDelayedTask(new PowerToolUseTask());

            }
        }
        return used;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryClickEvent(final InventoryClickEvent event) {
        Player refreshPlayer = null;
        final InventoryViewProvider provider = ess.provider(InventoryViewProvider.class);
        if (provider == null) {
            // No provider matched this server, so there is no view to inspect.
            return;
        }
        final Inventory top = provider.getTopInventory(event.getView());
        final InventoryType type = top.getType();

        final Inventory clickedInventory;
        if (event.getRawSlot() < 0) {
            clickedInventory = null;
        } else {
            clickedInventory = event.getRawSlot() < top.getSize() ? top : provider.getBottomInventory(event.getView());
        }

        final User user = ess.getUser((Player) event.getWhoClicked());
        if (type == InventoryType.PLAYER) {
            final InventoryHolder invHolder = top.getHolder();
            if (invHolder instanceof HumanEntity) {
                final User invOwner = ess.getUser((Player) invHolder);
                if (user.isInvSee() && (!user.isAuthorized("essence.invsee.modify") || invOwner.isAuthorized("essence.invsee.preventmodify") || !invOwner.getBase().isOnline())) {
                    event.setCancelled(true);
                    refreshPlayer = user.getBase();
                }
            }
        } else if (type == InventoryType.ENDER_CHEST) {
            if (user.isEnderSee() && !user.isAuthorized("essence.enderchest.modify")) {
                event.setCancelled(true);
                refreshPlayer = user.getBase();
            }
        } else if (type == InventoryType.WORKBENCH) {
            if (user.isRecipeSee()) {
                event.setCancelled(true);
                refreshPlayer = user.getBase();
            }
        } else if (type == InventoryType.CHEST && top.getSize() == 9) {
            final InventoryHolder invHolder = top.getHolder();
            if (invHolder instanceof HumanEntity && user.isInvSee() && event.getClick() != ClickType.MIDDLE) {
                event.setCancelled(true);
                refreshPlayer = user.getBase();
            }
        } else if (clickedInventory != null && clickedInventory.getType() == InventoryType.PLAYER) {
            if (ess.getSettings().isDirectHatAllowed() && event.getClick() == ClickType.LEFT && event.getSlot() == 39
                && event.getCursor().getType() != Material.AIR && event.getCursor().getType().getMaxDurability() == 0
                && !MaterialUtil.isSkull(event.getCursor().getType())
                && user.isAuthorized("essence.hat") && !user.isAuthorized("essence.hat.prevent-type." + event.getCursor().getType().name().toLowerCase())
                && !isPreventBindingHat(user, (PlayerInventory) clickedInventory)) {
                event.setCancelled(true);
                final PlayerInventory inv = (PlayerInventory) clickedInventory;
                final ItemStack head = inv.getHelmet();
                inv.setHelmet(event.getCursor());
                event.setCursor(head);
            }
        }

        if (refreshPlayer != null) {
            ess.scheduleSyncDelayedTask(refreshPlayer::updateInventory, 1);
        }
    }

    private boolean isPreventBindingHat(User user, PlayerInventory inventory) {
        if (VersionUtil.getServerBukkitVersion().isHigherThan(VersionUtil.v1_9_4_R01)) {
            final ItemStack head = inventory.getHelmet();
            return head != null && head.getEnchantments().containsKey(Enchantment.BINDING_CURSE) && !user.isAuthorized("essence.hat.ignore-binding");
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryDragEvent(final InventoryDragEvent event) {
        final InventoryViewProvider provider = ess.provider(InventoryViewProvider.class);
        if (provider == null) {
            // No provider matched this server, so there is no view to inspect.
            return;
        }
        final Inventory top = provider.getTopInventory(event.getView());
        if (top.getType() != InventoryType.PLAYER) {
            return;
        }
        final User user = ess.getUser((Player) event.getWhoClicked());
        if (!user.isInvSee()) {
            return;
        }

        for (int slot : event.getNewItems().keySet()) {
            if (Inventories.isBottomInventorySlot(slot)) {
                event.setCancelled(true);
                break;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryCloseEvent(final InventoryCloseEvent event) {
        Player refreshPlayer = null;
        final InventoryViewProvider provider = ess.provider(InventoryViewProvider.class);
        if (provider == null) {
            // No provider matched this server, so there is no view to inspect.
            return;
        }
        final Inventory top = provider.getTopInventory(event.getView());
        final InventoryType type = top.getType();
        if (type == InventoryType.PLAYER) {
            final User user = ess.getUser((Player) event.getPlayer());
            user.setInvSee(false);
            refreshPlayer = user.getBase();
        } else if (type == InventoryType.ENDER_CHEST) {
            final User user = ess.getUser((Player) event.getPlayer());
            user.setEnderSee(false);
            refreshPlayer = user.getBase();
        } else if (type == InventoryType.WORKBENCH) {
            final User user = ess.getUser((Player) event.getPlayer());
            if (user.isRecipeSee()) {
                user.setRecipeSee(false);
                provider.getTopInventory(event.getView()).clear();
                refreshPlayer = user.getBase();
            }
        } else if (type == InventoryType.CHEST && top.getSize() == 9) {
            final InventoryHolder invHolder = top.getHolder();
            if (invHolder instanceof HumanEntity) {
                final User user = ess.getUser((Player) event.getPlayer());
                user.setInvSee(false);
                refreshPlayer = user.getBase();
            }
        }

        if (refreshPlayer != null) {
            ess.scheduleSyncDelayedTask(refreshPlayer::updateInventory, 1);
        }
    }

    /**
     * Clears the away flag of a player who is fishing, which is what {@code cancel-afk-on-fish} is for.
     *
     * <p>Not an {@code ignoreCancelled} handler: a reel-in another plugin refuses — an anti-cheat, a region, a fishing
     * addon — says nothing about whether the player is at the keyboard, and skipping the record there turned a player
     * fishing through it away at the timeout and, with {@code auto-afk-kick}, kicked them with the rod in their hand.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerFishEvent(final PlayerFishEvent event) {
        if (!ess.getSettings().cancelAfkOnFish()) {
            return;
        }

        final User user = ess.getUser(event.getPlayer());
        user.updateActivityOnInteract(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerGameModeChange(final PlayerGameModeChangeEvent event) {
        if (!ess.getSettings().isGamemodeChangePreserveFlying()) {
            return;
        }

        final User user = ess.getUser(event.getPlayer());
        if (!user.isAuthorized("essence.fly")) {
            return;
        }

        final Player player = event.getPlayer();
        if (player.isFlying() && player.getAllowFlight() && user.isAuthorized("essence.fly")) {
            // The gamemode change happens after the event, so we need to delay the flight enable
            ess.scheduleSyncDelayedTask(() -> {
                player.setAllowFlight(true);
                player.setFlying(true);
            }, 1);
        }
    }

    private static final class ArrowPickupListener implements Listener {
        @EventHandler(priority = EventPriority.LOW)
        public void onArrowPickup(final org.bukkit.event.player.PlayerPickupArrowEvent event) {
            if (event.getItem().hasMetadata(Commandfireball.FIREBALL_META_KEY)) {
                event.setCancelled(true);
            }
        }
    }

    private final class PickupListenerPre1_12 implements Listener {
        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onPlayerPickupItem(final org.bukkit.event.player.PlayerPickupItemEvent event) {
            if (event.getItem().hasMetadata(Commandfireball.FIREBALL_META_KEY)) {
                event.setCancelled(true);
                return;
            }
            final User user = ess.getUser(event.getPlayer());
            if ((ess.getSettings().getDisableItemPickupWhileAfk() && user.isAfk())
                || (user.isVanished() && !user.isAuthorizedCached("essence.vanish.pickup"))) {
                event.setCancelled(true);
            }
        }
    }

    private final class PickupListener1_12 implements Listener {
        @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
        public void onPlayerPickupItem(final org.bukkit.event.entity.EntityPickupItemEvent event) {
            if (event.getEntity() instanceof Player) {
                final User user = ess.getUser((Player) event.getEntity());
                if ((ess.getSettings().getDisableItemPickupWhileAfk() && user.isAfk())
                    || (user.isVanished() && !user.isAuthorizedCached("essence.vanish.pickup"))) {
                    event.setCancelled(true);
                }
            }
        }
    }

    private final class SculkListener1_17 implements Listener {
        @EventHandler
        public void onGameEvent(final org.bukkit.event.block.BlockReceiveGameEvent event) {
            if (event.getEntity() instanceof Player && ess.getUser((Player) event.getEntity()).isVanished()) {
                event.setCancelled(true);
            }
        }
    }

    private final class CommandSendFilter implements CommandSendListenerProvider.Filter {
        @Override
        public Predicate<String> apply(Player player) {
            // There is no event for op status changes, but the command list is resent when
            // a player is opped/deopped, so we invalidate cached permissions here.
            ess.getPermissionsHandler().invalidatePermissionCache(player.getUniqueId());

            final User user = ess.getUser(player);
            final Set<PluginCommand> checked = new HashSet<>();
            final Set<PluginCommand> toRemove = new HashSet<>();

            return label -> {
                if (isEssenceCommand(label)) {
                    final PluginCommand command = ess.getServer().getPluginCommand(label);
                    if (!checked.contains(command)) {
                        checked.add(command);
                        if (!user.isAuthorized(command.getName().equals("r") ? "essence.msg" : "essence." + command.getName())) {
                            toRemove.add(command);
                        }
                    }
                    return toRemove.contains(command);
                }
                return false;
            };
        }

        /**
         * Returns true if all of the following are true:
         * - The command is a plugin command
         * - The plugin command is from an official Essence plugin or addon
         * - There is no known alternative OR the alternative is overridden by Essence
         */
        private boolean isEssenceCommand(final String label) {
            final PluginCommand command = ess.getServer().getPluginCommand(label);

            return command != null
                    && (command.getPlugin() == ess || command.getPlugin().getClass().getName().startsWith("dev.essence.core") || command.getPlugin().getClass().getName().startsWith("dev.essence"))
                    && (ess.getSettings().isCommandOverridden(label) || ess.getAlternativeCommandsHandler().getAlternative(label) == null);
        }
    }
}
