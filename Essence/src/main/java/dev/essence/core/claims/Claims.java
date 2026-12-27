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
package dev.essence.core.claims;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.Location;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The claim store: protected cuboids in {@code claims.yml}, their trust lists and their sale prices.
 *
 * <p>Every change is written before it is served: a refused write puts the root node back and throws, so a command
 * never reports a claim the file does not hold. The snapshot is published with one assignment, so a reader that took
 * the previous one never sees a half-updated set.</p>
 *
 * <p>Two corners chosen with the claim wand live in a per-player selection, which the store keeps because both the
 * listener that records the clicks and the command that creates the claim need to see it.</p>
 */
public final class Claims implements IConf {

    public static final String FILE_NAME = "claims.yml";
    public static final int DEFAULT_MAX_AREA = 10000;
    public static final String DEFAULT_PRICE_PER_BLOCK = "1";
    private static final Pattern NAME_PATTERN = Pattern.compile("^[a-z0-9_-]{1,32}$");

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The claims being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Map<String, Claim> snapshot = Collections.emptyMap();
    /** Serialises the copy-on-write updates, so two edits made at once cannot lose one another. */
    private final Object writeLock = new Object();
    /** Each player's two chosen corners, by player UUID. */
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();

    /**
     * Loads the store from {@code claims.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Claims(final Essence ess) {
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
     * Parses {@code claims.yml} into a candidate without touching the claims the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the claims the plugin serves, with one assignment so a reader that
     * took the previous set never sees a half-built one.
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

    private static Map<String, Claim> build(final CommentedConfigurationNode root) {
        final Map<String, Claim> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("claims");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final String name = key.toLowerCase(Locale.ENGLISH);
            final UUID owner;
            try {
                owner = UUID.fromString(node.node("owner").getString(""));
            } catch (final IllegalArgumentException notAUuid) {
                Essence.getWrappedLogger().warning("claims.yml: claim '" + key + "' has no valid owner UUID; that entry is ignored");
                continue;
            }
            final String world = node.node("world").getString("");
            if (world == null || world.isEmpty()) {
                Essence.getWrappedLogger().warning("claims.yml: claim '" + key + "' has no world; that entry is ignored");
                continue;
            }
            final Map<UUID, Claim.Trust> trusted = new LinkedHashMap<>();
            final CommentedConfigurationNode trustedNode = node.node("trusted");
            for (final String trustedKey : ConfigurateUtil.getKeys(trustedNode)) {
                final UUID id;
                try {
                    id = UUID.fromString(trustedKey);
                } catch (final IllegalArgumentException notAUuid) {
                    Essence.getWrappedLogger().warning("claims.yml: claim '" + key + "' trusts '" + trustedKey
                            + "', which is not a player UUID; that entry is ignored");
                    continue;
                }
                final CommentedConfigurationNode trustNode = trustedNode.node(trustedKey);
                final Set<String> permissions = new LinkedHashSet<>();
                try {
                    final List<String> stored = trustNode.node("permissions").getList(String.class);
                    if (stored != null) {
                        for (final String permission : stored) {
                            if (Claim.PERMISSION_BUILD.equals(permission) || Claim.PERMISSION_CONTAINERS.equals(permission)) {
                                permissions.add(permission);
                            }
                        }
                    }
                } catch (final org.spongepowered.configurate.serialize.SerializationException notAList) {
                    Essence.getWrappedLogger().warning(notAList.getMessage());
                }
                trusted.put(id, new Claim.Trust(trustNode.node("name").getString(""), permissions));
            }
            BigDecimal forSale = BigDecimal.ZERO;
            try {
                final String raw = node.node("for-sale").getString("0");
                if (raw != null && !raw.trim().isEmpty()) {
                    forSale = new BigDecimal(raw.trim());
                }
            } catch (final NumberFormatException notAPrice) {
                Essence.getWrappedLogger().warning("claims.yml: claim '" + key + "' has a for-sale price that is not a number; it is treated as not for sale");
            }
            parsed.put(name, new Claim(name, owner, node.node("owner-name").getString(""), world,
                    node.node("min", "x").getInt(0), node.node("min", "y").getInt(0), node.node("min", "z").getInt(0),
                    node.node("max", "x").getInt(0), node.node("max", "y").getInt(0), node.node("max", "z").getInt(0),
                    node.node("flags", "build").getBoolean(true), node.node("flags", "containers").getBoolean(true),
                    node.node("flags", "pvp").getBoolean(false), trusted, forSale));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /** Every claim, keyed by its lower-case name, in file order. */
    public Map<String, Claim> all() {
        return this.snapshot;
    }

    /**
     * The claim under a name, or null when there is none.
     *
     * @param name the claim name, in any case
     * @return the claim or null
     */
    public Claim get(final String name) {
        if (name == null) {
            return null;
        }
        return this.snapshot.get(name.toLowerCase(Locale.ENGLISH));
    }

    /**
     * The claim that contains a block location, or null when the block is unclaimed.
     *
     * @param location the block location
     * @return the claim containing it, or null
     */
    public Claim at(final Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        final String world = location.getWorld().getName();
        final int x = location.getBlockX();
        final int y = location.getBlockY();
        final int z = location.getBlockZ();
        for (final Claim claim : this.snapshot.values()) {
            if (claim.contains(world, x, y, z)) {
                return claim;
            }
        }
        return null;
    }

    /**
     * Every claim a player owns, in declaration order.
     *
     * @param owner the owner's UUID
     * @return the owned claims
     */
    public List<Claim> ownedBy(final UUID owner) {
        final List<Claim> owned = new ArrayList<>();
        for (final Claim claim : this.snapshot.values()) {
            if (claim.isOwner(owner)) {
                owned.add(claim);
            }
        }
        return owned;
    }

    /** Whether a name can be stored as a claim key. */
    public static boolean isValidName(final String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    /**
     * A free name for a player who did not choose one: {@code claim-1}, {@code claim-2} and so on.
     *
     * @param owner the owner's UUID
     * @return a name not yet used by any claim
     */
    public String suggestedName(final UUID owner) {
        int index = ownedBy(owner).size() + 1;
        String candidate = "claim-" + index;
        while (this.snapshot.containsKey(candidate)) {
            index++;
            candidate = "claim-" + index;
        }
        return candidate;
    }

    /**
     * The largest block count one claim may cover, from {@code claims.max-area}.
     *
     * @return the cap, at least 1
     */
    public long maxArea() {
        return Math.max(1L, config().getInt("claims.max-area", DEFAULT_MAX_AREA));
    }

    /**
     * The money charged per block of a new claim, from {@code claims.price-per-block}.
     *
     * @return the price per block, never negative
     */
    public BigDecimal pricePerBlock() {
        final String raw = config().getString("claims.price-per-block", DEFAULT_PRICE_PER_BLOCK);
        try {
            final BigDecimal parsed = new BigDecimal(raw == null ? DEFAULT_PRICE_PER_BLOCK : raw.trim());
            return parsed.signum() < 0 ? BigDecimal.ZERO : parsed;
        } catch (final NumberFormatException notANumber) {
            return new BigDecimal(DEFAULT_PRICE_PER_BLOCK);
        }
    }

    /**
     * What a claim of the given block count costs to create.
     *
     * @param blocks the block count
     * @return the cost
     */
    public BigDecimal creationCost(final long blocks) {
        return pricePerBlock().multiply(BigDecimal.valueOf(blocks)).stripTrailingZeros();
    }

    /**
     * Records one corner a player selected with the claim wand.
     *
     * @param player the player
     * @param corner the clicked block location
     * @param second true for the second corner, false for the first
     */
    public void select(final UUID player, final Location corner, final boolean second) {
        if (player == null || corner == null || corner.getWorld() == null) {
            return;
        }
        final Location block = new Location(corner.getWorld(), corner.getBlockX(), corner.getBlockY(), corner.getBlockZ());
        this.selections.merge(player, new Selection(second ? null : block, second ? block : null), (existing, added) ->
                new Selection(second ? existing.getFirst() : block, second ? block : existing.getSecond()));
    }

    /**
     * The two corners a player has selected, or null when they have not started a selection.
     *
     * @param player the player's UUID
     * @return the selection or null
     */
    public Selection selection(final UUID player) {
        return player == null ? null : this.selections.get(player);
    }

    /** Forgets a player's selection, so one claim's corners are not reused by accident. */
    public void clearSelection(final UUID player) {
        if (player != null) {
            this.selections.remove(player);
        }
    }

    /**
     * Checks a selection for a new claim without writing anything.
     *
     * @param name the intended claim name
     * @param first the first corner
     * @param second the second corner
     * @return the normalised selection
     * @throws ClaimException naming the rule that refuses the selection
     */
    public Selection validate(final String name, final Location first, final Location second) throws ClaimException {
        if (!isValidName(name)) {
            throw new ClaimException("claimInvalidName", name == null ? "" : name);
        }
        if (first == null || second == null) {
            throw new ClaimException("claimNoSelection");
        }
        final World firstWorld = first.getWorld();
        final World secondWorld = second.getWorld();
        if (firstWorld == null || secondWorld == null || !firstWorld.getName().equals(secondWorld.getName())) {
            throw new ClaimException("claimDifferentWorlds");
        }
        if (this.snapshot.containsKey(name)) {
            throw new ClaimException("claimNameTaken", name);
        }
        final int minX = Math.min(first.getBlockX(), second.getBlockX());
        final int minY = Math.min(first.getBlockY(), second.getBlockY());
        final int minZ = Math.min(first.getBlockZ(), second.getBlockZ());
        final int maxX = Math.max(first.getBlockX(), second.getBlockX());
        final int maxY = Math.max(first.getBlockY(), second.getBlockY());
        final int maxZ = Math.max(first.getBlockZ(), second.getBlockZ());
        final long blocks = (long) (maxX - minX + 1) * (long) (maxY - minY + 1) * (long) (maxZ - minZ + 1);
        final long max = maxArea();
        if (blocks > max) {
            throw new ClaimException("claimTooLarge", String.valueOf(blocks), String.valueOf(max));
        }
        for (final Claim existing : this.snapshot.values()) {
            if (existing.overlaps(firstWorld.getName(), minX, minY, minZ, maxX, maxY, maxZ)) {
                throw new ClaimException("claimOverlaps", existing.getName());
            }
        }
        return new Selection(new Location(firstWorld, minX, minY, minZ), new Location(firstWorld, maxX, maxY, maxZ));
    }

    /**
     * Creates a claim over the two corners, writing it to {@code claims.yml} before it is served.
     *
     * @param name the claim name
     * @param owner the owner's UUID
     * @param ownerName the owner's current name
     * @param first the first corner
     * @param second the second corner
     * @return the stored claim
     * @throws ClaimException when the selection breaks a rule
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim create(final String name, final UUID owner, final String ownerName, final Location first,
            final Location second) throws ClaimException {
        synchronized (this.writeLock) {
            final Selection selection = validate(name, first, second);
            final Location min = selection.getFirst();
            final Location max = selection.getSecond();
            final Claim claim = new Claim(name, owner, ownerName, min.getWorld().getName(), min.getBlockX(),
                    min.getBlockY(), min.getBlockZ(), max.getBlockX(), max.getBlockY(), max.getBlockZ(), true, true,
                    false, Collections.<UUID, Claim.Trust>emptyMap(), BigDecimal.ZERO);
            write(claim);
            final Map<String, Claim> updated = new LinkedHashMap<>(this.snapshot);
            updated.put(name, claim);
            this.snapshot = Collections.unmodifiableMap(updated);
            return claim;
        }
    }

    /**
     * Deletes a claim from the file and stops serving it.
     *
     * @param name the claim name
     * @throws ClaimException when no claim has that name
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public void remove(final String name) throws ClaimException {
        synchronized (this.writeLock) {
            final String key = name == null ? null : name.toLowerCase(Locale.ENGLISH);
            if (key == null || !this.snapshot.containsKey(key)) {
                throw new ClaimException("claimNotFound", name == null ? "" : name);
            }
            final CommentedConfigurationNode stored = this.config.getRootNode().copy();
            this.config.removeProperty("claims." + key);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                this.config.getRootNode().from(stored);
                throw new IllegalStateException("claims.yml refused the removal of claim '" + key + "': "
                        + refused.getMessage(), refused);
            }
            final Map<String, Claim> updated = new LinkedHashMap<>(this.snapshot);
            updated.remove(key);
            this.snapshot = Collections.unmodifiableMap(updated);
        }
    }

    /**
     * Adds or updates one trusted player on a claim.
     *
     * @param name the claim name
     * @param player the trusted player's UUID
     * @param playerName the trusted player's name
     * @param permissions the permissions granted
     * @return the updated claim
     * @throws ClaimException when no claim has that name
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim trust(final String name, final UUID player, final String playerName, final Set<String> permissions)
            throws ClaimException {
        synchronized (this.writeLock) {
            final Claim claim = require(name);
            final Set<String> allowed = new LinkedHashSet<>();
            for (final String permission : permissions) {
                if (Claim.ALL_PERMISSIONS.contains(permission)) {
                    allowed.add(permission);
                }
            }
            final Claim updated = claim.withTrusted(player, new Claim.Trust(playerName, allowed));
            publish(updated);
            return updated;
        }
    }

    /**
     * Removes one trusted player from a claim.
     *
     * @param name the claim name
     * @param player the trusted player's UUID
     * @return the updated claim
     * @throws ClaimException when no claim has that name
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim untrust(final String name, final UUID player) throws ClaimException {
        synchronized (this.writeLock) {
            final Claim claim = require(name);
            final Claim updated = claim.withTrusted(player, null);
            publish(updated);
            return updated;
        }
    }

    /**
     * Sets one protection flag on a claim.
     *
     * @param name the claim name
     * @param flag one of {@code build}, {@code containers} or {@code pvp}
     * @param value the new value
     * @return the updated claim
     * @throws ClaimException when no claim has that name or the flag is unknown
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim setFlag(final String name, final String flag, final boolean value) throws ClaimException {
        if (!"build".equals(flag) && !"containers".equals(flag) && !"pvp".equals(flag)) {
            throw new ClaimException("claimUnknownFlag", flag == null ? "" : flag);
        }
        synchronized (this.writeLock) {
            final Claim updated = require(name).withFlag(flag, value);
            publish(updated);
            return updated;
        }
    }

    /**
     * Lists a claim for another player to buy at a price.
     *
     * @param name the claim name
     * @param price the asking price, greater than zero
     * @return the updated claim
     * @throws ClaimException when no claim has that name or the price is not positive
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim sell(final String name, final BigDecimal price) throws ClaimException {
        if (price == null || price.signum() <= 0) {
            throw new ClaimException("claimBadPrice", price == null ? "0" : price.toPlainString());
        }
        synchronized (this.writeLock) {
            final Claim updated = require(name).withForSale(price.stripTrailingZeros());
            publish(updated);
            return updated;
        }
    }

    /**
     * Takes a claim off the market.
     *
     * @param name the claim name
     * @return the updated claim
     * @throws ClaimException when no claim has that name
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim cancelSale(final String name) throws ClaimException {
        synchronized (this.writeLock) {
            final Claim updated = require(name).withForSale(BigDecimal.ZERO);
            publish(updated);
            return updated;
        }
    }

    /**
     * Hands a claim to a new owner and clears its sale price.
     *
     * @param name the claim name
     * @param newOwner the new owner's UUID
     * @param newOwnerName the new owner's current name
     * @return the updated claim
     * @throws ClaimException when no claim has that name
     * @throws IllegalStateException when {@code claims.yml} refuses the write
     */
    public Claim transfer(final String name, final UUID newOwner, final String newOwnerName) throws ClaimException {
        synchronized (this.writeLock) {
            final Claim updated = require(name).withOwner(newOwner, newOwnerName);
            publish(updated);
            return updated;
        }
    }

    private Claim require(final String name) throws ClaimException {
        final String key = name == null ? null : name.toLowerCase(Locale.ENGLISH);
        final Claim claim = key == null ? null : this.snapshot.get(key);
        if (claim == null) {
            throw new ClaimException("claimNotFound", name == null ? "" : name);
        }
        return claim;
    }

    private void publish(final Claim updated) {
        write(updated);
        final Map<String, Claim> next = new LinkedHashMap<>(this.snapshot);
        next.put(updated.getName(), updated);
        this.snapshot = Collections.unmodifiableMap(next);
    }

    private void write(final Claim claim) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        final String base = "claims." + claim.getName();
        this.config.removeProperty(base);
        this.config.setProperty(base + ".owner", claim.getOwner().toString());
        this.config.setProperty(base + ".owner-name", claim.getOwnerName());
        this.config.setProperty(base + ".world", claim.getWorld());
        this.config.setProperty(base + ".min.x", (long) claim.getMinX());
        this.config.setProperty(base + ".min.y", (long) claim.getMinY());
        this.config.setProperty(base + ".min.z", (long) claim.getMinZ());
        this.config.setProperty(base + ".max.x", (long) claim.getMaxX());
        this.config.setProperty(base + ".max.y", (long) claim.getMaxY());
        this.config.setProperty(base + ".max.z", (long) claim.getMaxZ());
        this.config.setProperty(base + ".flags.build", claim.isBuildProtected());
        this.config.setProperty(base + ".flags.containers", claim.isContainerProtected());
        this.config.setProperty(base + ".flags.pvp", claim.isPvpAllowed());
        this.config.setProperty(base + ".for-sale", claim.getForSale().toPlainString());
        for (final Map.Entry<UUID, Claim.Trust> entry : claim.getTrusted().entrySet()) {
            final String trustBase = base + ".trusted." + entry.getKey();
            this.config.setProperty(trustBase + ".name", entry.getValue().getName());
            this.config.setProperty(trustBase + ".permissions", new ArrayList<>(entry.getValue().getPermissions()));
        }
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("claims.yml refused the write of claim '" + claim.getName() + "': "
                    + refused.getMessage(), refused);
        }
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** Two corners a player selected with the claim wand. */
    public static final class Selection {
        private final Location first;
        private final Location second;

        Selection(final Location first, final Location second) {
            this.first = first == null ? null : first.clone();
            this.second = second == null ? null : second.clone();
        }

        public Location getFirst() {
            return this.first == null ? null : this.first.clone();
        }

        public Location getSecond() {
            return this.second == null ? null : this.second.clone();
        }

        /** Whether both corners have been chosen. */
        public boolean isComplete() {
            return this.first != null && this.second != null;
        }

        /** How many blocks the two corners span, or zero until both are chosen. */
        public long blocks() {
            if (!isComplete()) {
                return 0L;
            }
            return (long) (Math.abs(this.first.getBlockX() - this.second.getBlockX()) + 1)
                    * (long) (Math.abs(this.first.getBlockY() - this.second.getBlockY()) + 1)
                    * (long) (Math.abs(this.first.getBlockZ() - this.second.getBlockZ()) + 1);
        }
    }

    /** A rule that refuses a claim action, carrying the message key and arguments the command answers with. */
    public static final class ClaimException extends Exception {
        private final String key;
        private final Object[] args;

        ClaimException(final String key, final Object... args) {
            super(key);
            this.key = key;
            this.args = args;
        }

        public String getKey() {
            return this.key;
        }

        public Object[] getArgs() {
            return this.args;
        }
    }

    /** A parsed {@code claims.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Map<String, Claim> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, Claim> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
