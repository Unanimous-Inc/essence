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
package dev.essence.core.crates;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The crate store: crate definitions and their weighted loot tables from {@code crates.yml}, plus the crate blocks
 * players open with a key.
 *
 * <p>The definitions are read from file order into one immutable snapshot published with a single assignment, so a
 * reload never serves half a table. Binding or unbinding a block is written to {@code crates.yml} before the snapshot
 * changes; a refused write restores the blocks section and throws, so a message never claims a binding the file does
 * not hold.</p>
 */
public final class Crates implements IConf {

    public static final String FILE_NAME = "crates.yml";
    public static final int DEFAULT_ANIMATION_TICKS = 20;
    public static final int DEFAULT_CLOSE_DELAY_TICKS = 20;
    public static final int DEFAULT_MAX_GIVE_AMOUNT = 64;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The definitions and block bindings being served. A reload publishes a whole new one. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates so two edits made at once cannot lose one another. */
    private final Object writeLock = new Object();
    /** The openings running for each player, primary thread only. */
    private final Map<UUID, CrateOpening> openings = new LinkedHashMap<>();

    /**
     * Loads the store from {@code crates.yml} in the plugin data folder, creating it from the shipped template on the
     * first run.
     *
     * @param ess the plugin
     */
    public Crates(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/crates.yml");
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code crates.yml} into a candidate without touching the definitions the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the definitions the plugin serves, with one assignment.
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

    private static Snapshot build(final CommentedConfigurationNode root) {
        final Map<String, CrateDefinition> crates = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("crates");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = section.node(key);
            final String configuredName = node.node("display-name").getString("");
            final String displayName = configuredName == null || configuredName.isEmpty() ? id : configuredName;
            final String keyMaterialName = node.node("key").node("material").getString("");
            Material keyMaterial = material(keyMaterialName);
            if (keyMaterial == null || !keyMaterial.isItem() || keyMaterial == Material.AIR) {
                if (keyMaterialName != null && !keyMaterialName.isEmpty()) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": crate '" + id + "' names an unknown key material '"
                            + keyMaterialName + "'; using TRIPWIRE_HOOK");
                }
                keyMaterial = Material.TRIPWIRE_HOOK;
            }
            final String configuredKeyName = node.node("key").node("name").getString("");
            final String keyName = configuredKeyName == null || configuredKeyName.isEmpty()
                    ? displayName + " Key" : configuredKeyName;

            final List<LootEntry> loot = new ArrayList<>();
            for (final CommentedConfigurationNode item : node.node("loot").childrenList()) {
                final String materialName = item.node("material").getString("");
                final Material material = material(materialName);
                if (material == null || !material.isItem() || material == Material.AIR) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": crate '" + id + "' has a loot entry with an unknown"
                            + " material '" + materialName + "'; that entry is skipped");
                    continue;
                }
                final int weight = item.node("weight").getInt(1);
                if (weight <= 0) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": crate '" + id + "' has a loot entry for "
                            + material.name() + " with a weight of " + weight + "; that entry is skipped");
                    continue;
                }
                final int amount = Math.max(1, item.node("amount").getInt(1));
                final String name = item.node("name").getString("");
                loot.add(new LootEntry(material, amount, weight, name == null || name.isEmpty() ? null : name,
                        stringList(item.node("lore")), stringList(item.node("commands"))));
            }
            if (loot.isEmpty()) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": crate '" + id + "' has no usable loot entries and is"
                        + " ignored");
                continue;
            }
            crates.put(id, new CrateDefinition(id, displayName, keyMaterial, keyName, loot));
        }

        final Map<BlockPos, String> blocks = new LinkedHashMap<>();
        for (final CommentedConfigurationNode entry : root.node("blocks").childrenList()) {
            final String world = entry.node("world").getString("");
            final String crateId = entry.node("crate").getString("");
            if (world == null || world.isEmpty() || crateId == null || crateId.isEmpty()) {
                continue;
            }
            final String id = crateId.toLowerCase(Locale.ENGLISH);
            if (!crates.containsKey(id)) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": block at " + entry.node("x").getInt(0) + ","
                        + entry.node("y").getInt(0) + "," + entry.node("z").getInt(0) + " in '" + world + "' names the"
                        + " unknown crate '" + crateId + "'; that binding is skipped");
                continue;
            }
            blocks.put(new BlockPos(world, entry.node("x").getInt(0), entry.node("y").getInt(0),
                    entry.node("z").getInt(0)), id);
        }
        return new Snapshot(Collections.unmodifiableMap(crates), Collections.unmodifiableMap(blocks));
    }

    private static Material material(final String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        try {
            return Material.valueOf(name.trim().toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException unknown) {
            return null;
        }
    }

    private static List<String> stringList(final CommentedConfigurationNode node) {
        try {
            final List<String> list = node.getList(String.class);
            return list == null ? Collections.<String>emptyList() : list;
        } catch (final SerializationException notText) {
            Essence.getWrappedLogger().warning(notText.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Every crate definition, keyed by id, in file order.
     *
     * @return the crates
     */
    public Map<String, CrateDefinition> all() {
        return this.snapshot.crates;
    }

    /**
     * The crate under an id, or null when there is none.
     *
     * @param id the crate id, in any case
     * @return the definition, or null
     */
    public CrateDefinition get(final String id) {
        if (id == null) {
            return null;
        }
        return this.snapshot.crates.get(id.toLowerCase(Locale.ENGLISH));
    }

    /**
     * The crate a block location is bound to, or null when the block is not a crate block.
     *
     * @param location the block location
     * @return the crate id, or null
     */
    public String crateAt(final Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        return this.snapshot.blocks.get(BlockPos.of(location));
    }

    /**
     * Binds a block to a crate, writing the binding to {@code crates.yml}.
     *
     * @param crateId the crate id
     * @param location the block location
     * @return true when the crate exists and the block is bound; false for an unknown crate or location
     * @throws IllegalStateException when the file refused the write
     */
    public boolean bindBlock(final String crateId, final Location location) {
        final String id = crateId == null ? null : crateId.toLowerCase(Locale.ENGLISH);
        if (location == null || location.getWorld() == null || id == null || !this.snapshot.crates.containsKey(id)) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedBlocks();
            final Map<BlockPos, String> updated = new LinkedHashMap<>(this.snapshot.blocks);
            updated.put(BlockPos.of(location), id);
            writeBlocks(updated, stored);
            this.snapshot = new Snapshot(this.snapshot.crates, Collections.unmodifiableMap(updated));
            return true;
        }
    }

    /**
     * Unbinds a block from its crate, writing the change to {@code crates.yml}.
     *
     * @param location the block location
     * @return the crate id it was bound to, or null when it was not a crate block
     * @throws IllegalStateException when the file refused the write
     */
    public String unbindBlock(final Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        synchronized (this.writeLock) {
            final BlockPos pos = BlockPos.of(location);
            final String existing = this.snapshot.blocks.get(pos);
            if (existing == null) {
                return null;
            }
            final CommentedConfigurationNode stored = storedBlocks();
            final Map<BlockPos, String> updated = new LinkedHashMap<>(this.snapshot.blocks);
            updated.remove(pos);
            writeBlocks(updated, stored);
            this.snapshot = new Snapshot(this.snapshot.crates, Collections.unmodifiableMap(updated));
            return existing;
        }
    }

    private CommentedConfigurationNode storedBlocks() {
        final CommentedConfigurationNode section = this.config.getSection("blocks");
        return section == null ? null : section.copy();
    }

    private void writeBlocks(final Map<BlockPos, String> blocks, final CommentedConfigurationNode stored) {
        final CommentedConfigurationNode node = this.config.getRootNode().node("blocks");
        try {
            node.set(Collections.emptyList());
            for (final Map.Entry<BlockPos, String> entry : blocks.entrySet()) {
                final CommentedConfigurationNode item = node.appendListNode();
                item.node("world").set(entry.getKey().world);
                item.node("x").set(entry.getKey().x);
                item.node("y").set(entry.getKey().y);
                item.node("z").set(entry.getKey().z);
                item.node("crate").set(entry.getValue());
            }
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            if (stored == null) {
                try {
                    node.set(null);
                } catch (final SerializationException ignored) {
                }
            } else {
                node.from(stored);
            }
            throw new IllegalStateException(FILE_NAME + " refused the block write: " + refused.getMessage(), refused);
        }
    }

    /**
     * Rolls a crate's weighted loot table.
     *
     * @param crate  the crate
     * @param random the source of randomness
     * @return the drop won
     */
    public LootEntry roll(final CrateDefinition crate, final Random random) {
        final int total = crate.totalWeight();
        if (total <= 0) {
            return crate.getLoot().get(0);
        }
        int pick = random.nextInt(total);
        for (final LootEntry entry : crate.getLoot()) {
            pick -= entry.getWeight();
            if (pick < 0) {
                return entry;
            }
        }
        return crate.getLoot().get(crate.getLoot().size() - 1);
    }

    /**
     * Rolls a crate's weighted loot table with the server's thread-local randomness.
     *
     * @param crate the crate
     * @return the drop won
     */
    public LootEntry roll(final CrateDefinition crate) {
        return roll(crate, ThreadLocalRandom.current());
    }

    /**
     * Issues crate keys to a player, dropping any that do not fit in their inventory.
     *
     * @param target the receiver
     * @param crate  the crate the keys open
     * @param amount the number of keys, at least one
     */
    public void giveKeys(final Player target, final CrateDefinition crate, final int amount) {
        int remaining = Math.max(1, amount);
        final int max = Math.max(1, crate.getKeyMaterial().getMaxStackSize());
        while (remaining > 0) {
            final int size = Math.min(remaining, max);
            final ItemStack key = CrateKey.create(this.ess, crate);
            key.setAmount(size);
            final Map<Integer, ItemStack> leftover = target.getInventory().addItem(key);
            for (final ItemStack rest : leftover.values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), rest);
            }
            remaining -= size;
        }
    }

    /**
     * Opens a crate for a player: with the roll animation when configured, or straight to the reward when not.
     *
     * @param player the opener
     * @param crate  the crate
     * @param reward the rolled drop
     */
    public void open(final Player player, final CrateDefinition crate, final LootEntry reward) {
        if (animationEnabled() && animationTicks() > 0) {
            final CrateOpening opening = new CrateOpening(this.ess, this, player, crate, reward);
            this.openings.put(player.getUniqueId(), opening);
            opening.start();
            return;
        }
        grant(player, crate, reward);
    }

    /**
     * Hands a rolled reward to a player, runs its commands and tells them what they won.
     *
     * @param player the opener
     * @param crate  the crate
     * @param reward the drop won
     */
    public void grant(final Player player, final CrateDefinition crate, final LootEntry reward) {
        boolean dropped = false;
        for (final ItemStack stack : reward.createStacks()) {
            final Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
            for (final ItemStack rest : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), rest);
                dropped = true;
            }
        }
        for (final String command : reward.getCommands()) {
            try {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", player.getName()));
            } catch (final RuntimeException failed) {
                Essence.getWrappedLogger().log(Level.WARNING, "crates: reward command '" + command + "' failed for "
                        + player.getName() + ": " + failed.getMessage(), failed);
            }
        }
        final CommandSource source = new CommandSource(this.ess, player);
        source.sendTl("cratesReward", crate.display(), reward.label(), reward.getAmount());
        if (dropped) {
            source.sendTl("cratesRewardDropped");
        }
    }

    /**
     * Gives back the key an interrupted opening consumed.
     *
     * @param player the opener
     * @param crate  the crate the key opened
     */
    public void refundKey(final Player player, final CrateDefinition crate) {
        final ItemStack key = CrateKey.create(this.ess, crate);
        final Map<Integer, ItemStack> leftover = player.getInventory().addItem(key);
        for (final ItemStack rest : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }

    /**
     * Opens the loot preview GUI for a player.
     *
     * @param player the viewer
     * @param crate  the crate to preview
     */
    public void openPreview(final Player player, final CrateDefinition crate) {
        final CrateGui gui = CrateGui.preview(crate);
        gui.setKey(CrateKey.create(this.ess, crate));
        player.openInventory(gui.getInventory());
    }

    /**
     * Whether a player currently has a crate opening in progress.
     *
     * @param id the player's UUID
     * @return true when an opening is running for them
     */
    public boolean isOpening(final UUID id) {
        return id != null && this.openings.containsKey(id);
    }

    void forget(final UUID id) {
        if (id != null) {
            this.openings.remove(id);
        }
    }

    /**
     * Stops every running opening when the module is switched off, giving each consumed key back.
     *
     * @param active whether the module is on
     */
    public void setActive(final boolean active) {
        if (active) {
            return;
        }
        final List<CrateOpening> live = new ArrayList<>(this.openings.values());
        this.openings.clear();
        for (final CrateOpening opening : live) {
            opening.cancelAndRefund();
        }
    }

    /**
     * Whether the inventory roll animation runs before a reward is handed over.
     *
     * @return the {@code crates.animation.enabled} setting
     */
    public boolean animationEnabled() {
        return settings().getConfig().getBoolean("crates.animation.enabled", true);
    }

    /**
     * How many ticks the roll animation lasts.
     *
     * @return the {@code crates.animation.ticks} setting, clamped to 0..200
     */
    public int animationTicks() {
        final int ticks = settings().getConfig().getInt("crates.animation.ticks", DEFAULT_ANIMATION_TICKS);
        return Math.max(0, Math.min(200, ticks));
    }

    /**
     * How long the reward stays on screen before the inventory closes.
     *
     * @return the {@code crates.close-delay-ticks} setting, clamped to 0..200
     */
    public int closeDelayTicks() {
        final int ticks = settings().getConfig().getInt("crates.close-delay-ticks", DEFAULT_CLOSE_DELAY_TICKS);
        return Math.max(0, Math.min(200, ticks));
    }

    /**
     * The most keys {@code /crates give} issues in one command.
     *
     * @return the {@code crates.max-give-amount} setting, at least one
     */
    public int maxGiveAmount() {
        return Math.max(1, settings().getConfig().getInt("crates.max-give-amount", DEFAULT_MAX_GIVE_AMOUNT));
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }

    /** One block position in one world, the key a binding is stored under. */
    private static final class BlockPos {
        private final String world;
        private final int x;
        private final int y;
        private final int z;

        private BlockPos(final String world, final int x, final int y, final int z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        static BlockPos of(final Location location) {
            return new BlockPos(location.getWorld().getName(), location.getBlockX(), location.getBlockY(),
                    location.getBlockZ());
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof BlockPos)) {
                return false;
            }
            final BlockPos pos = (BlockPos) other;
            return this.x == pos.x && this.y == pos.y && this.z == pos.z && this.world.equals(pos.world);
        }

        @Override
        public int hashCode() {
            return Objects.hash(this.world, this.x, this.y, this.z);
        }
    }

    private static final class Snapshot {
        private final Map<String, CrateDefinition> crates;
        private final Map<BlockPos, String> blocks;

        private Snapshot(final Map<String, CrateDefinition> crates, final Map<BlockPos, String> blocks) {
            this.crates = crates;
            this.blocks = blocks;
        }

        static Snapshot empty() {
            return new Snapshot(Collections.<String, CrateDefinition>emptyMap(),
                    Collections.<BlockPos, String>emptyMap());
        }
    }

    /** A parsed {@code crates.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
