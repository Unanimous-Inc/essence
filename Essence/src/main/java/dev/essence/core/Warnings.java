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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Persistent storage for player warnings, saved in warn.yml. */
public final class Warnings implements dev.essence.core.IConf {

    private static final char SEPARATOR = ';';
    private static final char ESCAPE = '\\';

    private final EssenceConfiguration config;
    private final Map<String, List<Warning>> warnings = new LinkedHashMap<>();

    public Warnings(final IEssence ess) {
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), "warn.yml"));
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
        synchronized (warnings) {
            config.load();
            warnings.clear();
            for (final String playerKey : ConfigurateUtil.getKeys(config.getSection("warnings"))) {
                final String player = playerKey.toLowerCase(Locale.ENGLISH);
                if (player.isEmpty()) {
                    continue;
                }
                final List<Warning> entries = new ArrayList<>();
                for (final String raw : config.getList("warnings." + playerKey, String.class)) {
                    final Warning warning = Warning.parse(raw);
                    if (warning != null) {
                        entries.add(warning);
                    }
                }
                if (!entries.isEmpty()) {
                    warnings.put(player, entries);
                }
            }
        }
    }

    public void add(final String player, final String issuer, final String reason) {
        if (player == null || player.isEmpty()) {
            return;
        }
        final String key = player.toLowerCase(Locale.ENGLISH);
        synchronized (warnings) {
            final List<Warning> entries = warnings.get(key);
            final List<Warning> updated = entries == null ? new ArrayList<Warning>() : new ArrayList<>(entries);
            updated.add(new Warning(System.currentTimeMillis(), issuer, reason));
            warnings.put(key, updated);
            save(key, updated);
        }
    }

    public List<Warning> get(final String player) {
        if (player == null) {
            return Collections.emptyList();
        }
        synchronized (warnings) {
            final List<Warning> entries = warnings.get(player.toLowerCase(Locale.ENGLISH));
            return entries == null ? Collections.<Warning>emptyList() : Collections.unmodifiableList(new ArrayList<>(entries));
        }
    }

    /**
     * Clears a player's warnings and returns how many were removed.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code warn.yml} may spell the owner
     * {@code Steve:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve to a
     * virtual node, remove nothing and let the save write the warnings back.</p>
     *
     * @return the number of warnings removed, zero when the player had none
     */
    public int clear(final String player) {
        if (player == null) {
            return 0;
        }
        final String key = player.toLowerCase(Locale.ENGLISH);
        synchronized (warnings) {
            final List<Warning> removed = warnings.get(key);
            if (removed == null || !ConfigurateUtil.removeChild(config.getSection("warnings"), key)) {
                return 0;
            }
            warnings.remove(key);
            config.blockingSave();
            return removed.size();
        }
    }

    public List<String> getPlayers() {
        synchronized (warnings) {
            return new ArrayList<>(warnings.keySet());
        }
    }

    private void save(final String key, final List<Warning> entries) {
        final List<String> serialized = new ArrayList<>();
        for (final Warning warning : entries) {
            serialized.add(warning.serialize());
        }
        config.setProperty("warnings." + key, serialized);
        config.save();
    }

    /** A single warning record. */
    public static final class Warning {
        private final long time;
        private final String issuer;
        private final String reason;

        Warning(final long time, final String issuer, final String reason) {
            this.time = time;
            this.issuer = issuer;
            this.reason = reason;
        }

        public long getTime() {
            return time;
        }

        public String getIssuer() {
            return issuer;
        }

        public String getReason() {
            return reason;
        }

        String serialize() {
            return String.valueOf(time) + SEPARATOR + escape(issuer) + SEPARATOR + escape(reason);
        }

        static Warning parse(final String raw) {
            if (raw == null) {
                return null;
            }
            final String[] parts = splitRecord(raw, 3);
            if (parts.length != 3) {
                return null;
            }
            try {
                return new Warning(Long.parseLong(parts[0]), unescape(parts[1]), unescape(parts[2]));
            } catch (final NumberFormatException e) {
                return null;
            }
        }

        /**
         * Splits a record into at most {@code limit} fields without breaking on an escaped separator, so a
         * reason or issuer containing {@code ;} cannot shift the layout.
         */
        private static String[] splitRecord(final String raw, final int limit) {
            final List<String> fields = new ArrayList<>(limit);
            final StringBuilder current = new StringBuilder(raw.length());
            for (int i = 0; i < raw.length(); i++) {
                final char c = raw.charAt(i);
                if (c == ESCAPE && i + 1 < raw.length()) {
                    current.append(c).append(raw.charAt(i + 1));
                    i++;
                    continue;
                }
                if (c == SEPARATOR && fields.size() < limit - 1) {
                    fields.add(current.toString());
                    current.setLength(0);
                    continue;
                }
                current.append(c);
            }
            fields.add(current.toString());
            return fields.toArray(new String[0]);
        }

        static String escape(final String value) {
            if (value == null) {
                return "";
            }
            final String flattened = value.replace('\n', ' ').replace('\r', ' ');
            final StringBuilder escaped = new StringBuilder(flattened.length());
            for (int i = 0; i < flattened.length(); i++) {
                final char c = flattened.charAt(i);
                if (c == ESCAPE || c == SEPARATOR) {
                    escaped.append(ESCAPE);
                }
                escaped.append(c);
            }
            return escaped.toString();
        }

        static String unescape(final String value) {
            if (value == null) {
                return "";
            }
            final StringBuilder plain = new StringBuilder(value.length());
            for (int i = 0; i < value.length(); i++) {
                final char c = value.charAt(i);
                if (c == ESCAPE && i + 1 < value.length()) {
                    final char next = value.charAt(i + 1);
                    if (next == ESCAPE || next == SEPARATOR) {
                        plain.append(next);
                        i++;
                        continue;
                    }
                }
                plain.append(c);
            }
            return plain.toString();
        }
    }
}
