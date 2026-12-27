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
package dev.essence.core.shops;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The chest-shop store: which chest sells what, for whom and at what price, in {@code chest-shops.yml}.
 *
 * <p>A shop is keyed by the chest's block key ({@code world_x_y_z}) so a right-click on the chest finds it without a
 * search. The shop is written before it is served: a refused write puts the section back and throws, so a command
 * never reports a shop the file does not hold.</p>
 */
public final class ChestShops implements IConf {

    public static final String FILE_NAME = "chest-shops.yml";
    public static final double DEFAULT_TAX_PERCENT = 5.0D;
    public static final double DEFAULT_MIN_PRICE = 0.01D;
    public static final double DEFAULT_MAX_PRICE = 1000000D;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, ShopRecord> snapshot = Collections.emptyMap();
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code chest-shops.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public ChestShops(final Essence ess) {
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
     * Parses {@code chest-shops.yml} into a candidate without touching the shops the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the shops the plugin serves.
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

    private static Map<String, ShopRecord> build(final CommentedConfigurationNode root) {
        final Map<String, ShopRecord> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("chest-shops", "shops");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final String owner = node.node("owner").getString("");
            final ItemStack item = decodeItem(node.node("item").getString(""));
            if (owner == null || owner.isEmpty() || item == null) {
                continue;
            }
            final UUID uuid;
            try {
                uuid = UUID.fromString(owner);
            } catch (final IllegalArgumentException notAUuid) {
                continue;
            }
            parsed.put(key, new ShopRecord(key, uuid, node.node("owner-name").getString(""), item,
                    BigDecimal.valueOf(node.node("price").getDouble(0D))));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /** The key a chest block is stored under. */
    public static String keyOf(final Block block) {
        return block.getWorld().getName() + "_" + block.getX() + "_" + block.getY() + "_" + block.getZ();
    }

    /**
     * The solid block a player is looking at, within five blocks of their eyes.
     *
     * @param player the looking player
     * @return the first non-air block along the line of sight, or null for none
     */
    public static Block lookedAt(final Player player) {
        final Location eye = player.getEyeLocation();
        final Vector direction = eye.getDirection();
        for (double step = 0.2D; step <= 5.0D; step += 0.2D) {
            final Location point = eye.clone().add(direction.clone().multiply(step));
            final Block block = point.getBlock();
            if (block.getType() != Material.AIR) {
                return block;
            }
        }
        return null;
    }

    /** Every shop, keyed by its chest block key. */
    public Map<String, ShopRecord> all() {
        return this.snapshot;
    }

    /** The shop on a chest, or null when there is none. */
    public ShopRecord get(final String key) {
        return key == null ? null : this.snapshot.get(key);
    }

    /**
     * Registers a chest as a shop.
     *
     * @param owner     the owner's uuid
     * @param ownerName the owner's name
     * @param block     the chest block
     * @param item      the item one purchase delivers
     * @param price     the price of one item
     * @return the stored shop
     * @throws IllegalStateException when the file refused the write
     */
    public ShopRecord create(final UUID owner, final String ownerName, final Block block, final ItemStack item,
                             final BigDecimal price) {
        final String key = keyOf(block);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            final String base = "chest-shops.shops." + key;
            this.config.setProperty(base + ".owner", owner.toString());
            this.config.setProperty(base + ".owner-name", ownerName);
            this.config.setProperty(base + ".item", encodeItem(item));
            this.config.setProperty(base + ".price", price.doubleValue());
            writeOrRestore(stored);
            publish();
            return this.snapshot.get(key);
        }
    }

    /**
     * Removes the shop on a chest, if there is one.
     *
     * @param block the chest block
     * @return true when there was a shop to remove
     * @throws IllegalStateException when the file refused the write
     */
    public boolean remove(final Block block) {
        final String key = keyOf(block);
        final ShopRecord existing = this.snapshot.get(key);
        if (existing == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSection();
            removeNode("chest-shops", "shops", key);
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    private CommentedConfigurationNode storedSection() {
        final CommentedConfigurationNode section = this.config.getSection("chest-shops");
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
            final CommentedConfigurationNode section = this.config.getSection("chest-shops");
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

    /** The percent of the sale price taken from the owner when a sale completes. */
    public double taxPercent() {
        return Math.max(0D, settings().getConfig().getDouble("chest-shops.tax-percent", DEFAULT_TAX_PERCENT));
    }

    /** The smallest price a shop may name. */
    public double minPrice() {
        return Math.max(0D, settings().getConfig().getDouble("chest-shops.min-price", DEFAULT_MIN_PRICE));
    }

    /** The largest price a shop may name. */
    public double maxPrice() {
        return Math.max(this.minPrice(), settings().getConfig().getDouble("chest-shops.max-price",
                DEFAULT_MAX_PRICE));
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

    /** One parsed candidate set of shops, waiting to be applied. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Map<String, ShopRecord> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, ShopRecord> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
