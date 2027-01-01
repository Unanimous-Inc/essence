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
package dev.essence.core.auction;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The auction-house store: listings in {@code auction-house.yml} and the items waiting to be claimed back.
 *
 * <p>A listing is written before it is served: a refused write puts the section back and throws, so a command never
 * reports a listing the file does not hold. Listings that run out of time are moved to their seller's claim box by
 * the expiry task, which is gated by the {@code auction-house} module switch.</p>
 */
public final class AuctionHouse implements IConf {

    public static final String FILE_NAME = "auction-house.yml";
    public static final int DEFAULT_MAX_LOTS = 5;
    public static final double DEFAULT_LISTING_FEE_PERCENT = 0.0D;
    public static final double DEFAULT_SALE_TAX_PERCENT = 0.0D;
    public static final int DEFAULT_DURATION_HOURS = 48;
    public static final int DEFAULT_EXPIRE_CHECK_SECONDS = 60;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, AuctionEntry> snapshot = Collections.emptyMap();
    private final Object writeLock = new Object();
    private transient BukkitTask expiryTask;
    private transient int scheduledSeconds;
    private transient boolean active;

    /**
     * Loads the store from {@code auction-house.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public AuctionHouse(final Essence ess) {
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
     * Parses {@code auction-house.yml} into a candidate without touching the listings the plugin is serving.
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

    private static Map<String, AuctionEntry> build(final CommentedConfigurationNode root) {
        final Map<String, AuctionEntry> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("auction-house", "listings");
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
            parsed.put(key, new AuctionEntry(key, uuid, node.node("seller-name").getString(""), item,
                    BigDecimal.valueOf(node.node("price").getDouble(0D)),
                    node.node("listed-at").getLong(0L), node.node("expires-at").getLong(0L)));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /** Every listing, keyed by id, in file order. */
    public Map<String, AuctionEntry> all() {
        return this.snapshot;
    }

    /** The listing under an id, or null when there is none. */
    public AuctionEntry get(final String id) {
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
    public AuctionEntry create(final UUID seller, final String sellerName, final ItemStack item,
                               final BigDecimal price, final long now) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final int next = this.config.getRootNode().node("auction-house", "next-id").getInt(1);
            final String id = String.valueOf(next);
            final String base = "auction-house.listings." + id;
            this.config.setProperty("auction-house.next-id", next + 1);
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
        final AuctionEntry existing = get(id);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            removeNode("auction-house", "listings", existing.getId());
            writeOrRestore(stored);
            publish();
            return true;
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
        final List<AuctionEntry> due = new ArrayList<>();
        for (final AuctionEntry entry : this.snapshot.values()) {
            if (entry.isExpired(now)) {
                due.add(entry);
            }
        }
        if (due.isEmpty()) {
            return 0;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            for (final AuctionEntry entry : due) {
                removeNode("auction-house", "listings", entry.getId());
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
        for (final AuctionEntry entry : this.snapshot.values()) {
            if (entry.getSeller().equals(seller)) {
                count++;
            }
        }
        return count;
    }

    /** The items waiting in a player's claim box, without removing them. */
    public List<ItemStack> claims(final UUID owner) {
        final List<ItemStack> items = new ArrayList<>();
        final CommentedConfigurationNode node = this.config.getRootNode()
                .node("auction-house", "claims", owner.toString());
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
            removeNode("auction-house", "claims", owner.toString());
            writeOrRestore(stored);
            return items;
        }
    }

    private void addClaimNode(final UUID owner, final ItemStack item) {
        final CommentedConfigurationNode node = this.config.getRootNode()
                .node("auction-house", "claims", owner.toString());
        final String key = String.valueOf(ConfigurateUtil.getKeys(node).size() + 1);
        this.config.setProperty("auction-house.claims." + owner + "." + key, encodeItem(item));
    }

    private CommentedConfigurationNode storedSection() {
        final CommentedConfigurationNode section = this.config.getSection("auction-house");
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
            final CommentedConfigurationNode section = this.config.getSection("auction-house");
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

    /** The most lots one player may list at once. */
    public int maxLotsPerPlayer() {
        final int value = settings().getConfig().getInt("auction-house.max-lots-per-player", DEFAULT_MAX_LOTS);
        return Math.max(1, value);
    }

    /** The percent of the asking price charged when an item is listed. */
    public double listingFeePercent() {
        return Math.max(0D, settings().getConfig().getDouble("auction-house.listing-fee-percent",
                DEFAULT_LISTING_FEE_PERCENT));
    }

    /** The percent of the sale price taken from the seller when a listing sells. */
    public double saleTaxPercent() {
        return Math.max(0D, settings().getConfig().getDouble("auction-house.sale-tax-percent",
                DEFAULT_SALE_TAX_PERCENT));
    }

    private long durationMillis() {
        final int hours = Math.max(1, settings().getConfig().getInt("auction-house.default-duration-hours",
                DEFAULT_DURATION_HOURS));
        return hours * 3600_000L;
    }

    private int expireCheckSeconds() {
        final int seconds = settings().getConfig().getInt("auction-house.expire-check-seconds",
                DEFAULT_EXPIRE_CHECK_SECONDS);
        return Math.max(0, seconds);
    }

    /**
     * Switches the module on or off: starting the expiry task, or stopping it.
     *
     * @param enabled whether the auction-house module is enabled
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
        private final Map<String, AuctionEntry> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, AuctionEntry> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
