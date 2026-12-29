package dev.essence.core;

import dev.essence.core.modules.CoreModule;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.adventure.ComponentHolder;
import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.economy.EconomyLayer;
import dev.essence.core.economy.EconomyLayers;
import dev.essence.core.messaging.IMessageRecipient;
import dev.essence.core.messaging.SimpleMessageRecipient;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.EnumUtil;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.core.utils.TriState;
import dev.essence.core.utils.VersionUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.AfkStatusChangeEvent;
import dev.essence.legacy.api.events.JailStatusChangeEvent;
import dev.essence.legacy.api.events.MuteStatusChangeEvent;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import dev.essence.legacy.provider.PlayerLocaleProvider;
import dev.essence.api.v2.events.PreTransactionEvent;
import dev.essence.api.v2.events.TransactionEvent;
import dev.essence.api.v2.services.mail.MailSender;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.checkerframework.checker.nullness.qual.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.GregorianCalendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;
import static dev.essence.core.I18n.tlLocale;

public class User extends UserData implements Comparable<User>, IMessageRecipient, dev.essence.legacy.api.IUser {
    private static final Statistic PLAY_ONE_TICK = EnumUtil.getStatistic("PLAY_ONE_MINUTE", "PLAY_ONE_TICK");

    // User modules
    private final IMessageRecipient messageRecipient;
    private transient final AsyncTeleport teleport;

    // User command confirmation strings
    // The repeat-to-confirm window: long enough to read and answer the prompt, short enough that a forgotten
    // confirmation cannot be answered by accident later in the session.
    private static final long CONFIRM_TTL_MILLIS = 60_000L;
    private final Map<User, BigDecimal> confirmingPayments = new WeakHashMap<>();
    private long confirmingPaymentsTime;
    private String confirmingClearCommand;
    private long confirmingClearCommandTime;
    private String lastHomeConfirmation;

    // User teleport variables
    private final transient LinkedHashMap<String, TpaRequest> teleportRequestQueue = new LinkedHashMap<>();

    // User properties
    private transient boolean vanished;
    private boolean hidden = false;
    private boolean leavingHidden = false;
    private boolean rightClickJump = false;
    private boolean invSee = false;
    private boolean recipeSee = false;
    private boolean enderSee = false;
    private boolean ignoreMsg = false;
    private Boolean toggleShout;
    private boolean freeze = false;

    // User afk variables
    private String afkMessage;
    private long afkSince;
    private transient Location afkPosition = null;

    // Timestamps
    private transient long lastOnlineActivity;
    private transient long lastThrottledAction;
    private transient long lastActivity = System.currentTimeMillis();
    private transient long teleportInvulnerabilityTimestamp = 0;
    private long lastNotifiedAboutMailsMs;
    private long lastHomeConfirmationTimestamp;

    // Misc
    private transient final List<String> signCopy = Lists.newArrayList("", "", "", "");
    private transient long lastVanishTime = System.currentTimeMillis();
    private transient int flightTick = -1;
    private String lastLocaleString;
    private Locale playerLocale;

    public User(final Player base, final IEssence ess) {
        super(base, ess);
        teleport = new AsyncTeleport(this, ess);
        if (isAfk()) {
            afkPosition = this.getLocation();
        }
        if (this.getBase().isOnline()) {
            lastOnlineActivity = System.currentTimeMillis();
        }
        this.messageRecipient = new SimpleMessageRecipient(ess, this);
    }

    public void update(final Player base) {
        setBase(base);
    }

    public IEssence getEssence() {
        return ess;
    }

    @Override
    public boolean isAuthorized(final IEssenceCommand cmd) {
        return isAuthorized(cmd, "essence.");
    }

    @Override
    public boolean isAuthorized(final IEssenceCommand cmd, final String permissionPrefix) {
        return isAuthorized(getPermissionNode(cmd, permissionPrefix));
    }

    /**
     * The node {@link #isAuthorized(IEssenceCommand, String)} checks, so a denial can name it without
     * duplicating the {@code r} to {@code msg} mapping.
     *
     * @param cmd the command being authorized
     * @param permissionPrefix the prefix for the command group
     * @return the permission node required to run the command
     */
    public String getPermissionNode(final IEssenceCommand cmd, final String permissionPrefix) {
        return getPermissionNode(cmd.getName(), permissionPrefix);
    }

    /**
     * The node the command named {@code commandName} is authorized on, for a caller that knows the name
     * the dispatcher will check rather than the command class.
     *
     * @param commandName the command name, without the prefix
     * @param permissionPrefix the prefix for the command group
     * @return the permission node required to run that command
     */
    public String getPermissionNode(final String commandName, final String permissionPrefix) {
        return permissionPrefix + ("r".equals(commandName) ? "msg" : commandName);
    }

    @Override
    public boolean isAuthorized(final String node) {
        if (Essence.TESTING) {
            return false;
        }

        final boolean result = isAuthorizedCheck(node);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.INFO, "checking if " + base.getName() + " has " + node + " - " + result);
        }
        return result;
    }

    @Override
    public boolean isAuthorizedCached(final String node) {
        if (Essence.TESTING) {
            return false;
        }

        final boolean result = isAuthorizedCachedCheck(node);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.INFO, "checking if " + base.getName() + " has " + node + " (cached) - " + result);
        }
        return result;
    }

    @Override
    public boolean isPermissionSet(final String node) {
        if (Essence.TESTING) {
            return false;
        }

        final boolean result = isPermSetCheck(node);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.INFO, "checking if " + base.getName() + " has " + node + " (set-explicit) - " + result);
        }
        return result;
    }

    /**
     * Checks if the given permission is explicitly defined and returns its value, otherwise
     * {@link TriState#UNSET}.
     */
    public TriState isAuthorizedExact(final String node) {
        return isAuthorizedExactCheck(node);
    }

    private boolean isAuthorizedCheck(final String node) {
        if (base instanceof OfflinePlayerStub) {
            return false;
        }

        try {
            return ess.getPermissionsHandler().hasPermission(base, node);
        } catch (final Exception ex) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage(), ex);
            } else {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage());
            }

            return false;
        }
    }

    private boolean isAuthorizedCachedCheck(final String node) {
        if (base instanceof OfflinePlayerStub) {
            return false;
        }

        try {
            return ess.getPermissionsHandler().hasPermissionCached(base, node);
        } catch (final Exception ex) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage(), ex);
            } else {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage());
            }

            return false;
        }
    }

    private boolean isPermSetCheck(final String node) {
        if (base instanceof OfflinePlayerStub) {
            return false;
        }

        try {
            return ess.getPermissionsHandler().isPermissionSet(base, node);
        } catch (final Exception ex) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage(), ex);
            } else {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage());
            }

            return false;
        }
    }

    private TriState isAuthorizedExactCheck(final String node) {
        if (base instanceof OfflinePlayerStub) {
            return TriState.UNSET;
        }

        try {
            return ess.getPermissionsHandler().isPermissionSetExact(base, node);
        } catch (final Exception ex) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage(), ex);
            } else {
                ess.getLogger().log(Level.SEVERE, "Permission System Error: " + ess.getPermissionsHandler().getName() + " returned: " + ex.getMessage());
            }

            return TriState.UNSET;
        }
    }

    @Override
    public void healCooldown() throws Exception {
        final Calendar now = new GregorianCalendar();
        if (getLastHealTimestamp() > 0) {
            final double cooldown = ess.getSettings().getHealCooldown();
            final Calendar cooldownTime = new GregorianCalendar();
            cooldownTime.setTimeInMillis(getLastHealTimestamp());
            cooldownTime.add(Calendar.SECOND, (int) cooldown);
            cooldownTime.add(Calendar.MILLISECOND, (int) ((cooldown * 1000.0) % 1000.0));
            if (cooldownTime.after(now) && !isAuthorized("essence.heal.cooldown.bypass")) {
                throw new TranslatableException("timeBeforeHeal",
                        DurationFormat.format(cooldownTime.getTimeInMillis() - System.currentTimeMillis()));
            }
        }
        setLastHealTimestamp(now.getTimeInMillis());
    }

    @Override
    public void giveMoney(final BigDecimal value) throws MaxMoneyException {
        giveMoney(value, null);
    }

    @Override
    public void giveMoney(final BigDecimal value, final CommandSource initiator) throws MaxMoneyException {
        giveMoney(value, initiator, UserBalanceUpdateEvent.Cause.UNKNOWN);
    }

    public void giveMoney(final BigDecimal value, final CommandSource initiator, final UserBalanceUpdateEvent.Cause cause) throws MaxMoneyException {
        if (value.signum() == 0) {
            return;
        }
        setMoney(getMoney().add(value), cause);
        sendTl("addedToAccount", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)));
        if (initiator != null) {
            initiator.sendTl("addedToOthersAccount", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)), getDisplayName(), AdventureUtil.parsed(NumberUtil.displayCurrency(getMoney(), ess)));
        }
    }

    @Override
    public void payUser(final User reciever, final BigDecimal value) throws Exception {
        payUser(reciever, value, UserBalanceUpdateEvent.Cause.UNKNOWN);
    }

    public void payUser(final User reciever, BigDecimal value, final UserBalanceUpdateEvent.Cause cause) throws Exception {
        if (value.compareTo(BigDecimal.ZERO) < 1) {
            throw new Exception(tlLocale(playerLocale, "payMustBePositive"));
        }

        if (canAfford(value)) {
            // Call an event for pre-transaction
            final PreTransactionEvent preTransactionEvent = new PreTransactionEvent(this.getSource(), reciever, value);
            ess.getServer().getPluginManager().callEvent(preTransactionEvent);
            if (preTransactionEvent.isCancelled()) {
                return;
            }
            value = preTransactionEvent.getAmount();
            if (value.compareTo(BigDecimal.ZERO) < 1) {
                // The event may lower the amount after this method refused a non-positive one, and it may zero it:
                // the pair of writes below then pays nothing and still tells both players a payment happened.
                throw new Exception(tlLocale(playerLocale, "payMustBePositive"));
            }
            if (!canAfford(value)) {
                // PreTransactionEvent#setAmount documents that it does not check affordability, and this method checked
                // the figure the caller passed before the event fired: the $value both halves below share has to be the
                // one that was checked, or a listener mints the difference.
                throw new ChargeException("notEnoughMoney", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)));
            }

            setMoney(getMoney().subtract(value), cause);
            final IllegalStateException creditRefused;
            try {
                creditRefused = reciever.setMoneyRefusal(reciever.getMoney().add(value), cause);
            } catch (final MaxMoneyException refused) {
                // A payment is two writes. The payer's file took the debit and the receiver's credit was refused for
                // the balance cap: put the payer's money back through the same write, then rethrow the cap refusal so
                // the caller can say why the receiver could not be credited.
                this.putBackOrReport(reciever, value, cause);
                throw refused;
            }
            if (creditRefused != null) {
                // A payment is two writes. The payer's file took the debit and the receiver's did not, so the amount
                // would leave the economy with nobody holding it: put the payer's money back through the same write and
                // say which of the two failed.
                if (this.trySetMoney(getMoney().add(value), cause)) {
                    throw new IllegalStateException("the payment to " + reciever.getName() + " did not complete; your "
                            + NumberUtil.displayCurrency(value, ess) + " is still yours: " + creditRefused.getMessage(),
                            creditRefused);
                }
                throw this.paymentLost(reciever, value, creditRefused);
            }
            sendTl("moneySentTo", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)), reciever.getDisplayName());
            reciever.sendTl("moneyRecievedFrom", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)), getDisplayName());
            final TransactionEvent transactionEvent = new TransactionEvent(this.getSource(), reciever, value);
            ess.getServer().getPluginManager().callEvent(transactionEvent);
        } else {
            throw new ChargeException("notEnoughMoney", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)));
        }
    }

    /**
     * Puts a payer's debit back and answers when the payer's own file refuses it.
     *
     * <p>The reversal has to be as durable as the debit was: a balance restored only in memory reads as whole until
     * the next start, which then takes the money away with nothing said. When the reversal is refused there is no
     * third write to try, so this is the one branch that reports a loss rather than a delay.</p>
     */
    private void putBackOrReport(final User reciever, final BigDecimal value,
            final UserBalanceUpdateEvent.Cause cause) throws MaxMoneyException, TranslatableException {
        if (!this.trySetMoney(getMoney().add(value), cause)) {
            throw this.paymentLost(reciever, value, null);
        }
    }

    /** Reports a payment that left the payer's balance and reached nobody, and answers the payer in its own words. */
    private TranslatableException paymentLost(final User reciever, final BigDecimal value, final Throwable refused) {
        final String amount = NumberUtil.displayCurrency(value, ess);
        ess.getLogger().log(Level.WARNING, "the payment of " + amount + " from " + getName() + " to "
                + reciever.getName() + " left " + getName() + "'s balance and could not be put back: "
                + (refused == null ? "the reversal's own write was refused" : refused.getMessage()));
        return new TranslatableException(refused, "payLost", AdventureUtil.parsed(amount), reciever.getDisplayName());
    }

    @Override
    public void takeMoney(final BigDecimal value) {
        takeMoney(value, null);
    }

    @Override
    public void takeMoney(final BigDecimal value, final CommandSource initiator) {
        takeMoney(value, initiator, UserBalanceUpdateEvent.Cause.UNKNOWN);
    }

    public void takeMoney(final BigDecimal value, final CommandSource initiator, final UserBalanceUpdateEvent.Cause cause) {
        if (value.signum() == 0) {
            return;
        }
        try {
            setMoney(getMoney().subtract(value), cause);
        } catch (final MaxMoneyException ex) {
            ess.getLogger().log(Level.WARNING, "Invalid call to takeMoney, total balance can't be more than the max-money limit.", ex);
            return;
        }
        sendTl("takenFromAccount", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)));
        if (initiator != null) {
            initiator.sendTl("takenFromOthersAccount", AdventureUtil.parsed(NumberUtil.displayCurrency(value, ess)), getDisplayName(), AdventureUtil.parsed(NumberUtil.displayCurrency(getMoney(), ess)));
        }
    }

    @Override
    public boolean canAfford(final BigDecimal cost) {
        return canAfford(cost, true);
    }

    public boolean canAfford(final BigDecimal cost, final boolean permcheck) {
        if (cost.signum() <= 0) {
            return true;
        }
        final BigDecimal remainingBalance = getMoney().subtract(cost);
        if (!permcheck || isAuthorized("essence.eco.loan")) {
            return remainingBalance.compareTo(ess.getSettings().getMinMoney()) >= 0;
        }
        return remainingBalance.signum() >= 0;
    }

    public void dispose() {
        // The base swap is a Bukkit object read and replacement, so it belongs to the thread that owns the player; the
        // save it is followed by is IO and stays on a worker.
        PrimaryThread.run(ess, () -> {
            if (!base.isOnline()) {
                this.base = new OfflinePlayerStub(getConfigUUID(), ess.getServer());
            }
            ess.runTaskAsynchronously(this::cleanup);
        });
    }

    @Override
    public Boolean canSpawnItem(final Material material) {
        if (ess.getSettings().permissionBasedItemSpawn()) {
            final String name = material.toString().toLowerCase(Locale.ENGLISH).replace("_", "");

            if (isAuthorized("essence.itemspawn.item-all") || isAuthorized("essence.itemspawn.item-" + name))
                return true;

            if (VersionUtil.PRE_FLATTENING) {
                //noinspection deprecation
                final int id = material.getId();
                return isAuthorized("essence.itemspawn.item-" + id);
            }

            return false;
        }

        return isAuthorized("essence.itemspawn.exempt") || !ess.getSettings().itemSpawnBlacklist().contains(material);
    }

    /**
     * Whether this player may spawn the material with {@code /give}, which documents two nodes of its own.
     *
     * <p>{@code permission-based-item-spawn} makes {@code /give} ask {@link #canSpawnItem(Material)}, and that method
     * reads the nodes {@code /item} documents: {@code essence.itemspawn.item-all} and
     * {@code essence.itemspawn.item-<name>}. {@code plugin.yml} documents {@code essence.give.item-all} and
     * {@code essence.give.item-<name>} for this command instead, and nothing read them, so an operator who granted the
     * node the plugin's own documentation names had every {@code /give} refused while {@code /item} kept working. A
     * holder of either family is allowed; a holder of neither falls through to the same answer
     * {@link #canSpawnItem(Material)} gives.
     *
     * @param material the material about to be given
     * @return true when this player may be given it
     */
    public Boolean canGiveItem(final Material material) {
        if (!ess.getSettings().permissionBasedItemSpawn()) {
            return this.canSpawnItem(material);
        }
        final String name = material.toString().toLowerCase(Locale.ENGLISH).replace("_", "");
        if (isAuthorized("essence.give.item-all") || isAuthorized("essence.give.item-" + name)) {
            return true;
        }
        return this.canSpawnItem(material);
    }

    @Override
    public void setLastLocation() {
        setLastLocation(this.getLocation());
    }

    @Override
    public void setLogoutLocation() {
        setLogoutLocation(this.getLocation());
    }

    @Override
    public void requestTeleport(final User player, final boolean here) {
        final TpaRequest request = teleportRequestQueue.getOrDefault(player.getName(), new TpaRequest(player.getName(), player.getUUID()));
        request.setTime(System.currentTimeMillis());
        request.setHere(here);
        request.setLocation(here ? player.getLocation() : this.getLocation());

        // Handle max queue size
        teleportRequestQueue.remove(request.getName());
        if (teleportRequestQueue.size() >= ess.getSettings().getTpaMaxRequests()) {
            final List<String> keys = new ArrayList<>(teleportRequestQueue.keySet());
            // Evict the oldest request (index 0), not the newest: dropping the request that arrived last keeps an
            // older one the target is less likely to act on and silently loses the freshest, which its sender was
            // already told had been sent.
            teleportRequestQueue.remove(keys.get(0));
        }

        // Add request to queue
        teleportRequestQueue.put(request.getName(), request);
    }

    public Collection<String> getPendingTpaKeys() {
        return teleportRequestQueue.keySet();
    }

    @Override
    public boolean hasPendingTpaRequests(boolean inform, boolean excludeHere) {
        return getNextTpaRequest(inform, false, excludeHere) != null;
    }

    public boolean hasOutstandingTpaRequest(String playerUsername, boolean here) {
        final TpaRequest request = getOutstandingTpaRequest(playerUsername, false);
        return request != null && request.isHere() == here;
    }

    public @Nullable TpaRequest getOutstandingTpaRequest(String playerUsername, boolean inform) {
        if (!teleportRequestQueue.containsKey(playerUsername)) {
            return null;
        }

        final long timeout = ess.getSettings().getTpaAcceptCancellation();
        final TpaRequest request = teleportRequestQueue.get(playerUsername);
        if (timeout < 1 || System.currentTimeMillis() - request.getTime() <= timeout * 1000) {
            return request;
        }
        teleportRequestQueue.remove(playerUsername);
        if (inform) {
            sendTl("requestTimedOutFrom", ess.getUser(request.getRequesterUuid()).getDisplayName());
        }
        return null;
    }

    public TpaRequest removeTpaRequest(String playerUsername) {
        return teleportRequestQueue.remove(playerUsername);
    }

    @Override
    public TpaRequest getNextTpaRequest(boolean inform, boolean ignoreExpirations, boolean excludeHere) {
        if (teleportRequestQueue.isEmpty()) {
            return null;
        }

        final long timeout = ess.getSettings().getTpaAcceptCancellation();
        final List<String> keys = new ArrayList<>(teleportRequestQueue.keySet());
        Collections.reverse(keys);

        TpaRequest nextRequest = null;
        for (final String key : keys) {
            final TpaRequest request = teleportRequestQueue.get(key);
            if (timeout < 1 || (System.currentTimeMillis() - request.getTime()) <= TimeUnit.SECONDS.toMillis(timeout)) {
                if (excludeHere && request.isHere()) {
                    continue;
                }

                if (ignoreExpirations) {
                    return request;
                } else if (nextRequest == null) {
                    nextRequest = request;
                }
            } else {
                if (inform) {
                    sendTl("requestTimedOutFrom", ess.getUser(request.getRequesterUuid()).getDisplayName());
                }
                teleportRequestQueue.remove(key);
            }
        }
        return nextRequest;
    }

    public String getNick() {
        return getNick(true, true);
    }

    /**
     * Needed for backwards compatibility.
     */
    public String getNick(@SuppressWarnings("unused") final boolean longNick) {
        return getNick(true, true);
    }

    /**
     * Needed for backwards compatibility.
     */
    @SuppressWarnings("unused")
    public String getNick(@SuppressWarnings("unused") final boolean longNick, final boolean withPrefix, final boolean withSuffix) {
        return getNick(withPrefix, withSuffix);
    }

    public String getNick(final boolean withPrefix, final boolean withSuffix) {
        final StringBuilder prefix = new StringBuilder();
        final String nickname;
        String suffix = "";
        final String nick = getNickname();
        if (ess.getSettings().isCommandDisabled("nick") || nick == null || nick.isEmpty() || nick.equals(getName())) {
            nickname = getName();
        } else if (nick.equalsIgnoreCase(getName())) {
            nickname = nick;
        } else {
            if (isAuthorized("essence.nick.hideprefix")) {
                nickname = nick;
            } else {
                nickname = FormatUtil.replaceFormat(ess.getSettings().getNicknamePrefix()) + nick;
            }
            suffix = "§r";
        }

        if (this.getBase().isOp()) {
            try {
                final String opPrefix = ess.getSettings().getOperatorColor();
                if (opPrefix != null && !opPrefix.isEmpty()) {
                    prefix.insert(0, opPrefix);
                    suffix = "§r";
                }
            } catch (final Exception e) {
                if (ess.getSettings().isDebug()) {
                    e.printStackTrace();
                }
            }
        }

        if (ess.getSettings().addPrefixSuffix()) {
            //These two extra toggles are not documented, because they are mostly redundant #EasterEgg
            if (withPrefix || !ess.getSettings().disablePrefix()) {
                final String ptext = FormatUtil.replaceFormat(ess.getPermissionsHandler().getPrefix(base));
                prefix.insert(0, ptext);
                suffix = "§r";
            }
            if (withSuffix || !ess.getSettings().disableSuffix()) {
                final String stext = FormatUtil.replaceFormat(ess.getPermissionsHandler().getSuffix(base));
                suffix = stext + "§r";
                // :YEP: WHAT ARE THEY DOING?
                // :YEP: STILL. LEGACY CODE.
                // :YEP: BUT WHY?
                // :YEP: I CAN'T BELIEVE THIS!
                // Code from 1542 BC #EasterEgg
                suffix = suffix.replace("§f§r", "§r").replace("§r§r", "§r");
            }
        }
        final String strPrefix = prefix.toString();
        String output = strPrefix + nickname + suffix;
        if (output.charAt(output.length() - 1) == '§') {
            output = output.substring(0, output.length() - 1);
        }
        return output;
    }

    public void setDisplayNick() {
        if (base.isOnline() && ess.getSettings().changeDisplayName()) {
            this.getBase().setDisplayName(getNick(true));
            if (isAfk()) {
                updateAfkListName();
            } else if (ess.getSettings().changePlayerListName()) {
                final String name = getNick(ess.getSettings().isAddingPrefixInPlayerlist(), ess.getSettings().isAddingSuffixInPlayerlist());
                try {
                    this.getBase().setPlayerListName(name);
                } catch (final IllegalArgumentException e) {
                    if (ess.getSettings().isDebug()) {
                        ess.getLogger().log(Level.INFO, "Playerlist for " + name + " was not updated. Name clashed with another online player.");
                    }
                }
            }
        }
    }

    @Override
    public String getDisplayName() {
        //noinspection ConstantConditions
        return super.getBase().getDisplayName() == null || (ess.getSettings().hideDisplayNameInVanish() && isHidden()) ? super.getBase().getName() : super.getBase().getDisplayName();
    }

    @Override
    public String getFormattedNickname() {
        final String rawNickname = getNickname();
        if (rawNickname == null) {
            return null;
        }
        return FormatUtil.replaceFormat(ess.getSettings().getNicknamePrefix() + rawNickname);
    }

    @Override
    public AsyncTeleport getAsyncTeleport() {
        return teleport;
    }

    public long getLastOnlineActivity() {
        return lastOnlineActivity;
    }

    public void setLastOnlineActivity(final long timestamp) {
        lastOnlineActivity = timestamp;
    }

    @Override
    public BigDecimal getMoney() {
        final long start = System.nanoTime();
        final BigDecimal value = _getMoney();
        final long elapsed = System.nanoTime() - start;
        if (elapsed > ess.getSettings().getEconomyLagWarning()) {
            ess.getLogger().log(Level.INFO, String.format(Locale.ROOT,
                    "Lag Notice - Slow Economy Response - Request took over %.3fms!", elapsed / 1_000_000.0));
        }
        return value;
    }

    @Override
    public void setMoney(final BigDecimal value) throws MaxMoneyException {
        setMoney(value, UserBalanceUpdateEvent.Cause.UNKNOWN);
    }

    private BigDecimal _getMoney() {
        if (ess.getSettings().isEcoDisabled()) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().info("Internal economy functions disabled, aborting balance check.");
            }
            return BigDecimal.ZERO;
        }
        final EconomyLayer layer = EconomyLayers.getSelectedLayer();
        if (layer != null && (layer.hasAccount(getBase()) || layer.createPlayerAccount(getBase()))) {
            return layer.getBalance(getBase());
        }
        return super.getMoney();
    }

    public void setMoney(final BigDecimal value, final UserBalanceUpdateEvent.Cause cause) throws MaxMoneyException {
        final IllegalStateException refused = this.setMoneyRefusal(value, cause);
        if (refused != null) {
            throw refused;
        }
    }

    /**
     * Sets a balance and answers whether the player's file holds it, leaving the store as it was when it does not.
     *
     * <p>A payment is two writes and its reversal is a third, and the caller needs the answer rather than an
     * exception: the payer's debit can land on disk while the receiver's credit is refused, and the reversal can be
     * refused in its turn, which is the one case where the money is gone rather than late. The refusal is the same
     * one {@link #setMoney(BigDecimal, UserBalanceUpdateEvent.Cause)} throws, answered instead of thrown.</p>
     *
     * @param value the balance to store
     * @param cause what asked for the change
     * @return whether the player's file holds the balance
     * @throws MaxMoneyException when the value exceeds the maximum
     */
    private boolean trySetMoney(final BigDecimal value, final UserBalanceUpdateEvent.Cause cause) throws MaxMoneyException {
        return this.setMoneyRefusal(value, cause) == null;
    }

    private IllegalStateException setMoneyRefusal(final BigDecimal value, final UserBalanceUpdateEvent.Cause cause)
            throws MaxMoneyException {
        if (ess.getSettings().isEcoDisabled()) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().info("Internal economy functions disabled, aborting balance change.");
            }
            return null;
        }
        final BigDecimal oldBalance = _getMoney();

        final UserBalanceUpdateEvent updateEvent = new UserBalanceUpdateEvent(this.getBase(), oldBalance, value, cause);
        ess.getServer().getPluginManager().callEvent(updateEvent);
        final BigDecimal newBalance = updateEvent.getNewBalance();

        final BigDecimal storedBefore = super.getMoney();
        try {
            super.setMoney(newBalance, true);
        } catch (final IllegalStateException refused) {
            return refused;
        }
        // The durable store is written first and is the one allowed to refuse: with the layer first, an over-cap or
        // refused store write left the external balance already moved, so the cap was enforced in the file and nowhere
        // else and the sentence a player read denied money the layer had taken.
        final EconomyLayer layer = EconomyLayers.getSelectedLayer();
        if (layer != null && (layer.hasAccount(getBase()) || layer.createPlayerAccount(getBase()))
                && !layer.set(getBase(), newBalance)) {
            // The store accepted the figure and the layer refused it; leaving the store at the new figure would make
            // the ledger disagree with the layer the balance is read from, and the caller would believe the change
            // landed. Put the store back and refuse the way a refused store write does, so neither side carries it.
            try {
                super.setMoney(storedBefore, true);
            } catch (final IllegalStateException | MaxMoneyException rollbackRefused) {
                final String sentence = "the balance of " + getName() + " could not be written: the economy layer "
                        + layer.getName() + " refused it, the balance stayed at " + newBalance
                        + " and the store could not be put back to " + storedBefore;
                ess.getLogger().log(Level.WARNING, sentence, rollbackRefused);
                return new IllegalStateException(sentence, rollbackRefused);
            }
            return new IllegalStateException("the balance of " + getName() + " could not be written: the economy layer "
                    + layer.getName() + " refused it, so the balance was put back to " + storedBefore);
        }
        dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.KEY_ECONOMY_TRANSACTIONS);
        Trade.log("Update", "Set", "API", getName(), new Trade(newBalance, ess), null, null, null, newBalance, ess);
        return null;
    }

    public void updateMoneyCache(final BigDecimal value) {
        if (ess.getSettings().isEcoDisabled() || !EconomyLayers.isLayerSelected() || super.getMoney().equals(value)) {
            return;
        }
        try {
            super.setMoney(value, false);
        } catch (final MaxMoneyException clamped) {
            // setMoney(..., false) clamps an over-cap value instead of refusing it, so this is not what a balance that
            // cannot be written looks like and has never been raised here.
            ess.getLogger().log(Level.FINE, "the balance of " + getName() + " is above the maximum, so the cache keeps "
                    + "the cap rather than the layer's figure", clamped);
        } catch (final IllegalStateException refused) {
            // The store put the balance back and refused the write, so the cache keeps the figure it had. Swallowing it
            // would have been silent, and letting it out of a cache update took the ranking down with it.
            ess.getLogger().log(Level.WARNING, "the balance of " + getName() + " could not be written back from the "
                    + "economy layer, so the ranking keeps the figure it already had for " + getConfigUUID(), refused);
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void setAfk(final boolean set) {
        setAfk(set, AfkStatusChangeEvent.Cause.UNKNOWN);
    }

    @Override
    public void setAfk(final boolean set, final AfkStatusChangeEvent.Cause cause) {
        applyAfk(set, cause);
    }

    /**
     * Applies an AFK change and reports whether it happened.
     *
     * <p>{@code AfkStatusChangeEvent} is cancellable, and this used to answer nothing at all: {@code /afk} inferred a
     * refusal by comparing the status before the toggle with the status after it, which is a read of state a second
     * writer changes - the join flow clears the away flag on the asynchronous pool while it books the join as
     * activity - so a change that happened could be reported to the player as a plugin's refusal. The answer here is
     * the event's own, taken while the change is made, so no other writer can turn it into a lie.</p>
     *
     * @param set whether the player is away
     * @param cause what asked for the change
     * @return true when the change was applied, false when another plugin cancelled it
     */
    public boolean applyAfk(final boolean set, final AfkStatusChangeEvent.Cause cause) {
        final AfkStatusChangeEvent afkEvent = new AfkStatusChangeEvent(this, set, cause);
        ess.getServer().getPluginManager().callEvent(afkEvent);
        if (afkEvent.isCancelled()) {
            return false;
        }

        this.getBase().setSleepingIgnored(this.isAuthorized("essence.sleepingignored") || set && ess.getSettings().sleepIgnoresAfkPlayers());
        if (set && !isAfk()) {
            afkPosition = this.getLocation();
            this.afkSince = System.currentTimeMillis();
            dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.KEY_AFK_SESSIONS);
        } else if (!set && isAfk()) {
            afkPosition = null;
            this.afkMessage = null;
            this.afkSince = 0;
        }
        _setAfk(set);
        updateAfkListName();
        return true;
    }

    private void updateAfkListName() {
        if (ess.getSettings().isAfkListName()) {
            if (isAfk()) {
                final String afkName = ess.getSettings().getAfkListName().replace("{PLAYER}", getDisplayName()).replace("{USERNAME}", getName());
                getBase().setPlayerListName(afkName);
            } else {
                getBase().setPlayerListName(null);
                setDisplayNick();
            }
        }
    }

    @Deprecated
    public boolean toggleAfk() {
        return toggleAfk(AfkStatusChangeEvent.Cause.UNKNOWN);
    }

    public boolean toggleAfk(final AfkStatusChangeEvent.Cause cause) {
        setAfk(!isAfk(), cause);
        return isAfk();
    }

    @Override
    public boolean isHiddenFrom(Player player) {
        if (getBase() instanceof OfflinePlayerStub || player instanceof OfflinePlayerStub) {
            return true;
        }
        return !player.canSee(getBase());
    }

    @Override
    public boolean isHidden() {
        return hidden;
    }

    @Override
    public boolean isLeavingHidden() {
        return leavingHidden;
    }

    @Override
    public void setLeavingHidden(boolean leavingHidden) {
        this.leavingHidden = leavingHidden;
    }

    @Override
    public void setHidden(final boolean hidden) {
        this.hidden = hidden;
        if (hidden) {
            try {
                setLastLogout(getLastOnlineActivity());
            } catch (final IllegalStateException refused) {
                // Nothing to refuse: the player asked to vanish, not to keep a logout time. Say so and go on.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
        }
    }

    public boolean isHidden(final Player player) {
        return hidden || isHiddenFrom(player);
    }

    @Override
    public String getFormattedJailTime() {
        return DateUtil.formatDateDiff(getOnlineJailedTime() > 0 ? getOnlineJailExpireTime() : getJailTimeout());
    }

    private long getOnlineJailExpireTime() {
        return ((getOnlineJailedTime() - getBase().getStatistic(PLAY_ONE_TICK)) * 50) + System.currentTimeMillis();
    }

    //Returns true if status expired during this check
    @SuppressWarnings("UnusedReturnValue")
    public boolean checkJailTimeout(final long currentTime) {
        if (getJailTimeout() > 0) {

            if (getOnlineJailedTime() > 0) {
                if (getOnlineJailedTime() > getBase().getStatistic(PLAY_ONE_TICK)) {
                    return false;
                }
            }

            if (getJailTimeout() < currentTime && isJailed()) {
                final JailStatusChangeEvent event = new JailStatusChangeEvent(this, null, false);
                ess.getServer().getPluginManager().callEvent(event);

                if (!event.isCancelled()) {
                    try {
                        setJailState(false, null, 0L, 0L);
                    } catch (final IllegalStateException refused) {
                        // The sentence stays recorded because the file kept it: telling a player they are free and
                        // putting them back on the next start is worse than a release that waits for the timeout
                        // check to run again, so nothing is announced and the check reports that it did nothing.
                        ess.getLogger().log(Level.WARNING, refused.getMessage()
                                + " - " + getName() + " stays jailed until the file accepts the release", refused);
                        return false;
                    }
                    sendTl("haveBeenReleased");
                    if (ess.getSettings().getTeleportWhenFreePolicy() == ISettings.TeleportWhenFreePolicy.BACK) {
                        final CompletableFuture<Boolean> future = new CompletableFuture<>();
                        getAsyncTeleport().back(future);
                        future.whenComplete((success, failure) -> {
                            if (failure != null) {
                                this.respawnAfterJail(failure);
                            } else if (!Boolean.TRUE.equals(success)) {
                                ess.getLogger().log(Level.FINE, "A released prisoner could not be sent back to where they were: " + this.getName());
                            }
                        });
                    } else if (ess.getSettings().getTeleportWhenFreePolicy() == ISettings.TeleportWhenFreePolicy.SPAWN) {
                        this.respawnAfterJail(null);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Sends a released prisoner to their respawn point when the configured policy asks for it.
     *
     * <p>The player is already out of jail, so a move that fails or is refused is logged rather than
     * reported: there is no caller left to hand the outcome to.</p>
     *
     * @param failure what stopped the move back, or null when this is the first attempt
     */
    private void respawnAfterJail(final Throwable failure) {
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        future.whenComplete((success, thrown) -> {
            if (thrown != null || !Boolean.TRUE.equals(success)) {
                ess.getLogger().log(Level.FINE, "A released prisoner was not respawned after their jail sentence: " + this.getName(), thrown);
            }
        });
        getAsyncTeleport().respawn(null, TeleportCause.PLUGIN, future);
    }

    //Returns true if status expired during this check
    @SuppressWarnings("UnusedReturnValue")
    public boolean checkMuteTimeout(final long currentTime) {
        if (getMuteTimeout() > 0 && getMuteTimeout() < currentTime && isMuted()) {
            final MuteStatusChangeEvent event = new MuteStatusChangeEvent(this, null, false, getMuteTimeout(), getMuteReason());
            ess.getServer().getPluginManager().callEvent(event);

            if (!event.isCancelled()) {
                setMuteTimeout(0);
                sendTl("canTalkAgain");
                setMuted(false);
                setMuteReason(null);
                return true;
            }
        }
        return false;
    }

    // Notifies this (muted) user that they have been silenced, including the reason and remaining time if applicable.
    public void notifyMuted() {
        final String dateDiff = getMuteTimeout() > 0 ? DateUtil.formatDateDiff(getMuteTimeout()) : null;
        if (dateDiff == null) {
            if (hasMuteReason()) {
                sendTl("voiceSilencedReason", getMuteReason());
            } else {
                sendTl("voiceSilenced");
            }
        } else {
            if (hasMuteReason()) {
                sendTl("voiceSilencedReasonTime", dateDiff, getMuteReason());
            } else {
                sendTl("voiceSilencedTime", dateDiff);
            }
        }
    }

    @Override
    public long getLastActivityTime() {
        return this.lastActivity;
    }

    @Deprecated
    public void updateActivity(final boolean broadcast) {
        updateActivity(broadcast, AfkStatusChangeEvent.Cause.UNKNOWN);
    }

    public void updateActivity(final boolean broadcast, final AfkStatusChangeEvent.Cause cause) {
        if (!((Essence) this.ess).getModules().isEnabled(CoreModule.AFK)) {
            // The module owns the automatic away status, so its switch off stops both the marking and the clearing.
            return;
        }
        if (isAfk()) {
            setAfk(false, cause);
            if (broadcast && !isHidden() && !isAfk()) {
                setDisplayNick();
                if (ess.getSettings().broadcastAfkMessage()) {
                    ess.broadcastTl(this, u -> u == this, "userIsNotAway", getDisplayName());
                }
                sendTl("userIsNotAwaySelf", getDisplayName());
            }
        }
        lastActivity = System.currentTimeMillis();
    }

    public void updateActivityOnMove(final boolean broadcast) {
        if (ess.getSettings().cancelAfkOnMove()) {
            updateActivity(broadcast, AfkStatusChangeEvent.Cause.MOVE);
        }
    }

    public void updateActivityOnInteract(final boolean broadcast) {
        if (ess.getSettings().cancelAfkOnInteract()) {
            updateActivity(broadcast, AfkStatusChangeEvent.Cause.INTERACT);
        }
    }

    public void updateActivityOnChat(final boolean broadcast) {
        if (ess.getSettings().cancelAfkOnChat()) {
            //Chat happens async, make sure we have a sync context
            ess.scheduleSyncDelayedTask(() -> updateActivity(broadcast, AfkStatusChangeEvent.Cause.CHAT));
        }
    }

    public void checkActivity() {
        // Graceful time before the first afk check call.
        if (System.currentTimeMillis() - lastActivity <= 10000) {
            return;
        }

        final long autoafktimeout = ess.getSettings().getAutoAfkTimeout();

        // Checks if the player has been inactive for longer than the configured auto-afk-timeout time.
        if (autoafktimeout > 0
                && lastActivity > 0 && (lastActivity + (autoafktimeout * 1000)) < System.currentTimeMillis()
                && !isAuthorized("essence.kick.exempt")
                && !isAuthorized("essence.afk.kickexempt")) {
            lastActivity = 0;
            final double kickTime = autoafktimeout / 60.0;

            // If `afk-timeout-command` in config.yml is empty, use default Essence kicking behaviour instead of executing a command.
            if (ess.getSettings().getAfkTimeoutCommands().isEmpty()) {
                this.getBase().kickPlayer(ess.getAdventureFacet().miniToLegacy(playerTl("autoAfkKickReason", kickTime)));

                for (final User user : ess.getOnlineUsers()) {
                    if (user.isAuthorized("essence.kick.notify")) {
                        user.sendTl("playerKicked", Console.displayName(), getName(), user.playerTl("autoAfkKickReason", kickTime));
                    }
                }
            } else {
                // If `afk-timeout-commands` in config.yml is populated, execute the command(s) instead of kicking the player.
                for (final String command : ess.getSettings().getAfkTimeoutCommands()) {
                    if (command == null || command.isEmpty()){
                        continue;
                    }
                    // Replace placeholders in the command with actual values.
                    final String cmd = command.replace("{USERNAME}", getName()).replace("{KICKTIME}", String.valueOf(kickTime));
                    ess.getServer().dispatchCommand(ess.getServer().getConsoleSender(), cmd);
                }
            }
        }
        final long autoafk = ess.getSettings().getAutoAfk();
        if (!isAfk() && autoafk > 0 && lastActivity + autoafk * 1000 < System.currentTimeMillis() && isAuthorizedCached("essence.afk.auto")) {
            setAfk(true, AfkStatusChangeEvent.Cause.ACTIVITY);
            if (isAfk() && !isHidden()) {
                setDisplayNick();
                if (ess.getSettings().broadcastAfkMessage()) {
                    ess.broadcastTl(this, u -> u == this, "userIsAway", getDisplayName());
                }
                sendTl("userIsAwaySelf", getDisplayName());
            }
        }
    }

    public Location getAfkPosition() {
        return afkPosition;
    }

    @Override
    public boolean isGodModeEnabled() {
        if (super.isGodModeEnabled()) {
            // This enables the no-god-in-worlds functionality where the actual player god mode state is never modified in disabled worlds,
            // but this method gets called every time the player takes damage. In the case that the world has god-mode disabled then this method
            // will return false and the player will take damage, even though they are in god mode (isGodModeEnabledRaw()).
            //noinspection ConstantConditions
            if (!ess.getSettings().getNoGodWorlds().contains(this.getLocation().getWorld().getName())) {
                return true;
            }
        }
        if (isAfk()) {
            // Protect AFK players by representing them in a god mode state to render them invulnerable to damage.
            return ess.getSettings().getFreezeAfkPlayers();
        }
        return false;
    }

    public boolean isGodModeEnabledRaw() {
        return super.isGodModeEnabled();
    }

    @Override
    public String getGroup() {
        final String result = ess.getPermissionsHandler().getGroup(base);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.INFO, "looking up groupname of " + base.getName() + " - " + result);
        }
        return result;
    }

    @Override
    public boolean inGroup(final String group) {
        final boolean result = ess.getPermissionsHandler().inGroup(base, group);
        if (ess.getSettings().isDebug()) {
            ess.getLogger().log(Level.INFO, "checking if " + base.getName() + " is in group " + group + " - " + result);
        }
        return result;
    }

    @Override
    public boolean canBuild() {
        if (this.getBase().isOp()) {
            return true;
        }
        return ess.getPermissionsHandler().canBuild(base, getGroup());
    }

    @SuppressWarnings("deprecation")
    @Override
    @Deprecated
    public long getTeleportRequestTime() {
        final TpaRequest request = getNextTpaRequest(false, false, false);
        return request == null ? 0L : request.getTime();
    }

    public boolean isInvSee() {
        return invSee;
    }

    public void setInvSee(final boolean set) {
        invSee = set;
    }

    public boolean isEnderSee() {
        return enderSee;
    }

    public void setEnderSee(final boolean set) {
        enderSee = set;
    }

    @Override
    public void enableInvulnerabilityAfterTeleport() {
        final long time = ess.getSettings().getTeleportInvulnerability();
        if (time > 0) {
            teleportInvulnerabilityTimestamp = System.currentTimeMillis() + time;
        }
    }

    @Override
    public void resetInvulnerabilityAfterTeleport() {
        if (teleportInvulnerabilityTimestamp != 0 && teleportInvulnerabilityTimestamp < System.currentTimeMillis()) {
            teleportInvulnerabilityTimestamp = 0;
        }
    }

    @Override
    public boolean hasInvulnerabilityAfterTeleport() {
        return teleportInvulnerabilityTimestamp != 0 && teleportInvulnerabilityTimestamp >= System.currentTimeMillis();
    }

    public boolean canInteractVanished() {
        return isAuthorized("essence.vanish.interact");
    }

    @Override
    public boolean isIgnoreMsg() {
        return ignoreMsg;
    }

    @Override
    public void setIgnoreMsg(final boolean ignoreMsg) {
        this.ignoreMsg = ignoreMsg;
    }

    @Override
    public boolean isVanished() {
        return vanished;
    }

    @Override
    public void setVanished(final boolean set) {
        vanished = set;
        if (set) {
            for (final User user : ess.getOnlineUsers()) {
                if (!user.isAuthorized("essence.vanish.see")) {
                    //noinspection deprecation
                    user.getBase().hidePlayer(getBase());
                }
            }
            try {
                setHidden(true);
            } catch (final IllegalStateException refused) {
                // The vanish is what the moderator asked for; the logout time it records on the way is bookkeeping, and
                // a file that refuses it must not leave the player half-vanished.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            lastVanishTime = System.currentTimeMillis();
            ess.getVanishedPlayersNew().add(getName());
            this.getBase().setMetadata("vanished", new FixedMetadataValue(ess, true));
            if (isAuthorized("essence.vanish.effect")) {
                this.getBase().addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, Integer.MAX_VALUE, 1, false));
            }
            if (ess.getSettings().sleepIgnoresVanishedPlayers()) {
                getBase().setSleepingIgnored(true);
            }
        } else {
            for (final Player p : ess.getOnlinePlayers()) {
                //noinspection deprecation
                p.showPlayer(getBase());
            }
            try {
                setHidden(false);
            } catch (final IllegalStateException refused) {
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            ess.getVanishedPlayersNew().remove(getName());
            this.getBase().setMetadata("vanished", new FixedMetadataValue(ess, false));
            if (isAuthorized("essence.vanish.effect")) {
                this.getBase().removePotionEffect(PotionEffectType.INVISIBILITY);
            }
            if (ess.getSettings().sleepIgnoresVanishedPlayers() && !isAuthorized("essence.sleepingignored")) {
                getBase().setSleepingIgnored(false);
            }
        }
    }

    public boolean checkSignThrottle() {
        if (isSignThrottled()) {
            return true;
        }
        updateThrottle();
        return false;
    }

    public boolean isSignThrottled() {
        return this.signThrottleRemaining() > 0L;
    }

    /**
     * How long the sign-use throttle still holds this player back.
     *
     * @return the remaining wait in milliseconds, zero when the player may use a sign now
     */
    public long signThrottleRemaining() {
        final long minTime = lastThrottledAction + (1000L / this.ess.getSettings().getSignUsePerSecond());
        final long left = minTime - System.currentTimeMillis();
        return left > 0L ? left : 0L;
    }

    public void updateThrottle() {
        lastThrottledAction = System.currentTimeMillis();
    }

    public boolean isFlyClickJump() {
        return rightClickJump;
    }

    public void setRightClickJump(final boolean rightClickJump) {
        this.rightClickJump = rightClickJump;
    }

    @Override
    public boolean isIgnoreExempt() {
        return this.isAuthorized("essence.chat.ignoreexempt");
    }

    public boolean isRecipeSee() {
        return recipeSee;
    }

    public void setRecipeSee(final boolean recipeSee) {
        this.recipeSee = recipeSee;
    }

    @Override
    public void sendMessage(final String message) {
        if (!message.isEmpty()) {
            base.sendMessage(message);
        }
    }

    @Override
    public void sendComponent(ComponentHolder component) {
        ess.getAdventureFacet().send(base, component);
    }

    @Override
    public ComponentHolder tlComponent(String tlKey, Object... args) {
        final String translation = playerTl(tlKey, args);
        return ess.getAdventureFacet().deserializeMiniMessage(translation);
    }

    @Override
    public void sendTl(String tlKey, Object... args) {
        final String translation = playerTl(tlKey, args);
        if (translation.trim().isEmpty()) {
            return;
        }

        sendComponent(ess.getAdventureFacet().deserializeMiniMessage(translation));
    }

    @Override
    public String playerTl(String tlKey, Object... args) {
        if (ess.getSettings().isPerPlayerLocale()) {
            final PlayerLocaleProvider provider = ess.provider(PlayerLocaleProvider.class);
            final Locale locale = base != null ? getPlayerLocale(provider.getLocale(base)) : playerLocale;
            if (locale != null) {
                return tlLocale(locale, tlKey, args);
            }
        }
        return tlLiteral(tlKey, args);
    }

    @Override
    public String tlSender(String tlKey, Object... args) {
        return playerTl(tlKey, args);
    }

    public Locale getPlayerLocale(final String locale) {
        if (locale == null || locale.equals(lastLocaleString)) {
            return playerLocale;
        }
        lastLocaleString = locale;
        return playerLocale = I18n.getLocale(locale);
    }

    @Override
    public int compareTo(final User other) {
        return FormatUtil.stripFormat(getDisplayName()).compareToIgnoreCase(FormatUtil.stripFormat(other.getDisplayName()));
    }

    @Override
    public boolean equals(final Object object) {
        if (!(object instanceof User)) {
            return false;
        }
        return this.getName().equalsIgnoreCase(((User) object).getName());

    }

    @Override
    public int hashCode() {
        return this.getName().hashCode();
    }

    @Override
    public CommandSource getSource() {
        return new CommandSource(ess, getBase());
    }

    @Override
    public String getName() {
        return this.getBase().getName();
    }

    @Override
    public UUID getUUID() {
        return this.getBase().getUniqueId();
    }

    @Override
    public boolean isReachable() {
        return getBase().isOnline();
    }

    @Override
    public MessageResponse sendMessage(final IMessageRecipient recipient, final String message) {
        return this.messageRecipient.sendMessage(recipient, message);
    }

    @Override
    public MessageResponse onReceiveMessage(final IMessageRecipient sender, final String message) {
        return this.messageRecipient.onReceiveMessage(sender, message);
    }

    @Override
    public IMessageRecipient getReplyRecipient() {
        return this.messageRecipient.getReplyRecipient();
    }

    @Override
    public void setReplyRecipient(final IMessageRecipient recipient) {
        this.messageRecipient.setReplyRecipient(recipient);
    }

    @Override
    public String getAfkMessage() {
        return this.afkMessage;
    }

    @Override
    public void setAfkMessage(final String message) {
        if (isAfk()) {
            this.afkMessage = message;
        }
    }

    @Override
    public long getAfkSince() {
        return afkSince;
    }

    @Override
    public Map<User, BigDecimal> getConfirmingPayments() {
        return confirmingPayments;
    }

    public String getConfirmingClearCommand() {
        return confirmingClearCommand;
    }

    public long getConfirmingClearCommandTime() {
        return confirmingClearCommandTime;
    }

    public void setConfirmingClearCommand(final String command) {
        this.confirmingClearCommand = command;
        this.confirmingClearCommandTime = command == null ? 0L : System.currentTimeMillis();
    }

    /**
     * Whether a confirmation set at {@code setAt} has aged past the repeat-to-confirm window.
     *
     * @param setAt the epoch millis the confirmation was set, or 0 when there is none
     * @return true when the confirmation is too old to accept
     */
    public boolean isConfirmExpired(final long setAt) {
        return setAt > 0L && System.currentTimeMillis() - setAt > CONFIRM_TTL_MILLIS;
    }

    public long getConfirmingPaymentsTime() {
        return confirmingPaymentsTime;
    }

    public void setConfirmingPayment(final User player, final BigDecimal amount) {
        this.confirmingPayments.put(player, amount);
        this.confirmingPaymentsTime = System.currentTimeMillis();
    }

    public void clearConfirmingPayments() {
        this.confirmingPayments.clear();
        this.confirmingPaymentsTime = 0L;
    }

    /**
     * Returns the {@link ItemStack} in the main hand or off-hand. If the main hand is empty then the offhand item is returned - also nullable.
     */
    public ItemStack getItemInHand() {
        return Inventories.getItemInHand(getBase());
    }

    @Override
    public void sendMail(MailSender sender, String message) {
        sendMail(sender, message, 0);
    }

    @Override
    public void sendMail(MailSender sender, String message, long expireAt) {
        ess.getMail().sendMail(this, sender, message, expireAt);
    }

    public void sendMail(MailSender sender, String message, long expireAt, String attachmentItem, BigDecimal attachmentMoney) {
        ess.getMail().sendMail(this, sender, message, expireAt, attachmentItem, attachmentMoney);
    }

    @SuppressWarnings("deprecation")
    @Override
    @Deprecated
    public void addMail(String mail) {
        ess.getMail().sendLegacyMail(this, mail);
    }

    public void notifyOfMail() {
        final int unread = getUnreadMailAmount();
        if (unread != 0) {
            final int notifyPlayerOfMailCooldown = ess.getSettings().getNotifyPlayerOfMailCooldown() * 1000;
            if (System.currentTimeMillis() - lastNotifiedAboutMailsMs >= notifyPlayerOfMailCooldown) {
                sendTl("youHaveNewMail", unread);
                lastNotifiedAboutMailsMs = System.currentTimeMillis();
            }
        }
    }

    public String getLastHomeConfirmation() {
        return lastHomeConfirmation;
    }

    public void setLastHomeConfirmation(final String lastHomeConfirmation) {
        this.lastHomeConfirmation = lastHomeConfirmation;
    }

    public long getLastHomeConfirmationTimestamp() {
        return lastHomeConfirmationTimestamp;
    }

    public void setLastHomeConfirmationTimestamp() {
        this.lastHomeConfirmationTimestamp = System.currentTimeMillis();
    }

    public List<String> getSignCopy() {
        return signCopy;
    }

    @Override
    public boolean isFreeze() {
        return freeze;
    }

    @Override
    public void setFreeze(boolean freeze) {
        this.freeze = freeze;
    }

    public boolean isBaltopExempt() {
        if (getBase().isOnline()) {
            final boolean exempt = isAuthorized("essence.balancetop.exclude");
            try {
                setBaltopExemptCache(exempt);
            } catch (final IllegalStateException refused) {
                // The ranking is a read: it has no sender to answer, and the exemption it just computed from the
                // player's permissions is the right answer whether or not the cache could be written.
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            }
            return exempt;
        }
        return isBaltopExcludeCache();
    }

    public long getLastVanishTime() {
        return lastVanishTime;
    }

    @Override
    public Block getTargetBlock(int maxDistance) {
        final Block block;
        if (VersionUtil.getServerBukkitVersion().isLowerThan(VersionUtil.v1_13_2_R01) || (block = base.getTargetBlockExact(maxDistance)) == null) {
            return base.getTargetBlock(null, maxDistance);
        }
        return block;
    }

    @Override
    public void setToggleShout(boolean toggleShout) {
        this.toggleShout = toggleShout;
        if (ess.getSettings().isPersistShout()) {
            setShouting(toggleShout);
        }
    }

    @Override
    public boolean isToggleShout() {
        if (ess.getSettings().isPersistShout()) {
            return toggleShout = isShouting();
        }
        return toggleShout == null ? toggleShout = ess.getSettings().isShoutDefault() : toggleShout;
    }

    public int getFlightTick() {
        return flightTick;
    }

    public void setFlightTick(int flightTick) {
        this.flightTick = flightTick;
    }
}
