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
package dev.essence.core.gui;

import dev.essence.core.config.ModuleSettingChecks;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The settings the Modules screen edits per module: which file each module's keys live in and which of that file's
 * keys belong to the module.
 *
 * <p>The keys are read from the live tree the plugin is serving, so the screen lists the running values rather than
 * a second copy of the file, and a key the operator has not written yet is simply absent.</p>
 */
final class ModuleSettings {

    private static final Map<String, String> FILES = files();

    /** The status API settings the screen offers, read from {@code config.yml}; the bearer token stays file-only. */
    private static final Set<String> STATUSAPI_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "statusapi.host", "statusapi.port", "statusapi.sample-seconds", "statusapi.sparkline-capacity")));

    /** The geoip.yml settings the screen offers; the licence key and download URLs stay file-only. */
    private static final Set<String> GEOIP_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "database.show-cities", "database.download-if-missing", "database.update.enable",
            "database.update.by-every-x-days", "show-on-login", "show-on-whois", "enable-locale")));

    /** The modules whose settings are judged here before the store sees them. */
    private static final Set<String> CHECKED_MODULES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "rewards", "reports", "banks", "stats", "mobstack")));

    /** The leaf names of an event definition the screen offers, so the reward tables stay out of it. */
    private static final Set<String> EVENT_FIELDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "radius", "fall-seconds", "despawn-seconds", "weight", "permission", "enabled")));

    /** The channels module reads its channels from {@code config.yml}. */
    private static final String CHANNEL_PREFIX = "chat.channels.";

    /** The keys {@link ModuleSettingChecks} validates, with the message each refusal names. */
    private static final Map<String, String> MODULE_REFUSALS = moduleRefusals();

    private static Map<String, String> moduleRefusals() {
        final Map<String, String> refusals = new LinkedHashMap<>();
        refusals.put("holograms.line-spacing", "hologram-bad-spacing");
        refusals.put("holograms.max-lines", "hologram-bad-lines");
        refusals.put("holograms.refresh-seconds", "hologram-bad-refresh");
        refusals.put("npcs.default-type", "npc-bad-default-type");
        refusals.put("npcs.click-cooldown-ms", "npc-bad-cooldown-ms");
        refusals.put("quests.announce-achievements", "quest-bad-toggle");
        refusals.put("blocklog.max-entries", "blocklog-bad-entries");
        refusals.put("blocklog.retention-hours", "blocklog-bad-retention");
        refusals.put("blocklog.lookup-limit", "blocklog-bad-lookup-limit");
        refusals.put("blocklog.confirm-seconds", "blocklog-bad-confirm-seconds");
        return Collections.unmodifiableMap(refusals);
    }

    /** The teleport module's keys: the safety, delay and cooldown settings of the top-level config. */
    private static final Set<String> TELEPORT_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "teleport-safety", "force-disable-teleport-safety", "force-safe-teleport-location",
            "consider-world-height-for-teleport-safety", "is-water-safe", "teleport-passenger-dismount",
            "force-passenger-teleportation", "teleport-cooldown", "teleport-delay", "teleport-invulnerability",
            "teleport-to-center")));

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

    /** Every switch this screen offers, which takes true or false and nothing else. */
    private static final Set<String> TOGGLE_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "world-home-permissions", "compass-towards-home-perm", "spawn-if-no-home", "confirm-home-overwrite",
            "per-warp-permission", "spawn-on-join", "respawn-at-home", "respawn-at-home-bed", "respawn-at-anchor",
            "kit-auto-equip", "skip-used-one-time-kits-from-kit-list", "pastebin-createkit",
            "use-nbt-serialization-in-createkit", "allow-old-id-signs", "remove-effects-on-heal",
            "send-fly-enable-on-join", "world-time-permissions", "warn-on-smite",
            "milk-bucket-easter-egg", "non-ess-in-help", "hide-permissionless-help")));

    /** The values the server reads for the two listener priorities. */
    private static final Set<String> PRIORITIES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "none", "lowest", "low", "normal", "high", "highest")));
    /** The warnings module's settings in config.yml. */
    private static final Set<String> WARNINGS_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "warnings.notify-staff")));

    /** The moderation module's settings in config.yml. */
    private static final Set<String> MODERATION_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "max-mute-time", "max-tempban-time", "mute-commands", "socialspy-commands",
            "socialspy-listen-muted-players", "socialspy-messages", "socialspy-uses-displaynames")));

    /** The chat module's settings in config.yml. */
    private static final Set<String> CHAT_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "chat.radius", "chat.shout-default", "chat.persist-shout", "chat.question-enabled",
            "chat.paper-chat-events", "last-message-reply-recipient", "last-message-reply-recipient-timeout",
            "last-message-reply-vanished")));

    /** The afk module's settings in config.yml. */
    private static final Set<String> AFK_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "auto-afk", "auto-afk-timeout", "freeze-afk-players", "disable-item-pickup-while-afk",
            "cancel-afk-on-interact", "cancel-afk-on-move", "cancel-afk-on-chat", "cancel-afk-on-fish",
            "sleep-ignores-afk-players", "afk-list-name", "broadcast-afk-message", "afk-timeout-commands")));

    /** The settings whose answer has to read as true or false. */
    private static final Set<String> BOOLEAN_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "warnings.notify-staff", "socialspy-listen-muted-players", "socialspy-messages",
            "socialspy-uses-displaynames", "chat.shout-default", "chat.persist-shout", "chat.question-enabled",
            "chat.paper-chat-events", "last-message-reply-recipient", "last-message-reply-vanished",
            "freeze-afk-players", "disable-item-pickup-while-afk", "cancel-afk-on-interact", "cancel-afk-on-move",
            "cancel-afk-on-chat", "cancel-afk-on-fish", "sleep-ignores-afk-players", "broadcast-afk-message")));

    private ModuleSettings() {
    }

    private static Map<String, String> files() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("crates", "config.yml");
        files.put("enchants", "config.yml");
        files.put("items", "config.yml");
        files.put("death", "config.yml");
        files.put("cmdstats", "config.yml");
        files.put("channels", "config.yml");
        files.put("economy", "config.yml");
        files.put("timedranks", "config.yml");
        files.put("events", "events.yml");
        files.put("perworld", "perworld.yml");
        files.put("pvp", "pvp.yml");
        files.put("auction-house", "config.yml");
        files.put("chest-shops", "config.yml");
        files.put("market", "config.yml");
        files.put("claims", "config.yml");
        files.put("hud", "hud.yml");
        files.put("worth", "worth.yml");
        files.put("bounties", "bounties.yml");
        files.put("trade", "config.yml");
        files.put("mobstack", "config.yml");
        files.put("taxing", "config.yml");
        files.put("homes", "config.yml");
        files.put("warps", "config.yml");
        files.put("spawn", "config.yml");
        files.put("kits", "config.yml");
        files.put("rewards", "config.yml");
        files.put("reports", "config.yml");
        files.put("banks", "config.yml");
        files.put("stats", "config.yml");
        files.put("anticheat", "config.yml");
        files.put("holograms", "config.yml");
        files.put("npcs", "config.yml");
        files.put("quests", "config.yml");
        files.put("blocklog", "config.yml");
        files.put("signs", "config.yml");
        files.put("mobs", "config.yml");
        files.put("utilities", "config.yml");
        files.put("fun", "config.yml");
        files.put("help", "config.yml");
        files.put("selectors", "config.yml");
        files.put("protect", "config.yml");
        files.put("antibuild", "config.yml");
        files.put("teleport", "config.yml");
        files.put("random-teleport", "tpr.yml");
        files.put("backup", "config.yml");
        files.put("worlds", "worlds.yml");
        files.put("warnings", "config.yml");
        files.put("moderation", "config.yml");
        files.put("chat", "config.yml");
        files.put("afk", "config.yml");
        files.put("punishments", "config.yml");
        files.put("mail", "config.yml");
        files.put("tickets", "config.yml");
        files.put("jails", "config.yml");
        files.put("statusapi", "config.yml");
        files.put("geoip", "geoip.yml");
        files.put("gui", "gui.yml");
        files.put("bossbar", "bossbars.yml");
        return Collections.unmodifiableMap(files);
    }

    /**
     * The file one module's settings live in.
     *
     * @param moduleId the module id under {@code modules:}
     * @return the reload file id, or null when the module has no settings screen
     */
    static String file(final String moduleId) {
        return moduleId == null ? null : FILES.get(moduleId);
    }

    /**
     * The keys one module's settings screen lists, in the browser's own order.
     *
     * @param browser the live config view
     * @param moduleId the module id under {@code modules:}
     * @return the key paths to the module's settings
     */
    static List<String> keys(final ConfigBrowser browser, final String moduleId) {
        final String file = file(moduleId);
        if (file == null) {
            return Collections.emptyList();
        }
        final List<String> keys = new ArrayList<>();
        for (final String key : browser.keys(file)) {
            final String entry = entryFor(moduleId, key);
            if (entry != null) {
                keys.add(entry);
            }
        }
        return keys;
    }

    private static String entryFor(final String moduleId, final String key) {
        if ("hud".equals(moduleId) && "update-ticks".equals(key)) {
            return "refresh-seconds";
        }
        return belongs(moduleId, key) ? key : null;
    }

    /**
     * The config path behind one listed setting, so a friendly entry can edit a differently named key.
     *
     * @param key the setting entry shown on the screen
     * @return the config path to write
     */
    static String configKey(final String key) {
        if ("refresh-seconds".equals(key)) {
            return "update-ticks";
        }
        return key;
    }

    /**
     * The value one setting shows, converting a stored tick interval into the seconds the HUD screen edits.
     *
     * @param browser the live config view
     * @param moduleId the module id under {@code modules:}
     * @param key the setting entry shown on the screen
     * @return the value as the screen shows it
     */
    static String displayValue(final ConfigBrowser browser, final String moduleId, final String key) {
        final String stored = browser.value(file(moduleId), configKey(key));
        if ("refresh-seconds".equals(key)) {
            try {
                return String.valueOf(Math.max(1, Integer.parseInt(stored) / 20));
            } catch (final NumberFormatException notANumber) {
                return stored;
            }
        }
        return stored;
    }

    /**
     * The value to write for one typed answer after {@link #refusal(String, String, String)} accepted it.
     *
     * @param key the setting entry shown on the screen
     * @param text the answer as typed
     * @return the value to write to the config file
     */
    static String storedValue(final String key, final String text) {
        final String value = text == null ? "" : text.trim();
        if ("refresh-seconds".equals(key)) {
            return String.valueOf(Integer.parseInt(value) * 20);
        }
        if (BOOLEAN_KEYS.contains(key) || "scoreboard-enabled".equals(key) || "bossbar.enabled".equals(key)
                || "tablist.enabled".equals(key)) {
            return value.toLowerCase(Locale.ENGLISH);
        }
        return text;
    }

    /**
     * Why one answer cannot be written to a module's key, or null when the key accepts it.
     *
     * @param key the key path under the module's file
     * @param text the answer as typed
     * @return the gui.yml message key of the refusal, or null when the answer is acceptable
     */
    static String refusal(final String module, final String key, final String text) {
        final String file = file(module);
        if (file != null) {
            final String refused = ModuleSettingChecks.fileRefusalKey(file, key, text);
            if (refused != null) {
                return refused;
            }
        }
        final String value = text == null ? "" : text.trim();
        if ("sign-use-per-second".equals(key)) {
            try {
                final int rate = Integer.parseInt(value);
                return rate >= 1 && rate <= 20 ? null : "signs-bad-rate";
            } catch (final NumberFormatException notANumber) {
                return "signs-bad-rate";
            }
        }
        if ("currency-symbol".equals(key)) {
            return value.length() == 1 && !Character.isDigit(value.charAt(0)) ? null : "economy-bad-symbol";
        }
        if ("starting-balance".equals(key)) {
            try {
                return new BigDecimal(value).compareTo(BigDecimal.ZERO) < 0 ? "economy-bad-balance" : null;
            } catch (final NumberFormatException notANumber) {
                return "economy-bad-balance";
            }
        }
        if ("baltop-entry-limit".equals(key)) {
            try {
                final int limit = Integer.parseInt(value);
                return limit == -1 || limit >= 1 ? null : "economy-bad-baltop-limit";
            } catch (final NumberFormatException notANumber) {
                return "economy-bad-baltop-limit";
            }
        }
        if ("spawnmob-limit".equals(key)) {
            try {
                return Integer.parseInt(value) >= 1 ? null : "mobs-bad-limit";
            } catch (final NumberFormatException notANumber) {
                return "mobs-bad-limit";
            }
        }
        if ("selectors.max-dispatches".equals(key)) {
            try {
                return Integer.parseInt(value) >= 1 ? null : "selectors-bad-dispatches";
            } catch (final NumberFormatException notANumber) {
                return "selectors-bad-dispatches";
            }
        }
        if ("claims.max-area".equals(key)) {
            try {
                return Long.parseLong(value) > 0L ? null : "claim-bad-area";
            } catch (final NumberFormatException notANumber) {
                return "claim-bad-area";
            }
        }
        if ("claims.price-per-block".equals(key)) {
            try {
                return new BigDecimal(value).signum() >= 0 ? null : "claim-bad-price";
            } catch (final NumberFormatException notANumber) {
                return "claim-bad-price";
            }
        }
        if ("refresh-seconds".equals(key)) {
            try {
                final int seconds = Integer.parseInt(value);
                return seconds >= 1 && seconds <= 3600 ? null : "hud-bad-refresh";
            } catch (final NumberFormatException notANumber) {
                return "hud-bad-refresh";
            }
        }
        if ("scoreboard-enabled".equals(key) || "bossbar.enabled".equals(key) || "tablist.enabled".equals(key)) {
            return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) ? null : "hud-bad-toggle";
        }
        if (key.startsWith("worth.")) {
            return numberAtLeast(value, -1.0D) ? null : "worth-bad-price";
        }
        if (key.startsWith("bounties.")) {
            return numberAtLeast(value, 0.0D) ? null : "bounty-bad-amount";
        }
        if ("trade.request-timeout-seconds".equals(key)) {
            return wholeBetween(value, 1, 3600) ? null : "trade-bad-timeout";
        }
        if ("mobstack.max-stack".equals(key)) {
            return wholeBetween(value, 1, Integer.MAX_VALUE) ? null : "mobstack-bad-max-stack";
        }
        if ("mobstack.radius".equals(key)) {
            return numberAtLeast(value, 0.0D) ? null : "mobstack-bad-radius";
        }
        if ("mobstack.spawner-interval".equals(key)) {
            return wholeBetween(value, 1, 72000) ? null : "mobstack-bad-interval";
        }
        if ("max-projectile-speed".equals(key)) {
            try {
                return new BigDecimal(value).compareTo(new BigDecimal("0.1")) >= 0 ? null : "fun-bad-projectile";
            } catch (final NumberFormatException notANumber) {
                return "fun-bad-projectile";
            }
        }
        if ("tree-command-range-limit".equals(key)) {
            try {
                return Integer.parseInt(value) >= 1 ? null : "fun-bad-tree-range";
            } catch (final NumberFormatException notANumber) {
                return "fun-bad-tree-range";
            }
        }
        if (TOGGLE_KEYS.contains(key)) {
            return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) ? null : "setting-bad-toggle";
        }
        if ("protect.creeper.max-height".equals(key)) {
            try {
                return Integer.parseInt(value) >= -1 ? null : "protect-bad-creeper-height";
            } catch (final NumberFormatException notANumber) {
                return "protect-bad-creeper-height";
            }
        }
        if (key.startsWith("protect.prevent.") || key.startsWith("protect.disable.")
                || "protect.enderdragon-fakeexplosions".equals(key)) {
            return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) ? null : "setting-bad-toggle";
        }
        if (key.startsWith("sethome-multiple.")) {
            try {
                return Integer.parseInt(value) >= 1 ? null : "home-bad-limit";
            } catch (final NumberFormatException notANumber) {
                return "home-bad-limit";
            }
        }
        if ("heal-cooldown".equals(key)) {
            try {
                return Integer.parseInt(value) >= 0 ? null : "utilities-bad-cooldown";
            } catch (final NumberFormatException notANumber) {
                return "utilities-bad-cooldown";
            }
        }
        if ("near-radius".equals(key)) {
            try {
                return Integer.parseInt(value) >= 1 ? null : "utilities-bad-radius";
            } catch (final NumberFormatException notANumber) {
                return "utilities-bad-radius";
            }
        }
        if ("max-walk-speed".equals(key) || "max-fly-speed".equals(key)) {
            try {
                final BigDecimal speed = new BigDecimal(value);
                return speed.compareTo(new BigDecimal("0.1")) >= 0 && speed.compareTo(BigDecimal.ONE) <= 0
                        ? null : "utilities-bad-speed";
            } catch (final NumberFormatException notANumber) {
                return "utilities-bad-speed";
            }
        }
        if ("respawn-listener-priority".equals(key) || "spawn-join-listener-priority".equals(key)) {
            return PRIORITIES.contains(value.toLowerCase(Locale.ENGLISH)) ? null : "spawn-bad-priority";
        }
        if ("random-spawn-location".equals(key) || "random-respawn-location".equals(key)) {
            return value.isEmpty() ? "spawn-bad-location" : null;
        }
        final String refusal = MODULE_REFUSALS.get(key);
        if (refusal != null) {
            return ModuleSettingChecks.accepts(key, value) ? null : refusal;
        }
        if ("teleport-cooldown".equals(key) || "teleport-delay".equals(key)
                || "teleport-invulnerability".equals(key)) {
            return inRange(value, 0, 3600) ? null : "teleport-bad-seconds";
        }
        if ("backup.interval".equals(key)) {
            return inRange(value, 1, 10080) ? null : "backup-bad-interval";
        }
        if ("default-location".equals(key)) {
            return value.isEmpty() ? "rtp-bad-location" : null;
        }
        if ("default-world".equals(key)) {
            return value.isEmpty() || value.contains(" ") ? "world-bad-default" : null;
        }
        if (key.endsWith(".settings.view-distance")) {
            return inRange(value, 2, 32) ? null : "world-bad-view-distance";
        }
        if (key.endsWith(".settings.difficulty")) {
            return "PEACEFUL".equalsIgnoreCase(value) || "EASY".equalsIgnoreCase(value)
                    || "NORMAL".equalsIgnoreCase(value) || "HARD".equalsIgnoreCase(value)
                    ? null : "world-bad-difficulty";
        }
        if (key.endsWith(".settings.gamemode")) {
            return "SURVIVAL".equalsIgnoreCase(value) || "CREATIVE".equalsIgnoreCase(value)
                    || "ADVENTURE".equalsIgnoreCase(value) || "SPECTATOR".equalsIgnoreCase(value)
                    ? null : "world-bad-gamemode";
        }
        if (key.endsWith(".seed")) {
            try {
                Long.parseLong(value);
                return null;
            } catch (final NumberFormatException notANumber) {
                return "world-bad-number";
            }
        }
        if (key.contains(".settings.spawn.")) {
            try {
                Double.parseDouble(value);
                return null;
            } catch (final NumberFormatException notANumber) {
                return "world-bad-number";
            }
        }
        if (isToggle(key)) {
            return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) ? null : "setting-bad-toggle";
        }
        if (BOOLEAN_KEYS.contains(key)) {
            return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)
                    ? null : "module-setting-boolean";
        }
        if ("max-mute-time".equals(key) || "max-tempban-time".equals(key) || "auto-afk".equals(key)
                || "auto-afk-timeout".equals(key)) {
            try {
                final long seconds = Long.parseLong(value);
                return seconds == -1L || seconds >= 1L ? null : "module-setting-seconds";
            } catch (final NumberFormatException notANumber) {
                return "module-setting-seconds";
            }
        }
        if ("chat.radius".equals(key) || "last-message-reply-recipient-timeout".equals(key)) {
            try {
                return Long.parseLong(value) >= 0L ? null : "module-setting-count";
            } catch (final NumberFormatException notANumber) {
                return "module-setting-count";
            }
        }
        final int dot = key == null ? -1 : key.indexOf('.');
        if (dot > 0) {
            final String moduleId = key.substring(0, dot);
            if (CHECKED_MODULES.contains(moduleId)) {
                return ModuleSettingChecks.refusalKey(moduleId, key.substring(dot + 1), text);
            }
        }
        return null;
    }

    private static boolean numberAtLeast(final String value, final double min) {
        try {
            return new BigDecimal(value).compareTo(BigDecimal.valueOf(min)) >= 0;
        } catch (final NumberFormatException notANumber) {
            return false;
        }
    }

    private static boolean isToggle(final String key) {
        return TELEPORT_KEYS.contains(key) && !"teleport-cooldown".equals(key) && !"teleport-delay".equals(key)
                && !"teleport-invulnerability".equals(key)
                || "backup.always-run".equals(key)
                || key.endsWith(".settings.pvp") || key.endsWith(".keep-spawn-loaded")
                || key.endsWith(".settings.enforce-gamemode");
    }

    private static boolean inRange(final String value, final int min, final int max) {
        try {
            final int number = Integer.parseInt(value);
            return number >= min && number <= max;
        } catch (final NumberFormatException notANumber) {
            return false;
        }
    }

    private static boolean wholeBetween(final String value, final int min, final int max) {
        try {
            final BigDecimal number = new BigDecimal(value);
            if (number.stripTrailingZeros().scale() > 0) {
                return false;
            }
            final int whole = number.intValueExact();
            return whole >= min && whole <= max;
        } catch (final NumberFormatException notANumber) {
            return false;
        } catch (final ArithmeticException notWhole) {
            return false;
        }
    }

    private static boolean belongs(final String moduleId, final String key) {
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
        if (ModuleSettingChecks.has(moduleId)) {
            return ModuleSettingChecks.lists(moduleId, key);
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
        if ("auction-house".equals(moduleId) || "chest-shops".equals(moduleId) || "market".equals(moduleId)) {
            return key.startsWith(moduleId + ".");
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
        if ("trade".equals(moduleId)) {
            return key.startsWith("trade.");
        }
        if ("mobstack".equals(moduleId)) {
            return key.startsWith("mobstack.");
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
        if ("holograms".equals(moduleId)) {
            return key.startsWith("holograms.");
        }
        if ("npcs".equals(moduleId)) {
            return key.startsWith("npcs.");
        }
        if ("quests".equals(moduleId)) {
            return key.startsWith("quests.");
        }
        if ("blocklog".equals(moduleId)) {
            return key.startsWith("blocklog.");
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
}
