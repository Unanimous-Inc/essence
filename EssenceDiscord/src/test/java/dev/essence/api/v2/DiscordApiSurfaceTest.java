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
package dev.essence.api.v2;

import dev.essence.core.api.ApiSurface;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the API the Discord addon publishes, the way {@code PublicApiSurfaceTest} pins the core plugin's.
 *
 * <p>This module had no test source set at all, which is exactly where a break hides: its
 * {@code dev.essence.api.v2} types are documented surface — {@code DiscordService} is loaded from
 * Bukkit's {@code ServicesManager}, {@code InteractionCommand} is an interface a plugin implements to add
 * a slash command, and the {@code DiscordMessageEvent} family is what a plugin listens to — and nothing
 * would have failed if one of them lost a member. A server would have found out instead.
 *
 * <p>The manifest is recorded by {@code ApiSurfaceRecorder} from a build of tag {@code v1.0.4}, the same
 * baseline and the same recorder the core pin uses, so the two cannot drift into different ideas of what
 * a published surface is. {@code docs/API.md} documents both.
 *
 * <p>Additions pass. A new abstract method on a type a plugin implements fails, because that breaks every
 * implementation written before it.
 */
public class DiscordApiSurfaceTest {

    private static final String PINNED = "/api-surface/discord-api.txt";

    private static final List<String> IMPLEMENTABLE_PACKAGES = java.util.Arrays.asList(
            "dev.essence.api.");

    /**
     * Guards the rest: an empty or truncated manifest would make every assertion below vacuously true.
     *
     * @throws IOException if the manifest cannot be read
     */
    @Test
    void manifestCoversTheAddonApi() throws IOException {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final TreeSet<String> owners = new TreeSet<>();
        for (final String entry : pinned) {
            owners.add(ApiSurface.ownerOf(entry));
        }
        assertTrue(owners.contains("dev.essence.api.v2.services.discord.DiscordService"),
                "the manifest does not cover DiscordService, which is the service plugins load");
        assertTrue(owners.contains("dev.essence.api.v2.services.discord.InteractionCommand"),
                "the manifest does not cover InteractionCommand, which is the interface plugins implement");
        assertTrue(pinned.size() > 60, "the manifest holds " + pinned.size() + " entries, which is fewer"
                + " than the addon's published types declare");
    }

    /**
     * Every pinned member must still exist with the same shape.
     *
     * @throws Exception if a pinned type cannot be loaded or described
     */
    @Test
    void everyPinnedMemberKeepsItsShape() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, List<String>> live = describeLive(pinned);
        final StringBuilder missing = new StringBuilder();
        for (final String entry : pinned) {
            final List<String> current = live.get(ApiSurface.keyOf(entry));
            if (current != null && current.contains(entry)) {
                continue;
            }
            final String key = ApiSurface.keyOf(entry);
            if (current == null) {
                missing.append("\n  REMOVED  ").append(key)
                        .append("\n           was  ").append(ApiSurface.detailOf(entry));
            } else {
                missing.append("\n  CHANGED  ").append(key)
                        .append("\n           was  ").append(ApiSurface.detailOf(entry))
                        .append("\n           now  ").append(joinDetails(current));
            }
        }
        if (missing.length() > 0) {
            fail("the Discord addon publishes these types to plugins, and this change breaks a member the"
                    + " v1.0.4 pin holds. Restore it, or restore it as a deprecated delegate, and say so in"
                    + " the PR body. A plugin compiled against the released addon gets NoSuchMethodError at"
                    + " runtime, not a compile error. See docs/API.md." + missing);
        }
    }

    /**
     * A plugin implements {@code InteractionCommand} and wraps {@code DiscordService}; a new abstract
     * method on either is an {@code AbstractMethodError} in that plugin, so only default and static
     * methods may be added.
     *
     * @throws Exception if a pinned type cannot be loaded or described
     */
    @Test
    void noNewAbstractMemberOnATypeAPluginImplements() throws Exception {
        final List<String> pinned = ApiSurface.readManifest(PINNED);
        final Map<String, List<String>> live = describeLive(pinned);
        final TreeSet<String> pinnedValues = new TreeSet<>(pinned);
        final StringBuilder added = new StringBuilder();
        for (final List<String> entries : live.values()) {
            for (final String entry : entries) {
                if (!ApiSurface.isAbstractMember(entry) || pinnedValues.contains(entry)
                        || !startsWithAny(ApiSurface.ownerOf(entry), IMPLEMENTABLE_PACKAGES)) {
                    continue;
                }
                added.append("\n  ADDED    ").append(ApiSurface.keyOf(entry))
                        .append("\n           now  ").append(ApiSurface.detailOf(entry));
            }
        }
        if (added.length() > 0) {
            fail("a plugin implements these types, so a new abstract method breaks every implementation"
                    + " written against v1.0.4 with an AbstractMethodError. Make it a default method or"
                    + " publish it on a new interface." + added);
        }
    }

    private static boolean startsWithAny(final String owner, final List<String> prefixes) {
        for (final String prefix : prefixes) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, List<String>> describeLive(final List<String> pinned) throws ClassNotFoundException {
        final Map<String, List<String>> live = new TreeMap<>();
        final TreeSet<String> owners = new TreeSet<>();
        for (final String entry : pinned) {
            owners.add(ApiSurface.ownerOf(entry));
        }
        for (final String owner : owners) {
            for (final String entry : ApiSurface.describe(ApiSurface.load(owner))) {
                live.computeIfAbsent(ApiSurface.keyOf(entry), key -> new ArrayList<>()).add(entry);
            }
        }
        return live;
    }

    private static String joinDetails(final List<String> entries) {
        final StringBuilder text = new StringBuilder();
        for (final String entry : entries) {
            if (text.length() > 0) {
                text.append(" / ");
            }
            text.append(ApiSurface.detailOf(entry));
        }
        return text.toString();
    }
}
