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
package dev.essence.discord;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit of the two shipped EssenceDiscord config templates against the keys the addon reads.
 *
 * <p>{@code DiscordSettings} reads {@code config.yml} and {@code DiscordLinkSettings} reads {@code discordlink.yml}.
 * A key the code reads but the shipped template omits is invisible to an operator and silently falls back to a
 * constant in the source. The case walks both files and names any missing key; keys deliberately left out of the
 * template are listed with their reason below.</p>
 */
public class ShippedDiscordConfigKeyAuditTest {

    private static final List<String> CONFIG_KEYS = Arrays.asList(
            "token",
            "guild",
            "discord-url",
            "channels",
            "channels.primary",
            "channels.staff",
            "message-types.join",
            "message-types.first-join",
            "message-types.leave",
            "message-types.chat",
            "message-types.death",
            "message-types.afk",
            "message-types.advancement",
            "message-types.action",
            "message-types.server-start",
            "message-types.server-stop",
            "message-types.kick",
            "message-types.mute",
            "message-types.private-chat",
            "message-types.local",
            "message-types.question",
            "message-types.shout",
            "show-discord-attachments",
            "discord-role-blacklist",
            "invert-discord-role-blacklist",
            "permit-formatting-roles",
            "always-receive-primary",
            "use-essence-events",
            "chat.discord-max-length",
            "chat.filter-newlines",
            "chat.discord-filter",
            "chat.show-webhook-messages",
            "chat.show-bot-messages",
            "chat.show-all-chat",
            "chat.relay-to-console",
            "console.channel",
            "console.format",
            "console.webhook-name",
            "console.command-relay",
            "console.bot-command-relay",
            "console.log-level",
            "console.console-filter",
            "console.skip-delay",
            "show-avatar",
            "avatar-url",
            "vanish-fake-join-leave",
            "vanish-hide-messages",
            "commands",
            "commands.execute.enabled",
            "commands.execute.hide-command",
            "commands.execute.allowed-roles",
            "commands.msg.enabled",
            "commands.msg.hide-command",
            "commands.msg.allowed-roles",
            "commands.msg.admin-roles",
            "commands.list.enabled",
            "commands.list.hide-command",
            "commands.list.allowed-roles",
            "commands.list.admin-roles",
            "presence.status",
            "presence.activity",
            "presence.message",
            "discord-roles-aliases",
            "messages.discord-to-mc",
            "messages.mc-to-discord",
            "messages.mc-to-discord-name-format",
            "messages.mc-to-discord-local",
            "messages.mc-to-discord-question",
            "messages.mc-to-discord-shout",
            "messages.temporary-mute",
            "messages.temporary-mute-reason",
            "messages.permanent-mute",
            "messages.permanent-mute-reason",
            "messages.unmute",
            "messages.join",
            "messages.first-join",
            "messages.quit",
            "messages.death",
            "messages.afk",
            "messages.un-afk",
            "messages.advancement",
            "messages.action",
            "messages.server-start",
            "messages.server-stop",
            "messages.kick",
            "messages.pms-to-discord"
    );

    private static final Map<String, String> CONFIG_EXCLUSIONS = exclusions(
            "http-proxy-server|optional easter-egg proxy setting, not shipped",
            "show-name|legacy compatibility toggle read only when mc-to-discord-name-format is absent",
            "show-displayname|legacy compatibility toggle read only when mc-to-discord-name-format is absent"
    );

    private static final List<String> LINK_KEYS = Arrays.asList(
            "link-policy",
            "block-unlinked-chat",
            "unlink-on-leave",
            "relay-mail",
            "role-sync.remove-roles",
            "role-sync.remove-groups",
            "role-sync.resync-delay",
            "role-sync.primary-group-only",
            "role-sync.groups",
            "role-sync.roles"
    );

    @Test
    public void everyKeyDiscordSettingsReadsIsShippedOrExcluded() {
        final Map<String, Object> shipped = shipped("EssenceDiscord", "config.yml");
        final List<String> missing = new ArrayList<>();
        for (final String key : CONFIG_KEYS) {
            if (!contains(shipped, key) && !CONFIG_EXCLUSIONS.containsKey(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(),
                "these EssenceDiscord config.yml keys are read by the code but absent from the shipped file: "
                        + missing);
    }

    @Test
    public void everyDiscordConfigExclusionNamesAReasonAndIsNotShipped() {
        final Map<String, Object> shipped = shipped("EssenceDiscord", "config.yml");
        for (final Map.Entry<String, String> entry : CONFIG_EXCLUSIONS.entrySet()) {
            assertTrue(entry.getValue() != null && !entry.getValue().trim().isEmpty(),
                    "'" + entry.getKey() + "' is listed as an exclusion without a reason");
            assertFalse(contains(shipped, entry.getKey()),
                    "'" + entry.getKey() + "' is now present in the shipped config.yml; remove it from the exclusion "
                            + "list so the test watches it again");
        }
    }

    @Test
    public void everyKeyDiscordLinkSettingsReadsIsShipped() {
        final Map<String, Object> shipped = shipped("EssenceDiscord", "discordlink.yml");
        final List<String> missing = new ArrayList<>();
        for (final String key : LINK_KEYS) {
            if (!contains(shipped, key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(),
                "these discordlink.yml keys are read by the code but absent from the shipped file: " + missing);
    }

    @Test
    public void theInvertedBlacklistSwitchShipsWithTheCodeDefault() {
        final Map<String, Object> shipped = shipped("EssenceDiscord", "config.yml");
        assertEquals(Boolean.FALSE, value(shipped, "invert-discord-role-blacklist"),
                "invert-discord-role-blacklist must ship false so the shipped blacklist keeps its documented meaning");
    }

    private static Map<String, Object> shipped(final String module, final String name) {
        final String[] candidates = {"src/main/resources/" + name, module + "/src/main/resources/" + name,
                "../" + module + "/src/main/resources/" + name};
        for (final String candidate : candidates) {
            final Path path = Paths.get(candidate);
            if (Files.isRegularFile(path)) {
                return load(path);
            }
        }
        throw new AssertionError("the shipped resource " + module + "/" + name + " was not found from "
                + Paths.get("").toAbsolutePath());
    }

    private static Map<String, Object> load(final Path path) {
        final Object loaded;
        try (final InputStream stream = Files.newInputStream(path)) {
            loaded = new Yaml().load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (final IOException failure) {
            throw new AssertionError("could not read the shipped resource " + path, failure);
        }
        assertNotNull(loaded, "the shipped resource " + path + " parsed as empty");
        assertTrue(loaded instanceof Map, "the shipped resource " + path + " did not parse as a YAML map");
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
