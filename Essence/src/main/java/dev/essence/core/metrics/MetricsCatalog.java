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
package dev.essence.core.metrics;

import dev.essence.core.Essence;
import org.bstats.charts.DrilldownPie;
import org.bstats.charts.SimplePie;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The complete, closed vocabulary of Essence's anonymous metrics.
 *
 * <p>Chart ids and labels are public forever. Add new entries, never rename
 * or reuse an existing one.</p>
 */
public final class MetricsCatalog {

    /** Registry key for the enabled feature groups. */
    public static final String FEATURE_PREFIX = "feature.";
    /** Registry key for optional plugin integrations. */
    public static final String INTEGRATION_PREFIX = "integration.";
    /** Registry key for teleport counters. */
    public static final String TELEPORT_PREFIX = "teleport.";
    /** Registry key for moderation counters. */
    public static final String MODERATION_PREFIX = "moderation.";
    /** Registry key for selector counters. */
    public static final String SELECTOR_PREFIX = "selector.";
    /** Registry key for command-family counters. */
    public static final String COMMAND_FAMILY_PREFIX = "command.family.";
    /** Registry key for error-category counters. */
    public static final String ERROR_CATEGORY_PREFIX = "error.category.";

    public static final String KEY_MODULES = "modules";
    public static final String KEY_ECONOMY_PLUGIN = "economy.plugin";
    public static final String KEY_ECONOMY_BACKEND = "economy.backend";
    public static final String KEY_PERMS_PLUGIN = "perms.plugin";
    public static final String KEY_PERMS_BACKEND = "perms.backend";
    public static final String KEY_ACCOUNTS = "scale.accounts";
    public static final String KEY_KNOWN_PLAYERS = "scale.knownPlayers";
    public static final String KEY_PEAK_PLAYERS = "scale.peakPlayers";
    public static final String KEY_AVG_PLAYERS = "scale.avgPlayers";
    public static final String KEY_HOMES_TOTAL = "scale.homesTotal";
    public static final String KEY_WARPS_TOTAL = "scale.warpsTotal";
    public static final String KEY_KITS_TOTAL = "scale.kitsTotal";
    public static final String KEY_ECONOMY_TOTAL = "scale.economyTotal";
    public static final String KEY_STARTUP_TIME = "startup.timeMs";
    public static final String KEY_TPS_BAND = "tps.band";
    public static final String KEY_ERRORS_TOTAL = "errors.total";
    public static final String KEY_HOMES_SET = "activity.homesSet";
    public static final String KEY_WARPS_USED = "activity.warpsUsed";
    public static final String KEY_KITS_CLAIMED = "activity.kitsClaimed";
    public static final String KEY_CHAT_MESSAGES = "activity.chatMessages";
    public static final String KEY_MAIL_SENT = "activity.mailSent";
    public static final String KEY_TRADES_COMPLETED = "activity.tradesCompleted";
    public static final String KEY_BOUNTIES_POSTED = "activity.bountiesPosted";
    public static final String KEY_GUI_OPENS = "activity.guiOpens";
    public static final String KEY_AFK_SESSIONS = "activity.afkSessions";
    public static final String KEY_ECONOMY_TRANSACTIONS = "activity.economyTransactions";
    public static final String KEY_DISCORD_LINKED = "discord.links.linked";
    public static final String KEY_DISCORD_UNLINKED = "discord.links.unlinked";
    public static final String KEY_DISCORD_TO_MC = "discord.messages.discord-to-mc";
    public static final String KEY_MC_TO_DISCORD = "discord.messages.mc-to-discord";
    public static final String KEY_XMPP_TO_MC = "xmpp.messages.xmpp-to-mc";
    public static final String KEY_MC_TO_XMPP = "xmpp.messages.mc-to-xmpp";

    public static final List<String> MODULES = Collections.unmodifiableList(Arrays.asList(
            "core", "core+discord", "core+xmpp", "core+discord+xmpp"));
    public static final List<String> FEATURES = Collections.unmodifiableList(Arrays.asList(
            "homes", "warps", "kits", "economy", "chat", "protect", "antibuild", "geoip",
            "spawn", "trade", "bounty", "discord-link"));
    public static final List<String> INTEGRATIONS = Collections.unmodifiableList(Arrays.asList(
            "Vault", "LuckPerms", "PlaceholderAPI"));
    /**
     * Economy plugins that may appear as a chart key. Anything else is reported
     * as {@code Other}, so no third-party name can reach a key.
     */
    public static final List<String> ECONOMY_PLUGINS = Collections.unmodifiableList(Arrays.asList(
            "Essence", "Vault", "EssentialsX", "CMI", "PlayerPoints", "Other"));
    /**
     * Permission plugins that may appear as a chart key.
     */
    public static final List<String> PERMISSIONS_PLUGINS = Collections.unmodifiableList(Arrays.asList(
            "Essence", "Vault", "LuckPerms", "PermissionsEx", "bPermissions", "GroupManager", "Other"));
    /**
     * Economy and permission backends that may appear as a chart value.
     */
    public static final List<String> BACKENDS = Collections.unmodifiableList(Arrays.asList(
            "Essence", "None", "Vault", "EssentialsX", "CMI", "PlayerPoints", "LuckPerms",
            "PermissionsEx", "bPermissions", "GroupManager", "PlaceholderAPI", "Other"));
    public static final List<String> COMMAND_FAMILIES = Collections.unmodifiableList(Arrays.asList(
            "home", "warp", "kit", "economy", "moderation", "chat", "teleport", "misc"));
    public static final List<String> TELEPORT_TYPES = Collections.unmodifiableList(Arrays.asList(
            "home", "warp", "spawn", "back", "tp", "other"));
    public static final List<String> MODERATION_TYPES = Collections.unmodifiableList(Arrays.asList(
            "ban", "kick", "mute", "jail", "other"));
    public static final List<String> SELECTOR_TYPES = Collections.unmodifiableList(Arrays.asList(
            "@a", "@p", "@r", "@s"));
    public static final List<String> ERROR_CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            "storage", "commands", "economy", "chat", "hooks", "other"));
    public static final List<String> DISCORD_MESSAGE_DIRECTIONS = Collections.unmodifiableList(Arrays.asList(
            "mc-to-discord", "discord-to-mc"));
    public static final List<String> XMPP_MESSAGE_DIRECTIONS = Collections.unmodifiableList(Arrays.asList(
            "mc-to-xmpp", "xmpp-to-mc"));

    private static final String ENABLED = "enabled";
    private static final String DISABLED = "disabled";
    private static final String PRESENT = "present";
    private static final String ABSENT = "absent";
    private static final String USED = "used";
    private static final String NOT_USED = "not-used";
    private static final String OTHER = "other";
    private static final ConcurrentMap<String, Boolean> REPORTED = new ConcurrentHashMap<>();

    private MetricsCatalog() {
    }

    /**
     * Registers every chart in the catalog against a sink.
     *
     * @param sink the destination
     * @param registry the data source
     * @param enabled a live gate; when it turns false the charts stop reporting
     */
    public static void register(final MetricsSink sink, final MetricsRegistry registry, final BooleanSupplier enabled) {
        sink.addChart("modules", pie("modules", enabled, () -> vocabulary(registry.stringValue(KEY_MODULES, "core"), MODULES, "core")));
        sink.addChart("features", drilldown("features", enabled, () -> featureMap(registry)));
        sink.addChart("integrations", drilldown("integrations", enabled, () -> integrationMap(registry)));
        sink.addChart("economyBackend", drilldown("economyBackend", enabled,
                () -> backendMap(registry, KEY_ECONOMY_PLUGIN, KEY_ECONOMY_BACKEND, ECONOMY_PLUGINS)));
        sink.addChart("permsBackend", drilldown("permsBackend", enabled,
                () -> backendMap(registry, KEY_PERMS_PLUGIN, KEY_PERMS_BACKEND, PERMISSIONS_PLUGINS)));

        sink.addChart("accounts", pie("accounts", enabled, () -> bucket(registry, KEY_ACCOUNTS)));
        sink.addChart("knownPlayers", pie("knownPlayers", enabled, () -> bucket(registry, KEY_KNOWN_PLAYERS)));
        sink.addChart("peakPlayers", pie("peakPlayers", enabled, () -> bucket(registry, KEY_PEAK_PLAYERS)));
        sink.addChart("avgPlayers", pie("avgPlayers", enabled, () -> bucket(registry, KEY_AVG_PLAYERS)));
        sink.addChart("homesTotal", pie("homesTotal", enabled, () -> bucket(registry, KEY_HOMES_TOTAL)));
        sink.addChart("warpsTotal", pie("warpsTotal", enabled, () -> bucket(registry, KEY_WARPS_TOTAL)));
        sink.addChart("kitsTotal", pie("kitsTotal", enabled, () -> bucket(registry, KEY_KITS_TOTAL)));
        sink.addChart("economyTotal", pie("economyTotal", enabled, () -> bucket(registry, KEY_ECONOMY_TOTAL)));

        sink.addChart("commandFamilies", drilldown("commandFamilies", enabled, () -> commandFamilyMap(registry)));
        sink.addChart("homesSet", pie("homesSet", enabled, () -> bucket(registry, KEY_HOMES_SET)));
        sink.addChart("warpsUsed", pie("warpsUsed", enabled, () -> bucket(registry, KEY_WARPS_USED)));
        sink.addChart("kitsClaimed", pie("kitsClaimed", enabled, () -> bucket(registry, KEY_KITS_CLAIMED)));
        sink.addChart("teleports", drilldown("teleports", enabled, () -> counterMap(registry, TELEPORT_PREFIX, TELEPORT_TYPES)));
        sink.addChart("chatMessages", pie("chatMessages", enabled, () -> bucket(registry, KEY_CHAT_MESSAGES)));
        sink.addChart("mailSent", pie("mailSent", enabled, () -> bucket(registry, KEY_MAIL_SENT)));
        sink.addChart("discordMessages", drilldown("discordMessages", enabled, () -> directionMap(registry, DISCORD_MESSAGE_DIRECTIONS,
                KEY_MC_TO_DISCORD, KEY_DISCORD_TO_MC)));
        sink.addChart("discordLinks", pie("discordLinks", enabled, () -> "linked=" + Buckets.bucket(registry.value(KEY_DISCORD_LINKED))
                + " unlinked=" + Buckets.bucket(registry.value(KEY_DISCORD_UNLINKED))));
        sink.addChart("xmppMessages", drilldown("xmppMessages", enabled, () -> directionMap(registry, XMPP_MESSAGE_DIRECTIONS,
                KEY_MC_TO_XMPP, KEY_XMPP_TO_MC)));
        sink.addChart("tradesCompleted", pie("tradesCompleted", enabled, () -> bucket(registry, KEY_TRADES_COMPLETED)));
        sink.addChart("bountiesPosted", pie("bountiesPosted", enabled, () -> bucket(registry, KEY_BOUNTIES_POSTED)));
        sink.addChart("moderationActions", drilldown("moderationActions", enabled, () -> counterMap(registry, MODERATION_PREFIX, MODERATION_TYPES)));
        sink.addChart("selectorsUsed", drilldown("selectorsUsed", enabled, () -> selectorMap(registry)));
        sink.addChart("guiOpens", pie("guiOpens", enabled, () -> bucket(registry, KEY_GUI_OPENS)));
        sink.addChart("afkSessions", pie("afkSessions", enabled, () -> bucket(registry, KEY_AFK_SESSIONS)));
        sink.addChart("economyTransactions", pie("economyTransactions", enabled, () -> bucket(registry, KEY_ECONOMY_TRANSACTIONS)));

        sink.addChart("errorsSinceStart", pie("errorsSinceStart", enabled, () -> bucket(registry, KEY_ERRORS_TOTAL)));
        sink.addChart("errorCategories", drilldown("errorCategories", enabled, () -> counterMap(registry, ERROR_CATEGORY_PREFIX, ERROR_CATEGORIES)));
        sink.addChart("startupTimeMs", pie("startupTimeMs", enabled, () -> bucket(registry, KEY_STARTUP_TIME)));
        sink.addChart("tpsBand", pie("tpsBand", enabled, () -> vocabulary(registry.stringValue(KEY_TPS_BAND, "unknown"),
                Arrays.asList("<15", "15-18", "18-19.5", "19.5+", "unknown"), "unknown")));
    }

    /**
     * Builds exactly the values the charts would report, sorted by chart id.
     *
     * @param registry the data source
     * @return an immutable, sorted preview
     */
    public static Map<String, String> preview(final MetricsRegistry registry) {
        final Map<String, String> preview = new TreeMap<>();
        preview.put("accounts", bucket(registry, KEY_ACCOUNTS));
        preview.put("afkSessions", bucket(registry, KEY_AFK_SESSIONS));
        preview.put("avgPlayers", bucket(registry, KEY_AVG_PLAYERS));
        preview.put("bountiesPosted", bucket(registry, KEY_BOUNTIES_POSTED));
        preview.put("chatMessages", bucket(registry, KEY_CHAT_MESSAGES));
        preview.put("commandFamilies", render(commandFamilyMap(registry)));
        preview.put("discordLinks", "linked=" + Buckets.bucket(registry.value(KEY_DISCORD_LINKED)) + " unlinked=" + Buckets.bucket(registry.value(KEY_DISCORD_UNLINKED)));
        preview.put("discordMessages", render(directionMap(registry, DISCORD_MESSAGE_DIRECTIONS, KEY_MC_TO_DISCORD, KEY_DISCORD_TO_MC)));
        preview.put("economyBackend", render(backendMap(registry, KEY_ECONOMY_PLUGIN, KEY_ECONOMY_BACKEND, ECONOMY_PLUGINS)));
        preview.put("economyTotal", bucket(registry, KEY_ECONOMY_TOTAL));
        preview.put("economyTransactions", bucket(registry, KEY_ECONOMY_TRANSACTIONS));
        preview.put("errorCategories", render(counterMap(registry, ERROR_CATEGORY_PREFIX, ERROR_CATEGORIES)));
        preview.put("errorsSinceStart", bucket(registry, KEY_ERRORS_TOTAL));
        preview.put("features", render(featureMap(registry)));
        preview.put("guiOpens", bucket(registry, KEY_GUI_OPENS));
        preview.put("homesSet", bucket(registry, KEY_HOMES_SET));
        preview.put("homesTotal", bucket(registry, KEY_HOMES_TOTAL));
        preview.put("integrations", render(integrationMap(registry)));
        preview.put("kitsClaimed", bucket(registry, KEY_KITS_CLAIMED));
        preview.put("kitsTotal", bucket(registry, KEY_KITS_TOTAL));
        preview.put("knownPlayers", bucket(registry, KEY_KNOWN_PLAYERS));
        preview.put("mailSent", bucket(registry, KEY_MAIL_SENT));
        preview.put("moderationActions", render(counterMap(registry, MODERATION_PREFIX, MODERATION_TYPES)));
        preview.put("modules", vocabulary(registry.stringValue(KEY_MODULES, "core"), MODULES, "core"));
        preview.put("peakPlayers", bucket(registry, KEY_PEAK_PLAYERS));
        preview.put("permsBackend", render(backendMap(registry, KEY_PERMS_PLUGIN, KEY_PERMS_BACKEND, PERMISSIONS_PLUGINS)));
        preview.put("selectorsUsed", render(selectorMap(registry)));
        preview.put("startupTimeMs", bucket(registry, KEY_STARTUP_TIME));
        preview.put("teleports", render(counterMap(registry, TELEPORT_PREFIX, TELEPORT_TYPES)));
        preview.put("tpsBand", vocabulary(registry.stringValue(KEY_TPS_BAND, "unknown"),
                Arrays.asList("<15", "15-18", "18-19.5", "19.5+", "unknown"), "unknown"));
        preview.put("tradesCompleted", bucket(registry, KEY_TRADES_COMPLETED));
        preview.put("warpsTotal", bucket(registry, KEY_WARPS_TOTAL));
        preview.put("warpsUsed", bucket(registry, KEY_WARPS_USED));
        preview.put("xmppMessages", render(directionMap(registry, XMPP_MESSAGE_DIRECTIONS, KEY_MC_TO_XMPP, KEY_XMPP_TO_MC)));
        return Collections.unmodifiableMap(preview);
    }

    private static SimplePie pie(final String id, final BooleanSupplier enabled, final Supplier<String> supplier) {
        return new SimplePie(id, () -> enabled.getAsBoolean() ? safe(id, supplier, null) : null);
    }

    private static DrilldownPie drilldown(final String id, final BooleanSupplier enabled,
                                          final Supplier<Map<String, Map<String, Integer>>> supplier) {
        return new DrilldownPie(id, () -> enabled.getAsBoolean() ? safe(id, supplier, Collections.emptyMap()) : null);
    }

    private static String bucket(final MetricsRegistry registry, final String key) {
        return Buckets.bucket(registry.value(key));
    }

    private static String vocabulary(final String value, final List<String> allowed, final String fallback) {
        return allowed.contains(value) ? value : fallback;
    }

    /**
     * Restricts a free-form plugin or backend name to a closed vocabulary.
     *
     * <p>Third-party plugin names are operator-chosen text: unbounded in
     * cardinality, and able to carry a hostname or a customer name, so they must
     * never become a chart key. An exact name wins; a known name embedded in a
     * longer string ("LuckPerms (LuckPerms)", "CMI Economy") is kept; anything
     * else becomes the fallback.</p>
     *
     * @param value the raw name
     * @param allowed the closed vocabulary
     * @param fallback the label for an unknown name
     * @return one of {@code allowed}
     */
    public static String classify(final String value, final List<String> allowed, final String fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        final String lower = value.toLowerCase(Locale.ENGLISH);
        String longest = null;
        for (final String candidate : allowed) {
            if (candidate.equalsIgnoreCase(value)) {
                return candidate;
            }
            if ("Other".equals(candidate) || "None".equals(candidate)) {
                continue;
            }
            final String needle = candidate.toLowerCase(Locale.ENGLISH);
            if (lower.contains(needle) && (longest == null || needle.length() > longest.length())) {
                longest = candidate;
            }
        }
        return longest == null ? fallback : longest;
    }

    private static Map<String, Map<String, Integer>> featureMap(final MetricsRegistry registry) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (final String feature : FEATURES) {
            final boolean enabled = ENABLED.equals(registry.stringValue(FEATURE_PREFIX + feature, DISABLED));
            result.put(feature, single(enabled ? ENABLED : DISABLED));
        }
        return immutable(result);
    }

    private static Map<String, Map<String, Integer>> integrationMap(final MetricsRegistry registry) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (final String integration : INTEGRATIONS) {
            final boolean present = PRESENT.equals(registry.stringValue(INTEGRATION_PREFIX + integration, ABSENT));
            result.put(integration, single(present ? PRESENT : ABSENT));
        }
        return immutable(result);
    }

    private static Map<String, Map<String, Integer>> backendMap(final MetricsRegistry registry,
                                                                final String pluginKey, final String backendKey,
                                                                final List<String> pluginLabels) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        final String plugin = classify(registry.stringValue(pluginKey, "Essence"), pluginLabels, "Other");
        final String backend = classify(registry.stringValue(backendKey, "None"), BACKENDS, "Other");
        result.put(plugin, single(backend));
        return immutable(result);
    }

    private static Map<String, Map<String, Integer>> commandFamilyMap(final MetricsRegistry registry) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (final String family : COMMAND_FAMILIES) {
            final boolean used = registry.counter(COMMAND_FAMILY_PREFIX + family) > 0L;
            result.put(family, single(used ? USED : NOT_USED));
        }
        return immutable(result);
    }

    private static Map<String, Map<String, Integer>> selectorMap(final MetricsRegistry registry) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (final String selector : SELECTOR_TYPES) {
            final String key = SELECTOR_PREFIX + selector.substring(1);
            result.put(selector, single(Buckets.bucket(registry.counter(key))));
        }
        return immutable(result);
    }

    private static Map<String, Map<String, Integer>> counterMap(final MetricsRegistry registry,
                                                               final String prefix, final List<String> names) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (final String name : names) {
            result.put(name, single(Buckets.bucket(registry.counter(prefix + name))));
        }
        return immutable(result);
    }

    private static Map<String, Map<String, Integer>> directionMap(final MetricsRegistry registry,
                                                                 final List<String> directions,
                                                                 final String firstKey, final String secondKey) {
        final Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        result.put(directions.get(0), single(Buckets.bucket(registry.value(firstKey))));
        result.put(directions.get(1), single(Buckets.bucket(registry.value(secondKey))));
        return immutable(result);
    }

    private static Map<String, Integer> single(final String value) {
        final Map<String, Integer> inner = new LinkedHashMap<>();
        inner.put(value, 1);
        return Collections.unmodifiableMap(inner);
    }

    private static Map<String, Map<String, Integer>> immutable(final Map<String, Map<String, Integer>> source) {
        return Collections.unmodifiableMap(source);
    }

    private static String render(final Map<String, Map<String, Integer>> map) {
        final StringBuilder builder = new StringBuilder();
        for (final Map.Entry<String, Map<String, Integer>> entry : map.entrySet()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(entry.getKey()).append('=');
            boolean first = true;
            for (final String value : entry.getValue().keySet()) {
                if (!first) {
                    builder.append('|');
                }
                builder.append(value);
                first = false;
            }
        }
        return builder.toString();
    }

    private static <T> T safe(final String id, final Supplier<T> supplier, final T fallback) {
        try {
            return supplier.get();
        } catch (final Throwable throwable) {
            if (REPORTED.putIfAbsent(id, Boolean.TRUE) == null) {
                Essence.getWrappedLogger().warning("Metrics chart '" + id
                        + "' could not be built (" + throwable.getClass().getName() + "); it will be skipped.");
            }
            return fallback;
        }
    }

    /**
     * Maps a command name to its reported family.
     *
     * @param command the root command label
     * @return one of {@link #COMMAND_FAMILIES}
     */
    public static String commandFamily(final String command) {
        final String name = command == null ? "" : command.toLowerCase(Locale.ENGLISH);
        if (name.startsWith("home") || "sethome".equals(name) || "delhome".equals(name) || name.startsWith("renamehome")) {
            return "home";
        }
        if (name.startsWith("warp") || "setwarp".equals(name) || "delwarp".equals(name)) {
            return "warp";
        }
        if (name.startsWith("kit") || "createkit".equals(name)) {
            return "kit";
        }
        if (name.startsWith("eco") || "balance".equals(name) || "pay".equals(name) || "baltop".equals(name)
                || "sell".equals(name) || "worth".equals(name) || "give".equals(name)) {
            return "economy";
        }
        if (name.startsWith("ban") || name.startsWith("kick") || name.startsWith("mute") || name.startsWith("jail")
                || name.startsWith("tempban") || name.startsWith("warn") || name.startsWith("unban")) {
            return "moderation";
        }
        if ("msg".equals(name) || "mail".equals(name) || "r".equals(name) || "reply".equals(name)
                || "m".equals(name) || "whisper".equals(name) || "me".equals(name) || "chat".equals(name)
                || "ignore".equals(name) || "socialspy".equals(name)) {
            return "chat";
        }
        if (name.startsWith("tp") || "back".equals(name) || "spawn".equals(name) || "home".equals(name)
                || name.startsWith("warp")) {
            return "teleport";
        }
        return "misc";
    }

    /**
     * Utility for chart ids that must stay stable, used by tests.
     *
     * @param id a candidate chart id
     * @return true when the id is part of the catalog
     */
    public static boolean isCatalogChart(final String id) {
        return preview(new MetricsRegistry()).containsKey(id);
    }
}
