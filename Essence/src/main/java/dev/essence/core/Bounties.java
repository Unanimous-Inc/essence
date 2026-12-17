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
package dev.essence.core;

import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.IEssence;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Persistent storage for the money placed on players' heads, saved in bounties.yml.
 * The pool is held by the plugin: it is taken from whoever places a bounty and paid
 * to whoever kills the target.
 */
public final class Bounties implements dev.essence.core.IConf {

    private final EssenceConfiguration config;
    private final Map<String, Entry> bounties = new LinkedHashMap<>();

    public Bounties(final IEssence ess) {
        this(new File(ess.getDataFolder(), "bounties.yml"));
    }

    Bounties(final File file) {
        this.config = new EssenceConfiguration(file);
        reloadConfig();
    }

    /**
     * Returns the configuration this store reads, so a reload can install a node it has already validated rather than
     * letting the store read the file again.
     *
     * @return this store's configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    @Override
    public void reloadConfig() {
        synchronized (bounties) {
            config.load();
            bounties.clear();
            for (final String key : ConfigurateUtil.getKeys(config.getSection("bounties"))) {
                final BigDecimal total = config.getBigDecimal("bounties." + key + ".total", BigDecimal.ZERO);
                if (total.compareTo(BigDecimal.ZERO) > 0) {
                    bounties.put(key.toLowerCase(Locale.ENGLISH), new Entry(key, total));
                }
            }
        }
    }

    /**
     * Adds to the pool on a player.
     *
     * @return the new total
     */
    public BigDecimal add(final String target, final BigDecimal amount) {
        if (target == null || target.isEmpty() || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return get(target);
        }
        final String key = target.toLowerCase(Locale.ENGLISH);
        synchronized (bounties) {
            final Entry existing = bounties.get(key);
            final BigDecimal total = existing == null ? amount : existing.getTotal().add(amount);
            bounties.put(key, new Entry(existing == null ? target : existing.getTarget(), total));
            config.setProperty("bounties." + key + ".total", total);
            // Money changed hands, so the write must land before the command returns.
            config.blockingSave();
            return total;
        }
    }

    /** The pool on a player, or zero. */
    public BigDecimal get(final String target) {
        if (target == null) {
            return BigDecimal.ZERO;
        }
        synchronized (bounties) {
            final Entry entry = bounties.get(target.toLowerCase(Locale.ENGLISH));
            return entry == null ? BigDecimal.ZERO : entry.getTotal();
        }
    }

    /**
     * Removes the pool on a player and hands it to the caller.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code bounties.yml} may spell the player
     * {@code Steve:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve to a
     * virtual node, remove nothing and let the save write the pool back — which a restart pays out again.</p>
     *
     * @return the pool that was there, or null when the player had no bounty or it could not be cleared
     */
    public BigDecimal claim(final String target) {
        if (target == null) {
            return null;
        }
        final String key = target.toLowerCase(Locale.ENGLISH);
        synchronized (bounties) {
            final Entry entry = bounties.get(key);
            if (entry == null || !ConfigurateUtil.removeChild(config.getSection("bounties"), key)) {
                return null;
            }
            bounties.remove(key);
            config.blockingSave();
            return entry.getTotal();
        }
    }

    /** Every pool, richest first. */
    public List<Entry> top() {
        synchronized (bounties) {
            final List<Entry> entries = new ArrayList<>(bounties.values());
            entries.sort(new Comparator<Entry>() {
                @Override
                public int compare(final Entry left, final Entry right) {
                    return right.getTotal().compareTo(left.getTotal());
                }
            });
            return Collections.unmodifiableList(entries);
        }
    }

    /** A single pool. */
    public static final class Entry {
        private final String target;
        private final BigDecimal total;

        private Entry(final String target, final BigDecimal total) {
            this.target = target;
            this.total = total;
        }

        public String getTarget() {
            return target;
        }

        public BigDecimal getTotal() {
            return total;
        }
    }
}
