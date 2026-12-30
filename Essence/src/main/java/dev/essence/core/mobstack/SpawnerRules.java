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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.List;
import java.util.Locale;

/**
 * The {@code mobstack.spawner} rules one spawner cycle reads: how many mobs it spawns, how far out they land, the
 * most alive around it, whether they are held inside that radius, and the per-world and per-region switches.
 */
public final class SpawnerRules {

    /** Mobs one cycle spawns when {@code spawn-count} is unset. */
    public static final int DEFAULT_COUNT = 1;
    /** Blocks a spawned mob may land from the block when {@code radius} is unset; zero puts it on the block. */
    public static final double DEFAULT_RADIUS = 0.0D;
    /** Most mobs alive around one spawner when {@code max-mobs} is unset. */
    public static final int DEFAULT_MAX_MOBS = 16;
    /** Most spawners a block holds when {@code stack-cap} is unset. */
    public static final int DEFAULT_STACK_CAP = 16;
    /** Percent of the base interval each extra spawner shaves when {@code stack-speed-percent} is unset. */
    public static final int DEFAULT_SPEED_PERCENT = 10;
    /** The floor the stacked interval never drops below when {@code stack-min-interval} is unset. */
    public static final int DEFAULT_MIN_INTERVAL = 20;
    /** The stack hologram line when {@code stack-hologram-format} is unset. */
    public static final String DEFAULT_HOLOGRAM_FORMAT = "&e{type} Spawner &7x{stack}";
    /** The dropped spawner's display name when {@code stack-name-format} is unset. */
    public static final String DEFAULT_NAME_FORMAT = "&e{type} Spawner &7x{stack}";
    /** The dropped spawner's stack lore line when {@code stack-lore-format} is unset. */
    public static final String DEFAULT_STACK_LORE = "&7Stack: &e{stack}";
    /** The dropped spawner's owner lore line when {@code owner-lore-format} is unset. */
    public static final String DEFAULT_OWNER_LORE = "&7Owner: &e{owner}";
    /** The dropped spawner's tier lore line when {@code tier-lore-format} is unset. */
    public static final String DEFAULT_TIER_LORE = "&7Tier: &e{tier}";

    private final Essence ess;

    /**
     * Reads the rules off the live config.
     *
     * @param ess the plugin
     */
    public SpawnerRules(final Essence ess) {
        this.ess = ess;
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** The mobs one cycle spawns, at least one. */
    public int count() {
        return Math.max(1, this.config().getInt("mobstack.spawner.spawn-count", DEFAULT_COUNT));
    }

    /** How far from the block a spawned mob may land, in blocks. */
    public double radius() {
        return Math.max(0.0D, this.config().getDouble("mobstack.spawner.radius", DEFAULT_RADIUS));
    }

    /** The most mobs of the spawner's type alive around it before it stops, or 0 for no limit. */
    public int maxMobs() {
        return Math.max(0, this.config().getInt("mobstack.spawner.max-mobs", DEFAULT_MAX_MOBS));
    }

    /** Whether a spawned mob is held inside the radius. */
    public boolean contained() {
        return this.config().getBoolean("mobstack.spawner.contained", false);
    }

    /** The most spawners one block holds. */
    public int stackCap() {
        return Math.max(1, this.config().getInt("mobstack.spawner.stack-cap", DEFAULT_STACK_CAP));
    }

    /** The percent of the base interval each extra spawner shaves, from 0 to 100. */
    public int speedPercent() {
        return Math.min(100, Math.max(0, this.config().getInt("mobstack.spawner.stack-speed-percent",
                DEFAULT_SPEED_PERCENT)));
    }

    /** The floor the stacked interval never drops below. */
    public int minInterval() {
        return Math.max(1, this.config().getInt("mobstack.spawner.stack-min-interval", DEFAULT_MIN_INTERVAL));
    }

    /**
     * The ticks between two spawn cycles for a block holding a stack: each spawner past the first shaves
     * {@link #speedPercent()} of the base interval, and the result never falls below {@link #minInterval()}.
     *
     * @param base the interval of a single spawner
     * @param stack how many spawners the block holds
     * @return the ticks to wait between two cycles
     */
    public int effectiveInterval(final int base, final int stack) {
        return this.effectiveInterval(base, stack, 0);
    }

    /**
     * The ticks between two spawn cycles for a stacked and upgraded spawner: the stack curve first, then the tier's
     * own speed percent off what is left, never below {@link #minInterval()}.
     *
     * @param base the interval of a single spawner
     * @param stack how many spawners the block holds
     * @param tier the upgrade tier bought for the block, zero for none
     * @return the ticks to wait between two cycles
     */
    public int effectiveInterval(final int base, final int stack, final int tier) {
        final int stacked;
        if (stack <= 1) {
            stacked = Math.max(1, base);
        } else {
            final long cut = (long) base * this.speedPercent() * (stack - 1) / 100L;
            stacked = (int) Math.max(this.minInterval(), base - cut);
        }
        final int tierCut = this.tierSpeedPercent(tier);
        if (tierCut <= 0) {
            return stacked;
        }
        return (int) Math.max(this.minInterval(), stacked - (long) stacked * tierCut / 100L);
    }

    /** Whether spawner tiers are sold through the upgrade screen. */
    public boolean upgradesEnabled() {
        return this.config().getBoolean("mobstack.spawner.upgrades.enabled", true);
    }

    /** The highest tier the config prices, zero when none is configured. */
    public int maxTier() {
        final CommentedConfigurationNode tiers = this.config().getSection("mobstack.spawner.upgrades.tiers");
        if (tiers == null) {
            return 0;
        }
        int highest = 0;
        for (final Object key : tiers.childrenMap().keySet()) {
            try {
                highest = Math.max(highest, Integer.parseInt(String.valueOf(key)));
            } catch (final NumberFormatException notATier) {
                // A non-numeric key is not a tier.
            }
        }
        return highest;
    }

    private CommentedConfigurationNode tierNode(final int tier) {
        final CommentedConfigurationNode tiers = this.config().getSection("mobstack.spawner.upgrades.tiers");
        if (tiers == null) {
            return null;
        }
        for (final Object key : tiers.childrenMap().keySet()) {
            if (String.valueOf(key).equals(String.valueOf(tier))) {
                return tiers.node(key);
            }
        }
        return null;
    }

    /**
     * The money one tier costs.
     *
     * @param tier the tier bought, at least one
     * @return the price, zero when the tier is free or unpriced
     */
    public double tierCost(final int tier) {
        final CommentedConfigurationNode node = this.tierNode(tier);
        return node == null ? 0.0D : Math.max(0.0D, node.node("cost").getDouble(0.0D));
    }

    /**
     * The item one tier is bought with, or an empty string when the tier is bought with money.
     *
     * @param tier the tier bought, at least one
     * @return the material name, empty for a money price
     */
    public String tierItem(final int tier) {
        final CommentedConfigurationNode node = this.tierNode(tier);
        final String raw = node == null ? "" : node.node("item").getString("");
        return raw == null ? "" : raw.trim();
    }

    /**
     * How many of {@link #tierItem(int)} one tier costs.
     *
     * @param tier the tier bought, at least one
     * @return the count, at least one
     */
    public int tierItemAmount(final int tier) {
        final CommentedConfigurationNode node = this.tierNode(tier);
        return Math.max(1, node == null ? 1 : node.node("item-amount").getInt(1));
    }

    /**
     * The percent of the cycle the tier shaves off the interval.
     *
     * @param tier the upgrade tier, zero for none
     * @return the percent, from 0 to 90
     */
    public int tierSpeedPercent(final int tier) {
        if (tier <= 0) {
            return 0;
        }
        final CommentedConfigurationNode node = this.tierNode(tier);
        return Math.min(90, Math.max(0, node == null ? 0 : node.node("speed-percent").getInt(0)));
    }

    /**
     * How many drops one mob spawns for the tier.
     *
     * @param tier the upgrade tier, zero for none
     * @return the multiplier, at least one
     */
    public double tierDropMultiplier(final int tier) {
        if (tier <= 0) {
            return 1.0D;
        }
        final CommentedConfigurationNode node = this.tierNode(tier);
        return Math.max(1.0D, node == null ? 1.0D : node.node("drop-multiplier").getDouble(1.0D));
    }

    /**
     * The most mobs alive around the spawner at a tier: the tier's own capacity when it sets one, else
     * {@link #maxMobs()}.
     *
     * @param tier the upgrade tier, zero for none
     * @return the limit, zero for no limit
     */
    public int capacity(final int tier) {
        final CommentedConfigurationNode node = tier <= 0 ? null : this.tierNode(tier);
        final int own = node == null ? 0 : node.node("capacity").getInt(0);
        return own > 0 ? own : this.maxMobs();
    }

    /** The dropped spawner item's tier lore line. */
    public String tierLore() {
        return text("mobstack.spawner.upgrades.tier-lore-format", DEFAULT_TIER_LORE);
    }

    /** Whether a stack of two or more floats a hologram above the block. */
    public boolean stackHologram() {
        return this.config().getBoolean("mobstack.spawner.stack-hologram", true);
    }

    /** The hologram line for a stack. */
    public String hologramFormat() {
        return text("mobstack.spawner.stack-hologram-format", DEFAULT_HOLOGRAM_FORMAT);
    }

    /** The dropped spawner item's display name. */
    public String nameFormat() {
        return text("mobstack.spawner.stack-name-format", DEFAULT_NAME_FORMAT);
    }

    /** The dropped spawner item's stack lore line. */
    public String stackLore() {
        return text("mobstack.spawner.stack-lore-format", DEFAULT_STACK_LORE);
    }

    /** The dropped spawner item's owner lore line. */
    public String ownerLore() {
        return text("mobstack.spawner.owner-lore-format", DEFAULT_OWNER_LORE);
    }

    /**
     * The loot table of one spawner mob: the entries read from {@code mobstack.spawner.drops.<type>} in the order
     * they are written.
     *
     * @param type the mob's type
     * @return the configured entries, empty when the mob has none
     */
    public List<String> dropLines(final EntityType type) {
        return this.config().getList(this.typePath("mobstack.spawner.drops.", type), String.class);
    }

    /** Whether the loot table replaces the mob's vanilla drops rather than adding to them. */
    public boolean dropsReplace() {
        return "replace".equalsIgnoreCase(this.config().getString("mobstack.spawner.drops.mode", "replace"));
    }

    /** Whether a rolled drop lands on the ground; false sends it straight to the killer's inventory. */
    public boolean keepOnGround() {
        return this.config().getBoolean("mobstack.spawner.drops.keep-on-ground", true);
    }

    /**
     * The money one kill of a spawner mob pays the killer.
     *
     * @param type the mob's type
     * @return the payout, zero when the server pays none
     */
    public double moneyPerKill(final EntityType type) {
        return Math.max(0.0D, this.config().getDouble(
                this.typePath("mobstack.spawner.economy.money-per-kill.", type), 0.0D));
    }

    /**
     * The experience one spawner mob's death drops.
     *
     * @param type the mob's type
     * @return the experience, zero when the server sets none
     */
    public int xpPerKill(final EntityType type) {
        return Math.max(0, this.config().getInt(this.typePath("mobstack.spawner.economy.xp.", type), 0));
    }

    private String typePath(final String prefix, final EntityType type) {
        final String upper = prefix + type.name();
        if (this.config().hasProperty(upper)) {
            return upper;
        }
        final String lower = prefix + type.name().toLowerCase(Locale.ENGLISH);
        return this.config().hasProperty(lower) ? lower : upper;
    }

    private String text(final String path, final String fallback) {
        final String configured = this.config().getString(path, fallback);
        return configured == null || configured.isEmpty() ? fallback : configured;
    }

    /**
     * Whether a spawner at a location may run: its world is not switched to false and the first region box holding
     * the block does not refuse it.
     *
     * @param at the spawner's block
     * @return true when the switches allow the spawner
     */
    public boolean allows(final Location at) {
        final World world = at.getWorld();
        if (world == null) {
            return false;
        }
        final EssenceConfiguration config = this.config();
        if (!config.getBoolean("mobstack.spawner.worlds." + world.getName(), true)) {
            return false;
        }
        final CommentedConfigurationNode regions = config.getSection("mobstack.spawner.regions");
        if (regions == null) {
            return true;
        }
        for (final Object key : regions.childrenMap().keySet()) {
            final String path = "mobstack.spawner.regions." + key;
            if (!world.getName().equals(config.getString(path + ".world", ""))) {
                continue;
            }
            if (at.getBlockX() < config.getInt(path + ".min-x", 0)
                    || at.getBlockY() < config.getInt(path + ".min-y", 0)
                    || at.getBlockZ() < config.getInt(path + ".min-z", 0)
                    || at.getBlockX() > config.getInt(path + ".max-x", 0)
                    || at.getBlockY() > config.getInt(path + ".max-y", 0)
                    || at.getBlockZ() > config.getInt(path + ".max-z", 0)) {
                continue;
            }
            return config.getBoolean(path + ".allow", true);
        }
        return true;
    }
}
