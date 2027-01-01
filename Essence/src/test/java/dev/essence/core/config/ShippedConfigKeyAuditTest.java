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

import dev.essence.core.modules.CoreModule;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit of the shipped configuration files against the keys the code reads.
 *
 * <p>Every literal key path read from {@code config.yml}, {@code tpr.yml}, {@code hud.yml}, {@code events.yml},
 * {@code perworld.yml}, {@code pvp.yml} and {@code geoip.yml} is listed here. A key that is absent from its shipped
 * file is invisible to an operator and silently falls back to a constant in the source, so a run of this class names
 * the missing keys. The few keys that are deliberately not shipped (legacy aliases, commented optional values and
 * easter-egg toggles) live in the documented exclusion list below with their reason.</p>
 *
 * <p>The files are read from the classpath as resources, so the case checks the bytes a server actually receives.</p>
 */
public class ShippedConfigKeyAuditTest {

    private static final List<String> MAIN_CONFIG_KEYS = Arrays.asList(
            "add-prefix-in-playerlist",
            "add-prefix-suffix",
            "add-suffix-in-playerlist",
            "afk-list-name",
            "afk-timeout-commands",
            "allow-bulk-buy-sell",
            "allow-direct-hat",
            "allow-old-id-signs",
            "allow-selling-named-items",
            "allow-silent-join-quit",
            "allow-world-in-broadcastworld",
            "allowed-nicks-regex",
            "anticheat.freeze.repeat-seconds",
            "anticheat.freeze.subtitle",
            "anticheat.freeze.title",
            "anticheat.hooks.enabled",
            "anticheat.hooks.plugins",
            "anticheat.vanish.show-in-staff-screen",
            "auction-house.default-duration-hours",
            "auction-house.expire-check-seconds",
            "auction-house.listing-fee-percent",
            "auction-house.max-lots-per-player",
            "auction-house.sale-tax-percent",
            "auto-afk",
            "auto-afk-kick",
            "auto-afk-timeout",
            "backup.always-run",
            "backup.command",
            "backup.interval",
            "baltop-entry-limit",
            "baltop-requirements.minimum-balance",
            "baltop-requirements.minimum-playtime",
            "banks.interest-enabled",
            "banks.interest-interval-minutes",
            "blocklog.confirm-seconds",
            "blocklog.lookup-limit",
            "blocklog.max-entries",
            "blocklog.retention-hours",
            "broadcast-afk-message",
            "cancel-afk-on-chat",
            "cancel-afk-on-fish",
            "cancel-afk-on-interact",
            "cancel-afk-on-move",
            "change-displayname",
            "change-playerlist",
            "change-tab-complete-name",
            "chat-radius",
            "chat.channels",
            "chat.paper-chat-events",
            "chat.persist-shout",
            "chat.question",
            "chat.question-enabled",
            "chat.radius",
            "chat.shout",
            "chat.shout-default",
            "chat.world-aliases",
            "chest-shops.max-price",
            "chest-shops.min-price",
            "chest-shops.tax-percent",
            "claims.max-area",
            "claims.price-per-block",
            "cmdstats.excluded",
            "cmdstats.flush-seconds",
            "command-cooldown-persistence",
            "command-cooldowns",
            "command-costs",
            "compass-towards-home-perm",
            "confirm-home-overwrite",
            "consider-world-height-for-teleport-safety",
            "crates.animation.enabled",
            "crates.animation.ticks",
            "crates.close-delay-ticks",
            "crates.max-give-amount",
            "currency-format",
            "currency-symbol",
            "currency-symbol-format-locale",
            "currency-symbol-suffix",
            "custom-join-message",
            "custom-new-username-message",
            "custom-quit-message",
            "death-messages",
            "death.ban.seconds",
            "death.corpse.enabled",
            "death.keep-inventory",
            "death.keep-xp",
            "debug",
            "default-enabled-confirm-commands",
            "default-stack-size",
            "delay-motd",
            "disable-eco",
            "disable-item-pickup-while-afk",
            "disablePrefix",
            "disableSuffix",
            "disabled-commands",
            "drop-items-if-full",
            "economy-lag-warning",
            "economy-log-enabled",
            "economy-log-update-enabled",
            "economy-log-uuids",
            "enabledSigns",
            "enchants.max-level-cap",
            "force-disable-teleport-safety",
            "force-passenger-teleportation",
            "force-safe-teleport-location",
            "freeze-afk-players",
            "gamemode-change-preserve-flying",
            "heal-cooldown",
            "hide-displayname-in-vanish",
            "hide-join-quit-messages-above",
            "hide-permissionless-help",
            "holograms.line-spacing",
            "holograms.max-lines",
            "holograms.refresh-seconds",
            "ignore-colors-in-max-nick-length",
            "is-water-safe",
            "item-db-type",
            "item-factory.max-templates",
            "item-factory.menu-title",
            "item-spawn-blacklist",
            "jail-online-time",
            "kit-auto-equip",
            "kits",
            "last-message-reply-recipient",
            "last-message-reply-recipient-timeout",
            "last-message-reply-vanished",
            "list",
            "locale",
            "log-command-block-commands",
            "log-console-commands",
            "login-attack-delay",
            "mail.attachments.enabled",
            "mail.attachments.item-enabled",
            "mail.attachments.max-money",
            "mail.attachments.money-enabled",
            "mails-per-minute",
            "market.buy-cooldown-seconds",
            "market.default-duration-hours",
            "market.expire-check-seconds",
            "market.listing-fee-percent",
            "market.max-lots-per-player",
            "market.tax-percent",
            "max-fly-speed",
            "max-itemlore-lines",
            "max-money",
            "max-mute-time",
            "max-nick-length",
            "max-projectile-speed",
            "max-tempban-time",
            "max-user-cache-count",
            "max-user-cache-value-expiry",
            "max-walk-speed",
            "message-colors.primary",
            "message-colors.secondary",
            "metrics.enabled",
            "metrics.include-command-usage",
            "metrics.include-scale-metrics",
            "milk-bucket-easter-egg",
            "min-money",
            "minimum-pay-amount",
            "mobstack.max-stack",
            "mobstack.name-format",
            "mobstack.radius",
            "mobstack.spawner-interval",
            "mobstack.spawner.contained",
            "mobstack.spawner.drops.keep-on-ground",
            "mobstack.spawner.drops.mode",
            "mobstack.spawner.limits.default",
            "mobstack.spawner.limits.enabled",
            "mobstack.spawner.max-mobs",
            "mobstack.spawner.radius",
            "mobstack.spawner.spawn-count",
            "mobstack.spawner.stack-cap",
            "mobstack.spawner.stack-hologram",
            "mobstack.spawner.stack-min-interval",
            "mobstack.spawner.stack-speed-percent",
            "mobstack.spawner.upgrades.enabled",
            "mobstack.spawner.upgrades.tiers",
            "mute-commands",
            "near-radius",
            "newbies.announce-format",
            "newbies.kit",
            "newbies.spawnpoint",
            "nick-blacklist",
            "nickname-prefix",
            "no-god-in-worlds",
            "non-ess-in-help",
            "notify-no-new-mail",
            "notify-player-of-mail-cooldown",
            "npcs-in-balance-ranking",
            "npcs.click-cooldown-ms",
            "npcs.default-type",
            "ops-name-color",
            "overridden-commands",
            "oversized-stacksize",
            "pastebin-createkit",
            "pay-excludes-ignore-list",
            "per-player-locale",
            "per-warp-permission",
            "permission-based-item-spawn",
            "permissions-lag-warning",
            "player-commands",
            "protect.creeper.max-height",
            "protect.disable.warn-on-build-disallow",
            "punishments.confirm-apply",
            "punishments.history-limit",
            "quests.announce-achievements",
            "random-respawn-location",
            "random-spawn-location",
            "real-names-on-list",
            "register-back-in-listener",
            "remove-effects-on-heal",
            "remove-god-on-disconnect",
            "repair-enchanted",
            "reports.cooldown-seconds",
            "reports.max-reason-length",
            "reset-nick-on-name-change",
            "respawn-at-anchor",
            "respawn-at-home",
            "respawn-at-home-bed",
            "rewards.daily.cooldown-hours",
            "rewards.daily.grace-hours",
            "rewards.daily.max-streak-days",
            "rewards.daily.money-per-day",
            "rewards.multipliers",
            "rewards.vote.leaderboard-size",
            "rewards.vote.money",
            "safe-usermap-names",
            "selectors.deny",
            "selectors.max-dispatches",
            "selectors.other-plugins",
            "sell-multipliers",
            "send-fly-enable-on-join",
            "send-info-after-death",
            "sentry.dsn",
            "sentry.enabled",
            "sethome-multiple",
            "sethome-multiple.default",
            "show-zero-baltop",
            "sign-use-per-second",
            "skip-used-one-time-kits-from-kit-list",
            "sleep-ignores-afk-players",
            "sleep-ignores-vanished-player",
            "socialspy-commands",
            "socialspy-listen-muted-players",
            "socialspy-messages",
            "socialspy-uses-displaynames",
            "sort-list-by-groups",
            "spawn-if-no-home",
            "spawn-on-join",
            "spawnmob-limit",
            "starting-balance",
            "stats.leaderboard-size",
            "stats.playtime-flush-seconds",
            "statusapi.host",
            "statusapi.port",
            "statusapi.sample-seconds",
            "statusapi.sparkline-capacity",
            "statusapi.token",
            "taxing.interval-seconds",
            "taxing.payout.amount",
            "taxing.payout.online-only",
            "taxing.tax.cap",
            "taxing.tax.exempt-below",
            "taxing.tax.flat",
            "taxing.tax.percent",
            "teleport-back-when-freed-from-jail",
            "teleport-cooldown",
            "teleport-delay",
            "teleport-invulnerability",
            "teleport-passenger-dismount",
            "teleport-safety",
            "teleport-to-center",
            "teleport-when-freed",
            "tickets.cooldown-seconds",
            "tickets.max-message-length",
            "timedranks.default-duration-hours",
            "tpa-accept-cancellation",
            "tpa-max-requests",
            "trade.request-timeout-seconds",
            "tree-command-range-limit",
            "unprotected-sign-names",
            "unsafe-enchantments",
            "update-bed-at-daytime",
            "update-check",
            "use-bukkit-permissions",
            "use-custom-server-full-message",
            "use-custom-whitelist-message",
            "use-nbt-serialization-in-createkit",
            "verbose-command-usages",
            "voting.listener.enabled",
            "voting.listener.host",
            "voting.listener.port",
            "voting.listener.token",
            "voting.reward-lines",
            "voting.sites",
            "warn-on-smite",
            "warnings.notify-staff",
            "warps.categories",
            "watched-config-files",
            "world-change-fly-reset",
            "world-change-preserve-flying",
            "world-change-speed-reset",
            "world-home-permissions",
            "world-teleport-permissions",
            "world-time-permissions"
    );

    private static final List<String> TPR_KEYS = Arrays.asList(
            "default-location",
            "find-attempts",
            "cache-threshold",
            "per-location-permission",
            "locations",
            "excluded-biomes"
    );

    private static final List<String> HUD_KEYS = Arrays.asList(
            "update-ticks",
            "scoreboard-enabled",
            "scoreboards",
            "bossbar.enabled",
            "bossbar.permission",
            "bossbar.title",
            "bossbar.progress",
            "bossbar.colour",
            "bossbar.duration-seconds",
            "tablist.enabled",
            "tablist.permission",
            "tablist.header",
            "tablist.footer"
    );

    private static final List<String> EVENTS_KEYS = Arrays.asList(
            "settings.interval-seconds",
            "settings.chance-percent",
            "settings.world",
            "events"
    );

    private static final List<String> PERWORLD_KEYS = Arrays.asList(
            "spawn-on-join",
            "spawn-on-respawn",
            "spawns"
    );

    private static final List<String> PVP_KEYS = Arrays.asList(
            "default",
            "worlds"
    );

    private static final List<String> GEOIP_KEYS = Arrays.asList(
            "database.show-cities",
            "database.download-if-missing",
            "database.download-url",
            "database.download-url-city",
            "database.license-key",
            "database.update.enable",
            "database.update.by-every-x-days",
            "show-on-login",
            "show-on-whois",
            "enable-locale"
    );

    private static final Map<String, String> MAIN_CONFIG_EXCLUSIONS = exclusions(
            "add-prefix-suffix|legacy display-name prefix toggle, documented commented out in the shipped config",
            "change-playerlist|legacy player-list toggle, documented commented out in the shipped config",
            "add-prefix-in-playerlist|legacy player-list prefix toggle, documented commented out in the shipped config",
            "add-suffix-in-playerlist|legacy player-list suffix toggle, documented commented out in the shipped config",
            "auto-afk-kick|legacy alias read only when auto-afk-timeout is absent",
            "backup.command|optional backup command shipped commented so an example never runs by default",
            "chat-radius|legacy alias of chat.radius",
            "currency-format|optional decimal pattern shipped commented so the built-in pattern stays unless set",
            "currency-symbol-format-locale|optional currency locale shipped commented so the server locale stays",
            "disable-eco|shipping any top-level disable-<name> key makes Settings#_getDisabledCommands treat <name> as a disabled command regardless of its value, so the key would turn /eco off on every server; fix that scan before shipping it",
            "disablePrefix|undocumented easter-egg toggle for permission prefixes",
            "disableSuffix|undocumented easter-egg toggle for permission suffixes",
            "kits|legacy section read only by the upgrade migration that moves kits into kits.yml",
            "locale|shipped commented out because unset follows the server default locale",
            "max-user-cache-count|computed from the available heap, shipped commented with its formula",
            "sort-list-by-groups|legacy fallback used only when the list section is empty",
            "teleport-back-when-freed-from-jail|legacy alias read before teleport-when-freed"
    );

    @Test
    public void everyKeyTheCodeReadsIsShippedOrDocumentedAsExcluded() {
        final Map<String, Object> shipped = shipped("/config.yml");
        final List<String> missing = new ArrayList<>();
        for (final String key : MAIN_CONFIG_KEYS) {
            if (!contains(shipped, key) && !MAIN_CONFIG_EXCLUSIONS.containsKey(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(),
                "these config.yml keys are read by the code but absent from the shipped file, so an operator never sees "
                        + "them and a server without them silently gets the code's fallback: " + missing);
    }

    @Test
    public void everyExclusionNamesAReasonAndIsNotShipped() {
        final Map<String, Object> shipped = shipped("/config.yml");
        for (final Map.Entry<String, String> entry : MAIN_CONFIG_EXCLUSIONS.entrySet()) {
            assertTrue(entry.getValue() != null && !entry.getValue().trim().isEmpty(),
                    "'" + entry.getKey() + "' is listed as an exclusion without a reason");
            assertFalse(contains(shipped, entry.getKey()),
                    "'" + entry.getKey() + "' is now present in the shipped config.yml; remove it from the exclusion "
                            + "list so the test watches it again");
        }
    }

    @Test
    public void everyCoreModuleToggleIsShipped() {
        final Map<String, Object> shipped = shipped("/config.yml");
        final List<String> missing = new ArrayList<>();
        for (final CoreModule module : CoreModule.values()) {
            final String path = "modules." + module.id() + ".enabled";
            if (!contains(shipped, path)) {
                missing.add(path);
            }
        }
        assertTrue(missing.isEmpty(), "these module toggles are read by ModuleRegistry but absent from config.yml: "
                + missing);
    }

    @Test
    public void everyCoreModuleConfigKeyIsShipped() {
        assertShipped("/tpr.yml", TPR_KEYS);
        assertShipped("/hud.yml", HUD_KEYS);
        assertShipped("/events.yml", EVENTS_KEYS);
        assertShipped("/perworld.yml", PERWORLD_KEYS);
        assertShipped("/pvp.yml", PVP_KEYS);
        assertShipped("/geoip.yml", GEOIP_KEYS);
    }

    @Test
    public void theAddedKeysShipWithTheCodeDefault() {
        final Map<String, Object> config = shipped("/config.yml");
        assertEquals("!", value(config, "chat.shout"),
                "chat.shout must ship as the '!' the code falls back to");
        assertEquals("?", value(config, "chat.question"),
                "chat.question must ship as the '?' the code falls back to");
        final Map<String, Object> tpr = shipped("/tpr.yml");
        assertEquals(Integer.valueOf(10), Integer.valueOf(((Number) value(tpr, "find-attempts")).intValue()),
                "find-attempts must ship as the code's fallback of 10");
        assertEquals(Integer.valueOf(10), Integer.valueOf(((Number) value(tpr, "cache-threshold")).intValue()),
                "cache-threshold must ship as the code's fallback of 10");
        assertEquals(Boolean.FALSE, value(tpr, "per-location-permission"),
                "per-location-permission must ship false so named locations are open by default");
    }

    @Test
    public void theChatPrefixesAcceptOnlyOneCharacter() {
        assertTrue(ModuleSettingChecks.Kind.CHARACTER.accepts("!"));
        assertFalse(ModuleSettingChecks.Kind.CHARACTER.accepts("!!"));
        assertFalse(ModuleSettingChecks.Kind.CHARACTER.accepts("01"));
        assertFalse(ModuleSettingChecks.Kind.CHARACTER.accepts(""));
        assertNull(ModuleSettingChecks.fileRefusalKey("config.yml", "chat.shout", "!"));
        assertNotNull(ModuleSettingChecks.fileRefusalKey("config.yml", "chat.shout", "01"));
        assertNotNull(ModuleSettingChecks.fileRefusalKey("config.yml", "chat.question", "??"));
    }

    private static void assertShipped(final String resource, final List<String> keys) {
        final Map<String, Object> shipped = shipped(resource);
        final List<String> missing = new ArrayList<>();
        for (final String key : keys) {
            if (!contains(shipped, key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(), "these " + resource + " keys are read by the code but absent from the shipped "
                + "file: " + missing);
    }

    private static Map<String, Object> shipped(final String resource) {
        final InputStream stream = ShippedConfigKeyAuditTest.class.getResourceAsStream(resource);
        assertNotNull(stream, "the shipped resource " + resource + " is not on the test classpath");
        final Object loaded;
        try (final InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            loaded = new Yaml().load(reader);
        } catch (final IOException failure) {
            throw new AssertionError("could not read the shipped resource " + resource, failure);
        }
        assertTrue(loaded instanceof Map, "the shipped resource " + resource + " did not parse as a YAML map");
        @SuppressWarnings("unchecked")
        final Map<String, Object> map = (Map<String, Object>) loaded;
        return map;
    }

    private static boolean contains(final Map<String, Object> root, final String path) {
        Object current = root;
        for (final String segment : path.split("\\.")) {
            if (!(current instanceof Map)) {
                return false;
            }
            final Map<?, ?> map = (Map<?, ?>) current;
            if (!map.containsKey(segment)) {
                return false;
            }
            current = map.get(segment);
        }
        return true;
    }

    private static Object value(final Map<String, Object> root, final String path) {
        Object current = root;
        for (final String segment : path.split("\\.")) {
            assertTrue(current instanceof Map, "path " + path + " stops at a non-map before '" + segment + "'");
            final Map<?, ?> map = (Map<?, ?>) current;
            assertTrue(map.containsKey(segment), "path " + path + " is missing '" + segment + "'");
            current = map.get(segment);
        }
        return current;
    }

    private static Map<String, String> exclusions(final String... entries) {
        final Map<String, String> map = new LinkedHashMap<>();
        for (final String entry : entries) {
            final int separator = entry.indexOf('|');
            if (separator <= 0) {
                throw new IllegalArgumentException("an exclusion entry must be 'key|reason': " + entry);
            }
            map.put(entry.substring(0, separator), entry.substring(separator + 1));
        }
        return map;
    }
}
