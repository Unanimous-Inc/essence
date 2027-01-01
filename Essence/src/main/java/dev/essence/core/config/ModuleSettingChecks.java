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
package dev.essence.core.config;

import dev.essence.core.npcs.Npcs;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.math.BigDecimal;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The {@code config.yml} keys each module's settings screen offers, keyed by the module id, and the values each one
 * accepts.
 *
 * <p>The screen edits one key at a time through the config editor, so a row's id is the key under the module's own
 * section and {@link #path(String, String)} turns it into the path the editor writes. A value that is not what the
 * key's {@link Kind} accepts is refused by {@link #problemsIn} before the draft reaches the disk.</p>
 */
public final class ModuleSettingChecks {

    /** What a setting accepts, and the words a refusal names it with. */
    public enum Kind {
        PERCENT("a percent from 0 to 100", 0, 100, true),
        WHOLE_PERCENT("a whole percent from 0 to 100", 0, 100, false),
        LOTS("a whole number of lots from 1", 1, Integer.MAX_VALUE, false),
        PRICE("a price from 0", 0, Double.MAX_VALUE, true),
        HOURS("a number of hours from 1", 1, Integer.MAX_VALUE, true),
        SECONDS("a number of seconds from 0", 0, Integer.MAX_VALUE, false),
        TIMEOUT("a whole number of seconds from 1, or -1 for no limit", -1, Integer.MAX_VALUE, false) {
            @Override
            public boolean accepts(final Object raw) {
                try {
                    final long seconds = Long.parseLong(String.valueOf(raw).trim());
                    return seconds == -1L || seconds >= 1L;
                } catch (final NumberFormatException notANumber) {
                    return false;
                }
            }
        },
        COUNT("a whole number from 1", 1, Integer.MAX_VALUE, false),
        COUNT_FROM_ZERO("a whole number from 0", 0, Integer.MAX_VALUE, false),
        DISTANCE("a number of blocks from 0", 0, Double.MAX_VALUE, true),
        TICKS("a whole number of ticks from 1", 1, 72000, false),
        COOLDOWN("a whole number of seconds from 1", 1, 3600, false),
        AMOUNT("a whole amount from 0", 0, Double.MAX_VALUE, false),
        HOURS_FROM_ZERO("a number of hours from 0", 0, Integer.MAX_VALUE, true),
        MINUTES("a number of minutes from 0", 0, Integer.MAX_VALUE, false),
        FLAG("true or false", 0, 0, false),
        SPACING("a line spacing from 0.05 to 10", 0.05, 10, true),
        REFRESH("a number of seconds from 0 to 3600", 0, 3600, false),
        MILLIS("a number of milliseconds from 0", 0, Integer.MAX_VALUE, false),
        ENTITY("a spawnable entity type", 0, 0, false),
        WHOLE_HOURS("a whole number of hours from 1", 1, Integer.MAX_VALUE, false),
        PAGE("a whole number from 1 to 100", 1, 100, false),
        SECONDS_FROM_ONE("a number of seconds from 1", 1, Integer.MAX_VALUE, false),
        MODE("replace or add", 0, 0, false) {
            @Override
            public boolean accepts(final Object raw) {
                final String text = String.valueOf(raw).trim();
                return "replace".equalsIgnoreCase(text) || "add".equalsIgnoreCase(text);
            }
        },
        TEXT("a value from the list the config documents", 0, 0, false),
        CHARACTER("a single character", 0, 0, false) {
            @Override
            public boolean accepts(final Object raw) {
                return raw != null && String.valueOf(raw).length() == 1;
            }
        },
        PORT("a TCP port from 1 to 65535", 1, 65535, false),
        HOST("a host name or address this machine can bind", 0, 0, false),
        CAPACITY("a series length from 1 to 1024", 1, 1024, false);

        private final String description;
        private final double min;
        private final double max;
        private final boolean fraction;

        Kind(final String description, final double min, final double max, final boolean fraction) {
            this.description = description;
            this.min = min;
            this.max = max;
            this.fraction = fraction;
        }

        /** How a refusal names the value this kind accepts. */
        public String description() {
            return this.description;
        }

        /**
         * Whether a value is one this kind accepts.
         *
         * @param raw the value written
         * @return true when the value reads as this kind
         */
        public boolean accepts(final Object raw) {
            final String text = String.valueOf(raw).trim();
            if (this == FLAG) {
                return "true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text);
            }
            if (this == ENTITY) {
                return Npcs.isValidType(String.valueOf(raw));
            }
            if (this == TIMEOUT) {
                try {
                    final long seconds = Long.parseLong(text);
                    return seconds == -1L || seconds >= 1L;
                } catch (final NumberFormatException notANumber) {
                    return false;
                }
            }
            if (this == TEXT) {
                return raw != null && !String.valueOf(raw).trim().isEmpty();
            }
            if (this == HOST) {
                return isBindableHost(text);
            }
            final BigDecimal number;
            try {
                number = new BigDecimal(text);
            } catch (final NumberFormatException notANumber) {
                return false;
            }
            if (number.compareTo(BigDecimal.valueOf(this.min)) < 0
                    || number.compareTo(BigDecimal.valueOf(this.max)) > 0) {
                return false;
            }
            if (!this.fraction) {
                try {
                    if (number.stripTrailingZeros().scale() > 0) {
                        return false;
                    }
                } catch (final ArithmeticException overflow) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Full paths inside files that have no module-named section, keyed by the file id. */
    private static final Map<String, Map<String, Kind>> FILE_KINDS = buildFileKinds();

    /** The status API settings the screen offers, read from {@code config.yml}; the bearer token stays file-only. */
    private static final Set<String> STATUSAPI_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "statusapi.host", "statusapi.port", "statusapi.sample-seconds", "statusapi.sparkline-capacity")));

    /** The geoip.yml settings the screen offers; the licence key and download URLs stay file-only. */
    private static final Set<String> GEOIP_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "database.show-cities", "database.download-if-missing", "database.update.enable",
            "database.update.by-every-x-days", "show-on-login", "show-on-whois", "enable-locale")));

    /** The teleport module's keys: the safety, delay and cooldown settings of the top-level config. */
    private static final Set<String> TELEPORT_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "teleport-safety", "force-disable-teleport-safety", "force-safe-teleport-location",
            "consider-world-height-for-teleport-safety", "is-water-safe", "teleport-passenger-dismount",
            "force-passenger-teleportation", "teleport-cooldown", "teleport-delay", "teleport-invulnerability",
            "teleport-to-center")));

    /** The channels module reads its channels from {@code config.yml}. */
    private static final String CHANNEL_PREFIX = "chat.channels.";

    /** The leaf names of an event definition the screen offers, so the reward tables stay out of it. */
    private static final Set<String> EVENT_FIELDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "radius", "fall-seconds", "despawn-seconds", "weight", "permission", "enabled")));

    /** The economy module's keys: the money format, the starting balance and what baltop shows. */
    private static final Set<String> ECONOMY_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "currency-symbol", "currency-symbol-suffix", "starting-balance", "show-zero-baltop",
            "baltop-entry-limit")));

    /** The homes module's switches; its home limits are the {@code sethome-multiple.<rank>} leaves. */
    private static final Set<String> HOMES_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "world-home-permissions", "compass-towards-home-perm", "spawn-if-no-home", "confirm-home-overwrite")));

    /** The spawn module's join and respawn keys. */
    private static final Set<String> SPAWN_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "spawn-on-join", "respawn-at-home", "respawn-at-home-bed", "respawn-at-anchor",
            "random-spawn-location", "random-respawn-location", "respawn-listener-priority",
            "spawn-join-listener-priority")));

    /** The kits module's keys. */
    private static final Set<String> KITS_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "kit-auto-equip", "skip-used-one-time-kits-from-kit-list", "pastebin-createkit",
            "use-nbt-serialization-in-createkit")));

    /** The signs module's keys; the two sign lists are listed but stay read-only on the screen. */
    private static final Set<String> SIGNS_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "sign-use-per-second", "allow-old-id-signs", "enabledSigns", "unprotected-sign-names")));

    /** The mobs module's keys. */
    private static final Set<String> MOBS_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "spawnmob-limit")));

    /** The utilities module's keys. */
    private static final Set<String> UTILITIES_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "heal-cooldown", "remove-effects-on-heal", "near-radius", "send-fly-enable-on-join",
            "world-time-permissions", "max-walk-speed", "max-fly-speed")));

    /** The fun module's keys. */
    private static final Set<String> FUN_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "warn-on-smite", "max-projectile-speed", "tree-command-range-limit", "milk-bucket-easter-egg")));

    /** The help module's keys. */
    private static final Set<String> HELP_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "non-ess-in-help", "hide-permissionless-help")));

    /** The antibuild module's switches in the protect section. */
    private static final Set<String> ANTIBUILD_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "protect.disable.build", "protect.disable.use", "protect.disable.warn-on-build-disallow")));

    /** The warnings module's settings in config.yml. */
    private static final Set<String> WARNINGS_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "warnings.notify-staff")));

    /** The moderation module's settings in config.yml. */
    private static final Set<String> MODERATION_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "max-mute-time", "max-tempban-time", "mute-commands", "socialspy-commands",
            "socialspy-listen-muted-players", "socialspy-messages", "socialspy-uses-displaynames")));

    /** The chat module's settings in config.yml. */
    private static final Set<String> CHAT_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "chat.radius", "chat.shout", "chat.question", "chat.shout-default", "chat.persist-shout",
            "chat.question-enabled", "chat.paper-chat-events", "last-message-reply-recipient",
            "last-message-reply-recipient-timeout", "last-message-reply-vanished")));

    /** The afk module's settings in config.yml. */
    private static final Set<String> AFK_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "auto-afk", "auto-afk-timeout", "freeze-afk-players", "disable-item-pickup-while-afk",
            "cancel-afk-on-interact", "cancel-afk-on-move", "cancel-afk-on-chat", "cancel-afk-on-fish",
            "sleep-ignores-afk-players", "afk-list-name", "broadcast-afk-message", "afk-timeout-commands")));

    private static final Map<String, List<String>> KEYS = buildKeys();
    private static final Map<String, Kind> KINDS = buildKinds();
    private static final Map<String, Map<String, String>> READ_ONLY = buildReadOnly();
    private static final Set<String> MODULES = buildModules();

    private ModuleSettingChecks() {
    }

    private static Map<String, List<String>> buildKeys() {
        final Map<String, List<String>> keys = new LinkedHashMap<>();
        keys.put("auction-house", Collections.unmodifiableList(Arrays.asList(
                "max-lots-per-player", "listing-fee-percent", "sale-tax-percent",
                "default-duration-hours", "expire-check-seconds")));
        keys.put("chest-shops", Collections.unmodifiableList(Arrays.asList(
                "tax-percent", "min-price", "max-price")));
        keys.put("market", Collections.unmodifiableList(Arrays.asList(
                "max-lots-per-player", "listing-fee-percent", "tax-percent",
                "default-duration-hours", "expire-check-seconds", "buy-cooldown-seconds")));
        keys.put("trade", Collections.unmodifiableList(Arrays.asList("request-timeout-seconds")));
        keys.put("mobstack", Collections.unmodifiableList(Arrays.asList(
                "max-stack", "radius", "name-format", "spawner-interval",
                "spawner.spawn-count", "spawner.radius", "spawner.max-mobs", "spawner.contained",
                "spawner.stack-cap", "spawner.stack-speed-percent", "spawner.stack-min-interval",
                "spawner.stack-hologram", "spawner.stack-hologram-format", "spawner.stack-name-format",
                "spawner.stack-lore-format", "spawner.owner-lore-format",
                "spawner.upgrades.enabled", "spawner.upgrades.tier-lore-format",
                "spawner.drops.mode", "spawner.drops.keep-on-ground",
                "spawner.limits.enabled", "spawner.limits.default",
                "spawner.obtaining.recipe.enabled", "spawner.obtaining.recipe.type",
                "spawner.obtaining.shop.price")));
        keys.put("rewards", Collections.unmodifiableList(Arrays.asList(
                "daily.money-per-day", "daily.max-streak-days", "daily.cooldown-hours", "daily.grace-hours",
                "vote.money", "vote.leaderboard-size")));
        keys.put("reports", Collections.unmodifiableList(Arrays.asList(
                "cooldown-seconds", "max-reason-length")));
        keys.put("banks", Collections.unmodifiableList(Arrays.asList(
                "interest-enabled", "interest-interval-minutes")));
        keys.put("stats", Collections.unmodifiableList(Arrays.asList(
                "track.kills", "track.deaths", "track.playtime", "track.blocks-mined",
                "leaderboard-size", "playtime-flush-seconds")));
        keys.put("holograms", Collections.unmodifiableList(Arrays.asList(
                "line-spacing", "max-lines", "refresh-seconds")));
        keys.put("npcs", Collections.unmodifiableList(Arrays.asList("default-type", "click-cooldown-ms")));
        keys.put("quests", Collections.unmodifiableList(Arrays.asList("announce-achievements")));
        keys.put("blocklog", Collections.unmodifiableList(Arrays.asList(
                "max-entries", "retention-hours", "lookup-limit", "confirm-seconds")));
        keys.put("punishments", Collections.unmodifiableList(Arrays.asList(
                "history-limit", "confirm-apply")));
        keys.put("mail", Collections.unmodifiableList(Arrays.asList(
                "attachments.enabled", "attachments.item-enabled", "attachments.money-enabled",
                "attachments.max-money")));
        keys.put("tickets", Collections.unmodifiableList(Arrays.asList(
                "cooldown-seconds", "max-message-length")));
        keys.put("jails", Collections.unmodifiableList(Arrays.asList(
                "online-time", "teleport-when-freed")));
        return Collections.unmodifiableMap(keys);
    }

    private static Map<String, Map<String, Kind>> buildFileKinds() {
        final Map<String, Map<String, Kind>> files = new LinkedHashMap<>();
        final Map<String, Kind> config = new LinkedHashMap<>();
        config.put("statusapi.host", Kind.HOST);
        config.put("statusapi.port", Kind.PORT);
        config.put("statusapi.sample-seconds", Kind.COUNT);
        config.put("statusapi.sparkline-capacity", Kind.CAPACITY);
        config.put("chat.shout", Kind.CHARACTER);
        config.put("chat.question", Kind.CHARACTER);
        files.put("config.yml", Collections.unmodifiableMap(config));
        final Map<String, Kind> geoip = new LinkedHashMap<>();
        geoip.put("database.show-cities", Kind.FLAG);
        geoip.put("database.download-if-missing", Kind.FLAG);
        geoip.put("database.update.enable", Kind.FLAG);
        geoip.put("database.update.by-every-x-days", Kind.COUNT);
        geoip.put("show-on-login", Kind.FLAG);
        geoip.put("show-on-whois", Kind.FLAG);
        geoip.put("enable-locale", Kind.FLAG);
        files.put("geoip.yml", Collections.unmodifiableMap(geoip));
        return Collections.unmodifiableMap(files);
    }

    private static Set<String> buildModules() {
        final Set<String> modules = new LinkedHashSet<>(KEYS.keySet());
        modules.addAll(Arrays.asList(
                "crates", "enchants", "items", "death", "cmdstats", "channels", "timedranks", "economy",
                "events", "perworld", "pvp", "claims", "hud", "worth", "bounties", "taxing", "homes",
                "warps", "spawn", "kits", "warnings", "moderation", "chat", "afk", "anticheat", "signs",
                "mobs", "utilities", "fun", "help", "selectors", "protect", "antibuild", "teleport",
                "random-teleport", "backup", "worlds", "statusapi", "geoip", "gui", "bossbar"));
        return Collections.unmodifiableSet(modules);
    }

    private static Map<String, Kind> buildKinds() {
        final Map<String, Kind> kinds = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> module : KEYS.entrySet()) {
            for (final String key : module.getValue()) {
                kinds.put(path(module.getKey(), key), kindOf(module.getKey(), key));
            }
        }
        kinds.put("trade.request-timeout-seconds", Kind.COOLDOWN);
        kinds.put("mobstack.max-stack", Kind.COUNT);
        kinds.put("mobstack.radius", Kind.DISTANCE);
        kinds.put("mobstack.spawner-interval", Kind.TICKS);
        kinds.put("max-mute-time", Kind.TIMEOUT);
        kinds.put("max-tempban-time", Kind.TIMEOUT);
        kinds.put("auto-afk", Kind.TIMEOUT);
        kinds.put("auto-afk-timeout", Kind.TIMEOUT);
        kinds.put("chat.radius", Kind.COUNT_FROM_ZERO);
        kinds.put("chat.shout", Kind.CHARACTER);
        kinds.put("chat.question", Kind.CHARACTER);
        kinds.put("last-message-reply-recipient-timeout", Kind.SECONDS);
        kinds.put("warnings.notify-staff", Kind.FLAG);
        kinds.put("socialspy-listen-muted-players", Kind.FLAG);
        kinds.put("socialspy-messages", Kind.FLAG);
        kinds.put("socialspy-uses-displaynames", Kind.FLAG);
        kinds.put("chat.shout-default", Kind.FLAG);
        kinds.put("chat.persist-shout", Kind.FLAG);
        kinds.put("chat.question-enabled", Kind.FLAG);
        kinds.put("chat.paper-chat-events", Kind.FLAG);
        kinds.put("last-message-reply-recipient", Kind.FLAG);
        kinds.put("last-message-reply-vanished", Kind.FLAG);
        kinds.put("freeze-afk-players", Kind.FLAG);
        kinds.put("disable-item-pickup-while-afk", Kind.FLAG);
        kinds.put("cancel-afk-on-interact", Kind.FLAG);
        kinds.put("cancel-afk-on-move", Kind.FLAG);
        kinds.put("cancel-afk-on-chat", Kind.FLAG);
        kinds.put("cancel-afk-on-fish", Kind.FLAG);
        kinds.put("sleep-ignores-afk-players", Kind.FLAG);
        kinds.put("broadcast-afk-message", Kind.FLAG);
        return Collections.unmodifiableMap(kinds);
    }

    private static Map<String, Map<String, String>> buildReadOnly() {
        final Map<String, Map<String, String>> readOnly = new LinkedHashMap<>();
        final Map<String, String> mobstack = new LinkedHashMap<>();
        mobstack.put("mobstack.spawner.upgrades.tiers.*",
                "numbered upgrade tiers are a table edited in config.yml");
        mobstack.put("mobstack.spawner.drops.*",
                "per-mob loot table lists are edited in config.yml");
        mobstack.put("mobstack.spawner.economy.money-per-kill.*",
                "per-mob payouts are a map edited in config.yml");
        mobstack.put("mobstack.spawner.economy.xp.*",
                "per-mob experience is a map edited in config.yml");
        mobstack.put("mobstack.spawner.worlds.*",
                "per-world switches keyed by world name are edited in config.yml");
        mobstack.put("mobstack.spawner.regions.*",
                "spawner boxes are a per-region table edited in config.yml");
        mobstack.put("mobstack.spawner.obtaining.recipe.pattern",
                "the recipe pattern is a list edited in config.yml");
        mobstack.put("mobstack.spawner.obtaining.recipe.items.*",
                "the recipe ingredient map is edited in config.yml");
        mobstack.put("mobstack.spawner.obtaining.shop.per-type.*",
                "per-mob shop prices are a map edited in config.yml");
        readOnly.put("mobstack", Collections.unmodifiableMap(mobstack));
        final Map<String, String> rewards = new LinkedHashMap<>();
        rewards.put("rewards.multipliers.*",
                "per-group reward multipliers are a map edited in config.yml");
        readOnly.put("rewards", Collections.unmodifiableMap(rewards));
        final Map<String, String> chat = new LinkedHashMap<>();
        chat.put("chat.format.*", "the chat format is edited in config.yml");
        chat.put("chat.group-formats.*", "per-group chat formats are a map edited in config.yml");
        chat.put("chat.world-aliases.*", "per-world chat aliases are a map edited in config.yml");
        readOnly.put("chat", Collections.unmodifiableMap(chat));
        final Map<String, String> protect = new LinkedHashMap<>();
        protect.put("protect.alert.*", "block alert lists are edited in config.yml");
        protect.put("protect.blacklist.*", "block blacklist lists are edited in config.yml");
        readOnly.put("protect", Collections.unmodifiableMap(protect));
        final Map<String, String> statusapi = new LinkedHashMap<>();
        statusapi.put("statusapi.token",
                "the bearer token stays file-only and is edited in config.yml");
        readOnly.put("statusapi", Collections.unmodifiableMap(statusapi));
        return Collections.unmodifiableMap(readOnly);
    }

    private static Kind kindOf(final String moduleId, final String key) {
        if ("rewards".equals(moduleId)) {
            if (key.endsWith("-hours")) {
                return Kind.HOURS_FROM_ZERO;
            }
            if (key.endsWith("-days") || key.endsWith("-size")) {
                return Kind.COUNT;
            }
            return Kind.AMOUNT;
        }
        if ("reports".equals(moduleId)) {
            return key.endsWith("-length") ? Kind.COUNT : Kind.SECONDS;
        }
        if ("banks".equals(moduleId)) {
            return "interest-enabled".equals(key) ? Kind.FLAG : Kind.MINUTES;
        }
        if ("stats".equals(moduleId)) {
            if (key.startsWith("track.")) {
                return Kind.FLAG;
            }
            return key.endsWith("-size") ? Kind.COUNT : Kind.SECONDS;
        }
        if ("holograms".equals(moduleId)) {
            if ("line-spacing".equals(key)) {
                return Kind.SPACING;
            }
            return "max-lines".equals(key) ? Kind.COUNT : Kind.REFRESH;
        }
        if ("npcs".equals(moduleId)) {
            return "default-type".equals(key) ? Kind.ENTITY : Kind.MILLIS;
        }
        if ("quests".equals(moduleId)) {
            return Kind.FLAG;
        }
        if ("blocklog".equals(moduleId)) {
            if ("max-entries".equals(key)) {
                return Kind.COUNT;
            }
            if ("retention-hours".equals(key)) {
                return Kind.WHOLE_HOURS;
            }
            return "lookup-limit".equals(key) ? Kind.PAGE : Kind.SECONDS_FROM_ONE;
        }
        if ("punishments".equals(moduleId)) {
            return "confirm-apply".equals(key) ? Kind.FLAG : Kind.COUNT_FROM_ZERO;
        }
        if ("mail".equals(moduleId)) {
            return "attachments.max-money".equals(key) ? Kind.PRICE : Kind.FLAG;
        }
        if ("tickets".equals(moduleId)) {
            return "max-message-length".equals(key) ? Kind.COUNT : Kind.SECONDS;
        }
        if ("jails".equals(moduleId)) {
            return "online-time".equals(key) ? Kind.FLAG : Kind.TEXT;
        }
        if ("mobstack".equals(moduleId)) {
            if (key.endsWith("-format")) {
                return Kind.TEXT;
            }
            if ("spawner.spawn-count".equals(key)) {
                return Kind.COUNT;
            }
            if ("spawner.radius".equals(key)) {
                return Kind.DISTANCE;
            }
            if ("spawner.max-mobs".equals(key)) {
                return Kind.COUNT_FROM_ZERO;
            }
            if ("spawner.contained".equals(key)) {
                return Kind.FLAG;
            }
            if ("spawner.stack-cap".equals(key)) {
                return Kind.COUNT;
            }
            if ("spawner.stack-speed-percent".equals(key)) {
                return Kind.WHOLE_PERCENT;
            }
            if ("spawner.stack-min-interval".equals(key)) {
                return Kind.TICKS;
            }
            if ("spawner.stack-hologram".equals(key)) {
                return Kind.FLAG;
            }
            if ("spawner.drops.mode".equals(key)) {
                return Kind.MODE;
            }
            if ("spawner.limits.default".equals(key)) {
                return Kind.COUNT_FROM_ZERO;
            }
            if ("spawner.obtaining.recipe.type".equals(key)) {
                return Kind.ENTITY;
            }
            if ("spawner.obtaining.shop.price".equals(key)) {
                return Kind.PRICE;
            }
            return Kind.FLAG;
        }
        if (key.endsWith("-percent")) {
            return Kind.PERCENT;
        }
        if (key.startsWith("max-lots")) {
            return Kind.LOTS;
        }
        if (key.endsWith("-hours")) {
            return Kind.HOURS;
        }
        if (key.endsWith("-price")) {
            return Kind.PRICE;
        }
        return Kind.SECONDS;
    }

    /**
     * Whether a module has a settings screen.
     *
     * @param moduleId the module id under {@code modules:}
     * @return true when the modules screen offers it a right-click settings page
     */
    public static boolean has(final String moduleId) {
        return moduleId != null && KEYS.containsKey(moduleId);
    }

    /**
     * The ids of every module that has a settings screen.
     *
     * @return the module ids, unmodifiable
     */
    public static Set<String> modules() {
        return MODULES;
    }

    /**
     * The keys a module's settings screen offers, in screen order.
     *
     * @param moduleId the module id under {@code modules:}
     * @return the keys, empty for a module without a screen
     */
    public static List<String> keys(final String moduleId) {
        final List<String> keys = moduleId == null ? null : KEYS.get(moduleId);
        return keys == null ? Collections.<String>emptyList() : keys;
    }

    /**
     * Whether one full config path is a key this module's screen offers.
     *
     * @param moduleId the module id under {@code modules:}
     * @param path the full config path
     * @return true when the path is one of the module's listed keys
     */
    public static boolean lists(final String moduleId, final String path) {
        if (moduleId == null || path == null) {
            return false;
        }
        if (!KEYS.containsKey(moduleId)) {
            return sectionLists(moduleId, path);
        }
        for (final String key : keys(moduleId)) {
            if (path(moduleId, key).equals(path)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sectionLists(final String moduleId, final String key) {
        if ("statusapi".equals(moduleId)) {
            return STATUSAPI_KEYS.contains(key);
        }
        if ("geoip".equals(moduleId)) {
            return GEOIP_KEYS.contains(key);
        }
        if ("gui".equals(moduleId)) {
            return true;
        }
        if ("bossbar".equals(moduleId)) {
            return key.startsWith("bars.");
        }
        if ("crates".equals(moduleId)) {
            return key.startsWith("crates.");
        }
        if ("enchants".equals(moduleId)) {
            return key.startsWith("enchants.");
        }
        if ("items".equals(moduleId)) {
            return key.startsWith("item-factory.");
        }
        if ("death".equals(moduleId)) {
            return key.startsWith("death.");
        }
        if ("cmdstats".equals(moduleId)) {
            return key.startsWith("cmdstats.");
        }
        if ("channels".equals(moduleId)) {
            return key.startsWith(CHANNEL_PREFIX);
        }
        if ("timedranks".equals(moduleId)) {
            return key.startsWith("timedranks.");
        }
        if ("economy".equals(moduleId)) {
            return ECONOMY_KEYS.contains(key);
        }
        if ("events".equals(moduleId)) {
            if (key.startsWith("settings.")) {
                return true;
            }
            if (!key.startsWith("events.")) {
                return false;
            }
            return EVENT_FIELDS.contains(key.substring(key.lastIndexOf('.') + 1).toLowerCase(Locale.ENGLISH));
        }
        if ("perworld".equals(moduleId)) {
            return "spawn-on-join".equals(key) || "spawn-on-respawn".equals(key);
        }
        if ("pvp".equals(moduleId)) {
            return "default".equals(key) || key.startsWith("worlds.");
        }
        if ("claims".equals(moduleId)) {
            return "claims.max-area".equals(key) || "claims.price-per-block".equals(key);
        }
        if ("hud".equals(moduleId)) {
            return "update-ticks".equals(key) || "scoreboard-enabled".equals(key)
                    || "bossbar.enabled".equals(key) || "tablist.enabled".equals(key);
        }
        if ("worth".equals(moduleId)) {
            return key.startsWith("worth.");
        }
        if ("bounties".equals(moduleId)) {
            return key.startsWith("bounties.");
        }
        if ("taxing".equals(moduleId)) {
            return key.startsWith("taxing.");
        }
        if ("homes".equals(moduleId)) {
            return HOMES_KEYS.contains(key) || key.startsWith("sethome-multiple.");
        }
        if ("warps".equals(moduleId)) {
            return "per-warp-permission".equals(key) || key.startsWith("warps.categories.");
        }
        if ("spawn".equals(moduleId)) {
            return SPAWN_KEYS.contains(key);
        }
        if ("kits".equals(moduleId)) {
            return KITS_KEYS.contains(key);
        }
        if ("warnings".equals(moduleId)) {
            return WARNINGS_KEYS.contains(key);
        }
        if ("moderation".equals(moduleId)) {
            return MODERATION_KEYS.contains(key);
        }
        if ("chat".equals(moduleId)) {
            return CHAT_KEYS.contains(key);
        }
        if ("afk".equals(moduleId)) {
            return AFK_KEYS.contains(key);
        }
        if ("anticheat".equals(moduleId)) {
            return key.startsWith("anticheat.");
        }
        if ("signs".equals(moduleId)) {
            return SIGNS_KEYS.contains(key);
        }
        if ("mobs".equals(moduleId)) {
            return MOBS_KEYS.contains(key);
        }
        if ("utilities".equals(moduleId)) {
            return UTILITIES_KEYS.contains(key);
        }
        if ("fun".equals(moduleId)) {
            return FUN_KEYS.contains(key);
        }
        if ("help".equals(moduleId)) {
            return HELP_KEYS.contains(key);
        }
        if ("selectors".equals(moduleId)) {
            return key.startsWith("selectors.");
        }
        if ("protect".equals(moduleId)) {
            if (ANTIBUILD_KEYS.contains(key)) {
                return false;
            }
            return "protect.creeper.max-height".equals(key) || "protect.enderdragon-fakeexplosions".equals(key)
                    || key.startsWith("protect.prevent.") || key.startsWith("protect.disable.");
        }
        if ("antibuild".equals(moduleId)) {
            return ANTIBUILD_KEYS.contains(key);
        }
        if ("teleport".equals(moduleId)) {
            return TELEPORT_KEYS.contains(key);
        }
        if ("random-teleport".equals(moduleId)) {
            return "default-location".equals(key) || "excluded-biomes".equals(key);
        }
        if ("backup".equals(moduleId)) {
            return key.startsWith("backup.");
        }
        if ("worlds".equals(moduleId)) {
            return "default-world".equals(key) || key.startsWith("worlds.");
        }
        return false;
    }

    /**
     * The keys a module's config carries that its screen cannot edit, keyed by config path with an optional
     * trailing {@code .*} wildcard, and the reason each one stays read-only.
     *
     * @param moduleId the module id under {@code modules:}
     * @return the documented reasons, empty for a module with none
     */
    public static Map<String, String> readOnly(final String moduleId) {
        final Map<String, String> reasons = moduleId == null ? null : READ_ONLY.get(moduleId);
        return reasons == null ? Collections.<String, String>emptyMap() : reasons;
    }

    /**
     * Why one key a module reads stays read-only on its settings screen.
     *
     * @param moduleId the module id under {@code modules:}
     * @param key the key under the module's own section, or its full config path
     * @return the documented reason, or null when the screen edits the key or no reason exists
     */
    public static String readOnlyReason(final String moduleId, final String key) {
        if (moduleId == null || key == null) {
            return null;
        }
        final String full = key.startsWith(moduleId + ".") ? key : path(moduleId, key);
        for (final String listed : keys(moduleId)) {
            if (path(moduleId, listed).equals(full)) {
                return null;
            }
        }
        for (final Map.Entry<String, String> entry : readOnly(moduleId).entrySet()) {
            final String pattern = entry.getKey();
            if (pattern.endsWith(".*")) {
                final String prefix = pattern.substring(0, pattern.length() - 2);
                if (full.equals(prefix) || full.startsWith(prefix + ".")) {
                    return entry.getValue();
                }
            } else if (full.equals(pattern)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * The gui.yml message key for a value one setting key refuses, or null when it accepts the value.
     *
     * @param moduleId the module id under {@code modules:}
     * @param key the key under the module's own section
     * @param text the answer as typed
     * @return the gui.yml message key of the refusal, or null when the value is accepted
     */
    public static String refusalKey(final String moduleId, final String key, final String text) {
        final Kind kind = KINDS.get(path(moduleId, key));
        if (kind == null || kind.accepts(text == null ? "" : text.trim())) {
            return null;
        }
        return messageKeyFor(kind);
    }

    /** The gui.yml refusal line one kind's failed value shows. */
    private static String messageKeyFor(final Kind kind) {
        switch (kind) {
            case FLAG:
                return "module-bad-flag";
            case COUNT:
            case LOTS:
                return "module-bad-count";
            case COUNT_FROM_ZERO:
                return "module-bad-count-zero";
            case PORT:
                return "module-bad-port";
            case HOST:
                return "module-bad-host";
            case CAPACITY:
                return "module-bad-capacity";
            case AMOUNT:
                return "module-bad-amount";
            case PRICE:
                return "module-bad-price";
            case HOURS:
                return "module-bad-hours-one";
            case HOURS_FROM_ZERO:
                return "module-bad-hours";
            case PERCENT:
                return "module-bad-percent";
            case WHOLE_PERCENT:
                return "module-bad-whole-percent";
            case SECONDS:
                return "module-bad-seconds";
            case SECONDS_FROM_ONE:
                return "module-bad-seconds-one";
            case TIMEOUT:
                return "module-bad-timeout";
            case DISTANCE:
                return "module-bad-distance";
            case TICKS:
                return "module-bad-ticks";
            case COOLDOWN:
                return "module-bad-cooldown";
            case MINUTES:
                return "module-bad-minutes";
            case SPACING:
                return "module-bad-spacing";
            case REFRESH:
                return "module-bad-refresh";
            case MILLIS:
                return "module-bad-millis";
            case WHOLE_HOURS:
                return "module-bad-whole-hours";
            case PAGE:
                return "module-bad-page";
            case MODE:
                return "module-bad-mode";
            case TEXT:
                return "module-bad-text";
            case ENTITY:
                return "module-bad-entity";
            default:
                return "module-bad-number";
        }
    }

    /**
     * The gui.yml message key for a value one file-keyed setting refuses, or null when it accepts the value.
     *
     * @param fileId the reload file id the setting lives in
     * @param path the path inside that file
     * @param text the answer as typed
     * @return the gui.yml message key of the refusal, or null when the value is accepted
     */
    public static String fileRefusalKey(final String fileId, final String path, final String text) {
        final Map<String, Kind> kinds = FILE_KINDS.get(fileId);
        final Kind kind = kinds == null ? null : kinds.get(path);
        if (kind == null || kind.accepts(text == null ? "" : text.trim())) {
            return null;
        }
        return messageKeyFor(kind);
    }

    /**
     * The full config path of one key on a module's screen.
     *
     * @param moduleId the module id under {@code modules:}
     * @param key the key under the module's own section
     * @return the path the config editor writes
     */
    public static String path(final String moduleId, final String key) {
        if ("jails".equals(moduleId)) {
            return "online-time".equals(key) ? "jail-" + key : key;
        }
        return moduleId + "." + key;
    }

    /**
     * Whether a value is one the module setting at this path accepts.
     *
     * @param path the full config path, {@code <module>.<key>}
     * @param value the value being written
     * @return true when the path is one this class checks and takes the value
     */
    public static boolean accepts(final String path, final Object value) {
        final Kind kind = KINDS.get(path);
        return kind != null && kind.accepts(value);
    }

    /**
     * The values a candidate config holds that a module settings key cannot take.
     *
     * @param candidate the config read from the draft
     * @param file the file the draft will be written to
     * @return one problem per key whose value is not what the key accepts
     */
    public static List<ConfigProblem> problemsIn(final CommentedConfigurationNode candidate, final File file) {
        return problemsIn(candidate, null, file);
    }

    /**
     * The values a candidate config holds that a module settings key cannot take, leaving untouched values alone so
     * a hand-edited value the runtime accepts never blocks an unrelated save.
     *
     * @param candidate the config read from the draft
     * @param current the config the plugin is serving now, or null to check every value
     * @param file the file the draft will be written to
     * @return one problem per changed key whose value is not what the key accepts
     */
    public static List<ConfigProblem> problemsIn(final CommentedConfigurationNode candidate,
                                                 final CommentedConfigurationNode current, final File file) {
        final List<ConfigProblem> problems = new ArrayList<>();
        for (final Map.Entry<String, Kind> entry : KINDS.entrySet()) {
            final String[] parts = entry.getKey().split("\\.");
            final CommentedConfigurationNode node = candidate.node(parts);
            if (node.virtual() || node.raw() == null) {
                continue;
            }
            if (current != null && unchanged(current.node(parts), node)) {
                continue;
            }
            if (!entry.getValue().accepts(node.raw())) {
                problems.add(ConfigProblem.of(file, entry.getKey(), entry.getValue().description(),
                        ConfigNodes.describe(node)));
            }
        }
        final Map<String, Kind> fileKinds = FILE_KINDS.get(file.getName());
        if (fileKinds != null) {
            for (final Map.Entry<String, Kind> entry : fileKinds.entrySet()) {
                final String[] parts = entry.getKey().split("\\.");
                final CommentedConfigurationNode node = candidate.node(parts);
                if (node.virtual() || node.raw() == null || entry.getValue().accepts(node.raw())) {
                    continue;
                }
                // A value the file already holds and the runtime clamps is not this save's to fix: a hand-edited one
                // must not block every later save of an unrelated key.
                if (current != null && unchanged(current.node(parts), node)) {
                    continue;
                }
                problems.add(ConfigProblem.of(file, entry.getKey(), entry.getValue().description(),
                        ConfigNodes.describe(node)));
            }
        }
        return problems;
    }

    /** Whether a value is an address or host name this machine can be asked to bind. */
    private static boolean isBindableHost(final String text) {
        if (text.isEmpty() || text.length() > 253) {
            return false;
        }
        if (text.indexOf(':') >= 0) {
            if (!text.matches("[0-9A-Fa-f:.]+")) {
                return false;
            }
            try {
                return InetAddress.getByName(text) instanceof Inet6Address;
            } catch (final UnknownHostException notAnAddress) {
                return false;
            }
        }
        if (text.matches("[0-9.]+")) {
            final String[] parts = text.split("\\.", -1);
            if (parts.length != 4) {
                return false;
            }
            for (final String part : parts) {
                if (part.isEmpty() || part.length() > 3 || part.length() > 1 && part.charAt(0) == '0') {
                    return false;
                }
                if (Integer.parseInt(part) > 255) {
                    return false;
                }
            }
            return true;
        }
        // A host name: labels of letters, digits, hyphen and underscore, no label over 63 characters.
        return text.matches("[A-Za-z0-9_]([A-Za-z0-9_-]{0,61}[A-Za-z0-9_])?"
                + "(\\.[A-Za-z0-9_]([A-Za-z0-9_-]{0,61}[A-Za-z0-9_])?)*");
    }

    /** The keys of one file that hold a credential or a download link and never appear in a menu. */
    private static final List<String> GEOIP_SECRETS = Collections.unmodifiableList(Arrays.asList(
            "database.license-key", "database.download-url", "database.download-url-city"));

    /**
     * Whether one path of a file is a credential or link the menus keep out of their lists.
     *
     * @param file the file name
     * @param path the key path inside it
     * @return true when the path must not be shown in a menu
     */
    public static boolean hidden(final String file, final String path) {
        return "geoip.yml".equals(file) && GEOIP_SECRETS.contains(path);
    }

    private static boolean unchanged(final CommentedConfigurationNode before, final CommentedConfigurationNode after) {
        return !before.virtual() && before.raw() != null
                && String.valueOf(before.raw()).equals(String.valueOf(after.raw()));
    }
}
