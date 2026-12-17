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

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the message catalogue to the shape {@code EssenceCommand} actually reads.
 *
 * <p>The constructor walks {@code <name>CommandUsage1}, {@code 2}, ... and stops at the first index the bundle does
 * not define, so a numbered line after a gap is dead text that never renders. A command whose only usage key is
 * unnumbered never renders either: {@code Essence.java:991} sends the help block only when the collected list is
 * non-empty, and the collected list is exactly that chain.</p>
 *
 * <p>{@code /bossbar} and {@code /bounty} were the second shape - they carried {@code bossbarCommandUsage} and
 * {@code bountyCommandUsage} with no numbered sibling, so both answered a wrong argument shape with the bare
 * {@code plugin.yml} usage instead of the plugin's own help block. The unnumbered key is not dead
 * ({@code Essence.reload} reads it into {@code Command#setUsage}), which is why the pair stays and the numbered
 * chain is what gets added.</p>
 *
 * <p>The two cases cover both shapes for the whole catalogue, so the next command added cannot ship a stranded
 * numbered line, and cannot join the unnumbered-only set without someone deciding that it should.</p>
 */
public class CommandUsageKeyChainTest {

    private static final String BASE_BUNDLE = "messages.properties";

    private static final String SUFFIX = "CommandUsage";

    private static final Pattern NUMBERED = Pattern.compile("(.+)" + SUFFIX + "(\\d+)");

    /**
     * The commands that still carry only the unnumbered {@code <name>CommandUsage} key, read into
     * {@code Command#setUsage} but never into the help block. The list may shrink - adding the numbered chain is
     * the fix - and must not grow: a new command belongs in neither the list nor this shape.
     */
    private static final List<String> UNNUMBERED_ONLY = Collections.unmodifiableList(Arrays.asList(
            "antioch",
            "anvil",
            "backup",
            "beezooka",
            "bottom",
            "break",
            "cartographytable",
            "clearinventoryconfirmtoggle",
            "compass",
            "customtext",
            "depth",
            "disposal",
            "gc",
            "grindstone",
            "help",
            "info",
            "jailedplayers",
            "jails",
            "jump",
            "kittycannon",
            "loom",
            "motd",
            "payconfirmtoggle",
            "ping",
            "powertoollist",
            "powertooltoggle",
            "rtoggle",
            "rules",
            "smithingtable",
            "stonecutter",
            "suicide",
            "togglejail",
            "top",
            "trade",
            "warn",
            "workbench"));

    @Test
    public void testNumberedUsageChainsAreContiguousFromOne() throws IOException {
        final Map<String, Set<Integer>> numbered = numberedUsageIndices(readBaseBundle());
        assertFalse(numbered.isEmpty(), "the base bundle declares no numbered usage line at all, so this case "
                + "cannot catch the shape it exists for");

        final List<String> stranded = new ArrayList<>();
        for (final Map.Entry<String, Set<Integer>> entry : numbered.entrySet()) {
            final List<Integer> ordered = new ArrayList<>(entry.getValue());
            Collections.sort(ordered);
            if (!isContiguous(ordered)) {
                stranded.add(entry.getKey() + " " + ordered + " (the reader stops before " + SUFFIX
                        + firstMissingIndex(ordered) + ")");
            }
        }

        assertTrue(stranded.isEmpty(), "EssenceCommand reads " + SUFFIX + "1 upwards and stops at the first index "
                + "the bundle does not define, so these numbered lines are never shown to anyone: " + stranded);
    }

    @Test
    public void testUnnumberedUsageKeysAreTheOnesOnTheLedger() throws IOException {
        final Properties bundle = readBaseBundle();
        final Set<String> numbered = numberedUsageIndices(bundle).keySet();
        final List<String> unnumberedOnly = new ArrayList<>();
        for (final String key : new TreeSet<>(bundle.stringPropertyNames())) {
            if (key.endsWith(SUFFIX)) {
                final String command = key.substring(0, key.length() - SUFFIX.length());
                if (!numbered.contains(command)) {
                    unnumberedOnly.add(command);
                }
            }
        }

        assertEquals(UNNUMBERED_ONLY, unnumberedOnly, "the set of commands whose usage line the help block can "
                + "never print changed; " + SUFFIX + "1 is what EssenceCommand collects, so a command that gained "
                + "one belongs off this ledger, and a command with only the unnumbered key belongs on it only if "
                + "that is a decision");
    }

    /** Every numbered usage index in a bundle, keyed by command name. */
    private static Map<String, Set<Integer>> numberedUsageIndices(final Properties bundle) {
        final Map<String, Set<Integer>> indices = new TreeMap<>();
        for (final String key : bundle.stringPropertyNames()) {
            final Matcher matcher = NUMBERED.matcher(key);
            if (matcher.matches()) {
                final String command = matcher.group(1);
                if (!indices.containsKey(command)) {
                    indices.put(command, new TreeSet<Integer>());
                }
                indices.get(command).add(Integer.valueOf(matcher.group(2)));
            }
        }
        return indices;
    }

    private static boolean isContiguous(final List<Integer> ordered) {
        for (int position = 0; position < ordered.size(); position++) {
            if (ordered.get(position).intValue() != position + 1) {
                return false;
            }
        }
        return true;
    }

    private static int firstMissingIndex(final List<Integer> ordered) {
        int expected = 1;
        for (final Integer index : ordered) {
            if (index.intValue() != expected) {
                return expected;
            }
            expected++;
        }
        return expected;
    }

    private static Properties readBaseBundle() throws IOException {
        final URL url = CommandUsageKeyChainTest.class.getResource("/" + BASE_BUNDLE);
        assertNotNull(url, "message bundle " + BASE_BUNDLE + " is not on the test classpath");

        final Properties properties = new Properties();
        try (InputStream stream = url.openStream();
             Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }
}
