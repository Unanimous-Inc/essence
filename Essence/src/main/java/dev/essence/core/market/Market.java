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
package dev.essence.core.market;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The player market: listings in {@code market.yml}, their expiry and claim boxes, and the one place a sale is
 * settled.
 *
 * <p>A sale runs the order proven in chest shops: the tax leaves the buyer first, the listing is written away before
 * the seller is paid (a refused write refunds the tax and charges nothing), a refused credit refunds the tax and puts
 * the listing back, and the item is handed over only after the money moved.</p>
 */
public final class Market implements IConf {

    public static final String FILE_NAME = "market.yml";
    public static final double DEFAULT_TAX_PERCENT = 5.0D;
    public static final double DEFAULT_LISTING_FEE_PERCENT = 0.0D;
    public static final int DEFAULT_MAX_LOTS = 5;
    public static final int DEFAULT_DURATION_HOURS = 48;
    public static final int DEFAULT_EXPIRE_CHECK_SECONDS = 60;
    public static final int DEFAULT_BUY_COOLDOWN_SECONDS = 5;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, MarketEntry> snapshot = Collections.emptyMap();
    private final Object writeLock = new Object();
    private final Map<UUID, Long> boughtAt = new ConcurrentHashMap<>();
    private transient BukkitTask expiryTask;
    private transient int scheduledSeconds;
    private transient boolean active;

    /**
     * Loads the store from {@code market.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Market(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code market.yml} into a candidate without touching the listings the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the listings the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        return counts;
    }

    private static Map<String, MarketEntry> build(final CommentedConfigurationNode root) {
        final Map<String, MarketEntry> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("market", "listings");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final String seller = node.node("seller").getString("");
            final ItemStack item = decodeItem(node.node("item").getString(""));
            if (seller == null || seller.isEmpty() || item == null) {
                continue;
            }
            final UUID uuid;
            try {
                uuid = UUID.fromString(seller);
            } catch (final IllegalArgumentException notAUuid) {
                continue;
            }
            parsed.put(key, new MarketEntry(key, uuid, node.node("seller-name").getString(""), item,
                    BigDecimal.valueOf(node.node("price").getDouble(0D)),
                    node.node("listed-at").getLong(0L), node.node("expires-at").getLong(0L),
                    node.node("permission").getString("")));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /** Every listing, keyed by id, in file order. */
    public Map<String, MarketEntry> all() {
        return this.snapshot;
    }

    /** The listing under an id, or null when there is none. */
    public MarketEntry get(final String id) {
        return id == null ? null : this.snapshot.get(id);
    }

    /**
     * Lists an item for sale.
     *
     * @param seller     the seller's uuid
     * @param sellerName the seller's name
     * @param item       the item for sale
     * @param price      the asking price
     * @param now        the current time in milliseconds
     * @return the stored listing
     * @throws IllegalStateException when the file refused the write
     */
    public MarketEntry create(final UUID seller, final String sellerName, final ItemStack item,
                              final BigDecimal price, final long now) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final int next = this.config.getRootNode().node("market", "next-id").getInt(1);
            final String id = String.valueOf(next);
            final String base = "market.listings." + id;
            this.config.setProperty("market.next-id", next + 1);
            this.config.setProperty(base + ".seller", seller.toString());
            this.config.setProperty(base + ".seller-name", sellerName);
            this.config.setProperty(base + ".item", encodeItem(item));
            this.config.setProperty(base + ".price", price.doubleValue());
            this.config.setProperty(base + ".listed-at", now);
            this.config.setProperty(base + ".expires-at", now + durationMillis());
            writeOrRestore(stored);
            publish();
            return this.snapshot.get(id);
        }
    }

    /**
     * Removes a listing without moving its item anywhere.
     *
     * @param id the listing id
     * @return true when there was a listing to remove
     * @throws IllegalStateException when the file refused the write
     */
    public boolean remove(final String id) {
        final MarketEntry existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            removeNode("market", "listings", existing.getId());
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    /**
     * Puts a listing back exactly as it was, for a sale whose payment failed after the listing was written away.
     *
     * @param entry the listing to restore
     */
    public void restore(final MarketEntry entry) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            try {
                final String base = "market.listings." + entry.getId();
                this.config.setProperty(base + ".seller", entry.getSeller().toString());
                this.config.setProperty(base + ".seller-name", entry.getSellerName());
                this.config.setProperty(base + ".item", encodeItem(entry.getItem()));
                this.config.setProperty(base + ".price", entry.getPrice().doubleValue());
                this.config.setProperty(base + ".listed-at", entry.getListedAt());
                this.config.setProperty(base + ".expires-at", entry.getExpiresAt());
                if (!entry.getPermission().isEmpty()) {
                    this.config.setProperty(base + ".permission", entry.getPermission());
                }
                writeOrRestore(stored);
                publish();
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().warning("could not restore market listing " + entry.getId() + ": "
                        + refused.getMessage());
            }
        }
    }

    /**
     * Sets or clears the permission a viewer needs to see one listing.
     *
     * @param id   the listing id
     * @param node the permission node, or an empty string to make the listing visible to everyone
     * @return the updated listing, or null when there is no listing under that id
     * @throws IllegalStateException when the file refused the write
     */
    public MarketEntry setPermission(final String id, final String node) {
        synchronized (this.writeLock) {
            final MarketEntry existing = get(id);
            if (existing == null) {
                return null;
            }
            final CommentedConfigurationNode stored = storedSection();
            if (node == null || node.isEmpty()) {
                removeNode("market", "listings", existing.getId(), "permission");
            } else {
                this.config.setProperty("market.listings." + existing.getId() + ".permission", node);
            }
            writeOrRestore(stored);
            publish();
            return this.snapshot.get(id);
        }
    }

    /**
     * Moves every listing that has run out of time into its seller's claim box.
     *
     * @param now the current time in milliseconds
     * @return how many listings expired
     * @throws IllegalStateException when the file refused the write
     */
    public int expireDue(final long now) {
        final List<MarketEntry> due = new ArrayList<>();
        for (final MarketEntry entry : this.snapshot.values()) {
            if (entry.isExpired(now)) {
                due.add(entry);
            }
        }
        if (due.isEmpty()) {
            return 0;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            for (final MarketEntry entry : due) {
                removeNode("market", "listings", entry.getId());
                addClaimNode(entry.getSeller(), entry.getItem());
            }
            writeOrRestore(stored);
            publish();
            return due.size();
        }
    }

    /** How many active listings a seller holds. */
    public int lotsOf(final UUID seller) {
        int count = 0;
        for (final MarketEntry entry : this.snapshot.values()) {
            if (entry.getSeller().equals(seller)) {
                count++;
            }
        }
        return count;
    }

    /** The items waiting in a player's claim box, without removing them. */
    public List<ItemStack> claims(final UUID owner) {
        final List<ItemStack> items = new ArrayList<>();
        final CommentedConfigurationNode node = this.config.getRootNode().node("market", "claims", owner.toString());
        for (final String key : ConfigurateUtil.getKeys(node)) {
            final ItemStack item = decodeItem(node.node(key).getString(""));
            if (item != null) {
                items.add(item);
            }
        }
        return items;
    }

    /**
     * Removes every item from a player's claim box.
     *
     * @param owner the claim box owner
     * @return the items that were waiting
     * @throws IllegalStateException when the file refused the write
     */
    public List<ItemStack> takeClaims(final UUID owner) {
        final List<ItemStack> items = claims(owner);
        if (items.isEmpty()) {
            return items;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            removeNode("market", "claims", owner.toString());
            writeOrRestore(stored);
            return items;
        }
    }

    private void addClaimNode(final UUID owner, final ItemStack item) {
        final CommentedConfigurationNode node = this.config.getRootNode().node("market", "claims", owner.toString());
        final String key = String.valueOf(ConfigurateUtil.getKeys(node).size() + 1);
        this.config.setProperty("market.claims." + owner + "." + key, encodeItem(item));
    }

    private CommentedConfigurationNode storedSection() {
        final CommentedConfigurationNode section = this.config.getSection("market");
        return section == null ? null : section.copy();
    }

    private void removeNode(final Object... path) {
        try {
            this.config.getRootNode().node(path).set(null);
        } catch (final SerializationException impossible) {
            throw new IllegalStateException("could not clear " + FILE_NAME + " at that path", impossible);
        }
    }

    private void writeOrRestore(final CommentedConfigurationNode stored) {
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            final CommentedConfigurationNode section = this.config.getSection("market");
            if (section != null && stored != null) {
                section.from(stored);
            }
            throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
        }
    }

    private void publish() {
        this.snapshot = build(this.config.getRootNode());
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }

    /** The percent of the sale price taken from the seller when a listing sells. */
    public double taxPercent() {
        return Math.max(0D, settings().getConfig().getDouble("market.tax-percent", DEFAULT_TAX_PERCENT));
    }

    /** The percent of the asking price charged when an item is listed. */
    public double listingFeePercent() {
        return Math.max(0D, settings().getConfig().getDouble("market.listing-fee-percent",
                DEFAULT_LISTING_FEE_PERCENT));
    }

    /** The most lots one player may list at once. */
    public int maxLotsPerPlayer() {
        return Math.max(1, settings().getConfig().getInt("market.max-lots-per-player", DEFAULT_MAX_LOTS));
    }

    /** The shortest time between two purchases by one player, in seconds. */
    public int buyCooldownSeconds() {
        return Math.max(0, settings().getConfig().getInt("market.buy-cooldown-seconds",
                DEFAULT_BUY_COOLDOWN_SECONDS));
    }

    private long durationMillis() {
        final int hours = Math.max(1, settings().getConfig().getInt("market.default-duration-hours",
                DEFAULT_DURATION_HOURS));
        return hours * 3600_000L;
    }

    private int expireCheckSeconds() {
        final int seconds = settings().getConfig().getInt("market.expire-check-seconds",
                DEFAULT_EXPIRE_CHECK_SECONDS);
        return Math.max(0, seconds);
    }

    /**
     * Settles one purchase: guards, tax, listing removal, seller payment, then the item.
     *
     * @param buyer the buying player
     * @param entry the listing being bought
     * @throws TranslatableException when the buyer is refused, naming the reason
     */
    public void buy(final Player buyer, final MarketEntry entry) throws TranslatableException {
        if (entry.getSeller().equals(buyer.getUniqueId())) {
            throw new TranslatableException("marketOwnListing");
        }
        if (!entry.isVisibleTo(buyer)) {
            throw new TranslatableException("marketMissing", entry.getId());
        }
        final long remaining = cooldownRemaining(buyer.getUniqueId());
        if (remaining > 0) {
            throw new TranslatableException("marketCooldown", DurationFormat.formatSeconds(remaining));
        }
        final User buyerUser = this.ess.getUser(buyer);
        final BigDecimal price = entry.getPrice();
        if (!buyerUser.canAfford(price)) {
            throw new TranslatableException("marketNotEnoughMoney", NumberUtil.displayCurrency(price, this.ess));
        }
        if (buyer.getInventory().firstEmpty() == -1) {
            throw new TranslatableException("marketInventoryFull", entry.getItem().getType().name());
        }
        final User seller = this.ess.getUser(entry.getSeller());
        final BigDecimal tax = percentOf(price, taxPercent());
        final BigDecimal net = price.subtract(tax);
        if (tax.signum() > 0) {
            buyerUser.takeMoney(tax, null, UserBalanceUpdateEvent.Cause.SPECIAL);
        }
        try {
            remove(entry.getId());
        } catch (final IllegalStateException refused) {
            refund(buyerUser, tax);
            throw new TranslatableException("marketWriteRefused", refused.getMessage());
        }
        try {
            buyerUser.payUser(seller, net, UserBalanceUpdateEvent.Cause.COMMAND_SELL);
        } catch (final Exception refused) {
            refund(buyerUser, tax);
            restore(entry);
            throw new TranslatableException("marketSaleFailed");
        }
        buyer.getInventory().addItem(entry.getItem().clone());
        this.boughtAt.put(buyer.getUniqueId(), System.currentTimeMillis());
        buyerUser.sendTl("marketBought", entry.getId(), entry.getItem().getType().name(),
                NumberUtil.displayCurrency(price, this.ess), entry.getSellerName());
        seller.sendTl("marketSold", buyer.getName(), entry.getItem().getType().name(),
                NumberUtil.displayCurrency(net, this.ess));
    }

    /**
     * How long a player still has to wait before buying again.
     *
     * @param buyer the buyer
     * @return remaining whole seconds, or 0 when the cooldown has passed
     */
    public long cooldownRemaining(final UUID buyer) {
        final int seconds = buyCooldownSeconds();
        if (seconds <= 0) {
            return 0L;
        }
        final Long at = this.boughtAt.get(buyer);
        if (at == null) {
            return 0L;
        }
        final long left = at + seconds * 1000L - System.currentTimeMillis();
        return left <= 0L ? 0L : (left + 999L) / 1000L;
    }

    private static void refund(final User buyer, final BigDecimal tax) {
        if (tax.signum() <= 0) {
            return;
        }
        try {
            buyer.giveMoney(tax, null, UserBalanceUpdateEvent.Cause.SPECIAL);
        } catch (final MaxMoneyException cannotRefund) {
            Essence.getWrappedLogger().warning("the market tax of " + tax + " for " + buyer.getName()
                    + " could not be refunded: " + cannotRefund.getMessage());
        }
    }

    private static BigDecimal percentOf(final BigDecimal price, final double percent) {
        if (percent <= 0D) {
            return BigDecimal.ZERO;
        }
        return price.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100D), 2, RoundingMode.HALF_UP);
    }

    /**
     * Switches the module on or off: starting the expiry task, or stopping it.
     *
     * @param enabled whether the market module is enabled
     */
    public void setTaskActive(final boolean enabled) {
        if (this.active == enabled) {
            if (enabled) {
                restartTaskIfIntervalChanged();
            }
            return;
        }
        this.active = enabled;
        if (enabled) {
            startTask();
        } else {
            stopTask();
        }
    }

    /**
     * Restarts the expiry check when a reload changed its cadence. The scheduler was handed the old period when the
     * task started, so a reloaded {@code expire-check-seconds} cannot reach the running task any other way.
     */
    private void restartTaskIfIntervalChanged() {
        final int seconds = expireCheckSeconds();
        if (this.expiryTask != null && this.scheduledSeconds == seconds) {
            return;
        }
        stopTask();
        if (seconds > 0) {
            startTask();
        }
    }

    /** Stops the expiry task for plugin shutdown. */
    public void shutdown() {
        this.active = false;
        stopTask();
    }

    private void startTask() {
        final int seconds = expireCheckSeconds();
        if (seconds <= 0 || this.expiryTask != null) {
            return;
        }
        final long ticks = seconds * 20L;
        this.scheduledSeconds = seconds;
        this.expiryTask = this.ess.getServer().getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                expireSafely();
            }
        }, ticks, ticks);
    }

    private void expireSafely() {
        try {
            expireDue(System.currentTimeMillis());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().warning(refused.getMessage());
        }
    }

    private void stopTask() {
        if (this.expiryTask != null) {
            this.expiryTask.cancel();
            this.expiryTask = null;
        }
    }

    /**
     * Encodes an item stack into a YAML string that survives a restart on every supported server version.
     *
     * @param item the stack to encode
     * @return the encoded text
     */
    public static String encodeItem(final ItemStack item) {
        final YamlConfiguration holder = new YamlConfiguration();
        holder.set("item", item);
        return holder.saveToString();
    }

    /**
     * Reads back an item stack encoded by {@link #encodeItem(ItemStack)}.
     *
     * @param encoded the stored text
     * @return the stack, or null when the text is not an item
     */
    public static ItemStack decodeItem(final String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return null;
        }
        final YamlConfiguration holder = new YamlConfiguration();
        try {
            holder.loadFromString(encoded);
        } catch (final InvalidConfigurationException notYaml) {
            return null;
        }
        return holder.getItemStack("item");
    }

    /** One parsed candidate set of listings, waiting to be applied. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Map<String, MarketEntry> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, MarketEntry> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
